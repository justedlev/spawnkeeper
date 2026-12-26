package io.github.justedlev.spawnkeeper.server;

import io.github.justedlev.spawnkeeper.Configuration;
import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.Backups;
import io.github.justedlev.spawnkeeper.files.Eula;
import io.github.justedlev.spawnkeeper.model.ServerProfile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class ServerProcessTest {

    @TempDir
    Path directory;

    private Server server;

    @BeforeEach
    void setUp() throws Exception {
        server = new Server(profile(false), Configuration.defaults());
        Eula.setAccepted(directory, true);
    }

    @AfterEach
    void tearDown() throws Exception {
        server.process().kill();
        await(() -> !server.process().state().isActive());
    }

    private ServerProfile profile(boolean autoRestart) throws Exception {
        ServerProfile created = ServerProfile.create("Test", FakeServer.createJar(directory));
        return new ServerProfile(created.id(), created.name(), created.directory(), created.jarName(),
                512, 512, "", "", "", false, false, autoRestart);
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "Timed out");
            Thread.sleep(20);
        }
    }

    private void awaitState(ServerState state) throws InterruptedException {
        await(() -> server.process().state() == state);
    }

    private List<String> log() {
        return server.process().log().readSince(0).lines();
    }

    private long launches() {
        return log().stream().filter(line -> line.contains("Done (")).count();
    }

    @Test
    void startsTracksPlayersAndStops() throws Exception {
        server.start();
        awaitState(ServerState.RUNNING);
        assertTrue(log().contains("[12:00:00] [main/INFO]: Starting минкрафт"));

        server.process().send("Steve joined the game");
        server.process().send("Alex joined the game");
        server.process().send("Steve left the game");
        await(() -> server.process().players().equals(List.of("Alex")));

        assertThrows(UserException.class, server::start);
        server.process().stop();
        awaitState(ServerState.STOPPED);
        assertTrue(server.process().players().isEmpty());
    }

    @Test
    void measuresRunningServerOnly() throws Exception {
        UsageHistory history = server.usage();
        try (UsageMonitor monitor = new UsageMonitor(Duration.ofMillis(300), () -> List.of(server))) {
            server.start();
            await(() -> history.latest().cpu().isPresent());
            ResourceUsage usage = history.latest();
            assertTrue(usage.cpu().getAsDouble() >= 0 && usage.cpu().getAsDouble() <= 1);
            // A Java process needs at least some megabytes, and the whole computer has less than a petabyte.
            assertTrue(usage.memory().orElseThrow() > 5L << 20 && usage.memory().orElseThrow() < 1L << 50);
            server.process().send("Steve joined the game");
            await(() -> history.points().getLast().players().equals(OptionalInt.of(1)));

            server.process().kill();
            await(() -> !server.process().state().isActive());
            await(() -> history.latest().equals(ResourceUsage.UNKNOWN));
            assertTrue(history.highestMemory().isPresent());
            assertTrue(history.points().size() > 1);
        }
    }

    @Test
    void refusesToStartWithoutEulaOrJar() throws Exception {
        Eula.setAccepted(directory, false);
        assertEquals("error.eula", assertThrows(UserException.class, server::start).key());
        Files.delete(server.profile().jarPath());
        assertEquals("error.jar.missing", assertThrows(UserException.class, server::start).key());
        assertEquals(ServerState.STOPPED, server.process().state());
    }

    /** The first process must be the server itself, not a script that would survive its end. */
    @Test
    void startsAndKillsForgeWithoutItsScript() throws Exception {
        String version = "libraries/net/neoforged/neoforge/21.1.268";
        Files.createDirectories(directory.resolve(version));
        for (String file : List.of("unix_args.txt", "win_args.txt")) {
            Files.writeString(directory.resolve(version).resolve(file),
                    "-classpath\n\"my server.jar\"\n" + FakeServer.class.getName() + "\n");
        }
        Files.writeString(directory.resolve("run.sh"), "java @" + version + "/unix_args.txt \"$@\"\n");
        ServerProfile created = ServerProfile.create("Forge", directory.resolve("run.sh"));
        server = new Server(new ServerProfile(created.id(), created.name(), created.directory(), created.jarName(),
                512, 512, "", "", "", false, false, false), Configuration.defaults());
        server.start();
        awaitState(ServerState.RUNNING);
        assertEquals(1, ProcessHandle.current().children()
                .filter(child -> child.info().command().orElse("").contains("java"))
                .count());
        server.process().kill();
        awaitState(ServerState.STOPPED);
    }

    @Test
    void restarts() throws Exception {
        assertEquals(Optional.empty(), server.process().lastStart());
        server.start();
        awaitState(ServerState.RUNNING);
        Instant first = server.process().lastStart().orElseThrow();
        server.restart();
        await(() -> launches() == 2 && server.process().state() == ServerState.RUNNING);
        Instant second = server.process().lastStart().orElseThrow();
        assertTrue(second.isAfter(first));
        server.process().kill();
        awaitState(ServerState.STOPPED);
        assertEquals(second, server.process().lastStart().orElseThrow());
        assertEquals(0, server.process().crashes());
        assertEquals(0, server.process().automaticRestarts());
    }

    @Test
    void stopCancelsRestart() throws Exception {
        server.start();
        awaitState(ServerState.RUNNING);
        synchronized (server.process()) {
            server.restart();
            server.process().stop();
        }
        awaitState(ServerState.STOPPED);
        assertEquals(1, launches());
    }

    @Test
    void reportsCrash() throws Exception {
        server.start();
        awaitState(ServerState.RUNNING);
        server.process().send("crash");
        awaitState(ServerState.CRASHED);
        assertEquals(1, launches());
    }

    @Test
    void limitsAutomaticRestarts() throws Exception {
        server = new Server(profile(true), Configuration.defaults());
        server.start();
        for (int launch = 1; launch <= Configuration.defaults().automaticRestarts() + 1; launch++) {
            int expected = launch;
            await(() -> launches() == expected && server.process().state() == ServerState.RUNNING);
            server.process().send("crash");
        }
        awaitState(ServerState.CRASHED);
        assertEquals(Configuration.defaults().automaticRestarts() + 1, launches());
        assertEquals(launches(), server.process().crashes());
        assertEquals(Configuration.defaults().automaticRestarts(), server.process().automaticRestarts());

        // A start by the user allows new restarts, but does not forget the earlier ones.
        server.start();
        awaitState(ServerState.RUNNING);
        assertEquals(launches() - 1, server.process().crashes());
        assertEquals(Configuration.defaults().automaticRestarts(), server.process().automaticRestarts());
    }

    @Test
    void usesConfiguredLimits() throws Exception {
        Files.writeString(Files.createDirectory(directory.resolve("world")).resolve("level.dat"), "world");
        server = new Server(profile(true), configuration("backup.save-timeout-seconds=1\nserver.automatic-restarts=0"));
        server.start();
        awaitState(ServerState.RUNNING);
        server.process().send("ignore saves");
        assertEquals("error.backup.save",
                assertThrows(UserException.class, () -> WorldBackup.create(server)).key());
        server.process().send("crash");
        awaitState(ServerState.CRASHED);
        assertEquals(1, launches());
    }

    private Configuration configuration(String content) throws Exception {
        Configuration.Loaded loaded = Configuration.load(
                Files.writeString(directory.resolve("spawnkeeper.properties"), content));
        assertEquals(List.of(), loaded.problems());
        return loaded.configuration();
    }

    @Test
    void cannotStartWhileWorldIsReserved() throws Exception {
        server.process().reserve(true);
        assertEquals("error.server.busy", assertThrows(UserException.class, server::start).key());
        server.process().release();
        server.start();
        assertEquals("error.backup.running", assertThrows(UserException.class, () -> server.process().reserve(true)).key());
    }

    @Test
    void backsUpRunningServerAndRestoresOnlyWhenStopped() throws Exception {
        Path level = Files.writeString(Files.createDirectory(directory.resolve("world")).resolve("level.dat"), "old");
        server.start();
        awaitState(ServerState.RUNNING);
        Path backup = WorldBackup.create(server);
        assertTrue(log().indexOf("> save-off") < log().indexOf("> save-all flush"));
        assertTrue(log().contains("> save-on"));
        assertThrows(UserException.class, () -> WorldBackup.restore(server, backup));
        assertThrows(UserException.class, () -> WorldBackup.restoreAndDeleteCurrent(server, backup));
        assertEquals("old", Files.readString(level));

        server.process().stop();
        awaitState(ServerState.STOPPED);
        Files.writeString(level, "new");
        WorldBackup.restore(server, backup);
        assertEquals("old", Files.readString(level));
        assertEquals(Set.of(Backups.Kind.ARCHIVE, Backups.Kind.REPLACED_WORLD),
                Backups.list(directory).stream().map(Backups.Backup::kind).collect(Collectors.toSet()));
    }

    @Test
    void refusesToBackUpRunningFoliaServerBeforeSendingCommands() throws Exception {
        Files.writeString(Files.createDirectory(directory.resolve("world")).resolve("level.dat"), "world");
        FakeServer.createFoliaJar(directory);
        assertFalse(server.allowsBackupWhileRunning());
        assertTrue(Files.exists(WorldBackup.create(server)));

        // The state cannot change while this thread holds the lock of the process.
        synchronized (server.process()) {
            server.start();
            assertFoliaBackupFails();
        }
        awaitState(ServerState.RUNNING);
        assertFoliaBackupFails();
        assertFalse(server.allowsBackupWhileRunning());
        assertEquals(List.of(), log().stream().filter(line -> line.startsWith("> ")).toList());
        assertEquals(1, Backups.list(directory).size());

        synchronized (server.process()) {
            server.process().stop();
            assertEquals("error.backup.busy",
                    assertThrows(UserException.class, () -> WorldBackup.create(server)).key());
        }
        awaitState(ServerState.STOPPED);
        // The same folder can get another type of server.
        FakeServer.createJar(directory);
        assertTrue(server.allowsBackupWhileRunning());
        server.start();
        await(() -> launches() == 2);
        awaitState(ServerState.RUNNING);
        WorldBackup.create(server);
        assertTrue(log().contains("> save-on"));
    }

    private void assertFoliaBackupFails() {
        assertEquals("error.backup.folia",
                assertThrows(UserException.class, () -> WorldBackup.create(server)).key());
        assertFalse(server.isBusy());
    }

    @Test
    void deletesBackupsOfRunningServerButNotDuringOtherWork() throws Exception {
        Files.writeString(Files.createDirectory(directory.resolve("world")).resolve("level.dat"), "world");
        Path backup = WorldBackup.create(server);
        server.process().reserve(false);
        assertEquals("error.server.busy",
                assertThrows(UserException.class, () -> WorldBackup.delete(server, backup)).key());
        assertTrue(Files.exists(backup));
        assertTrue(server.isBusy());
        server.process().release();

        server.start();
        awaitState(ServerState.RUNNING);
        WorldBackup.delete(server, backup);
        assertFalse(Files.exists(backup));
        assertFalse(server.isBusy());

        assertThrows(UserException.class, () -> WorldBackup.delete(server, directory.resolve("world")));
        assertFalse(server.isBusy());
    }

    @Test
    void automaticRestartWaitsForReservedWorld() throws Exception {
        server = new Server(profile(true), Configuration.defaults());
        server.start();
        awaitState(ServerState.RUNNING);
        server.process().reserve(false);
        server.process().send("crash");
        awaitState(ServerState.CRASHED);
        assertEquals(1, launches());

        server.process().release();
        await(() -> launches() == 2 && server.process().state() == ServerState.RUNNING);
    }

    @Test
    void requestedRestartWaitsForReservedWorldAndCanBeCanceled() throws Exception {
        server.start();
        awaitState(ServerState.RUNNING);
        server.process().reserve(false);
        server.restart();
        awaitState(ServerState.STOPPED);
        server.process().stop();
        server.process().release();
        assertEquals(ServerState.STOPPED, server.process().state());
        assertEquals(1, launches());
    }

    @Test
    void discardsBackupWhenServerStopsMeanwhile() throws Exception {
        byte[] content = new byte[48 * 1024 * 1024];
        new Random(1).nextBytes(content);
        Files.write(Files.createDirectory(directory.resolve("world")).resolve("level.dat"), content);
        server.start();
        awaitState(ServerState.RUNNING);
        var backup = CompletableFuture.supplyAsync(() -> assertThrows(UserException.class,
                () -> WorldBackup.create(server)));
        await(() -> {
            String[] files = directory.resolve("backups").toFile().list();
            return files != null && files.length > 0;
        });
        server.process().stop();
        assertEquals("error.backup.interrupted", backup.get().key());
        assertEquals(List.of(), Backups.list(directory));
        assertFalse(server.isBusy());
    }

}
