package io.github.justedlev.spawnkeeper.files;

import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.Backups.Backup;
import io.github.justedlev.spawnkeeper.files.Backups.Kind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.opentest4j.TestAbortedException;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Restores that delete the current world. */
@Timeout(30)
class BackupOverwritingTest {

    private static final boolean WINDOWS = File.separatorChar == '\\';

    @TempDir
    Path temporary;

    private Path server;
    private Path backups;
    private Path disk;

    @BeforeEach
    void createDirectories() throws IOException {
        server = Files.createDirectory(temporary.resolve("server"));
        backups = Files.createDirectory(server.resolve("backups"));
        disk = Files.createDirectory(temporary.resolve("disk"));
    }

    @Test
    void replacesAllDimensionsAndKeepsNothing() throws Exception {
        write(server.resolve("server.properties"), "level-name=my world\n");
        write(server.resolve("my world/level.dat"), "old");
        write(server.resolve("my world_nether/level.dat"), "old nether");
        Path backup = Backups.create(server);
        write(server.resolve("my world/level.dat"), "new");
        write(server.resolve("my world/added.dat"), "new");
        write(server.resolve("my world_the_end/level.dat"), "new end");
        write(server.resolve("plugins/plugin.jar"), "plugin");
        Path earlier = write(backups.resolve("before-restore-2026-01-02_03-04-05/my world/level.dat"), "earlier");

        assertEquals("my world", Backups.currentWorld(server));
        assertEquals(List.of(), Backups.restoreAndDeleteCurrent(server, backup));

        assertEquals("old", Files.readString(server.resolve("my world/level.dat")));
        assertFalse(Files.exists(server.resolve("my world/added.dat")));
        assertEquals("old nether", Files.readString(server.resolve("my world_nether/level.dat")));
        assertFalse(Files.exists(server.resolve("my world_the_end")));
        assertTrue(Files.exists(server.resolve("plugins/plugin.jar")));
        assertTrue(Files.exists(earlier));
        assertEquals(List.of(earlier.getParent().getParent(), backup), FileTree.children(backups));
    }

    @Test
    void restoresWhenThereIsNoWorld() throws Exception {
        Path level = write(server.resolve("world/level.dat"), "old");
        Path backup = Backups.create(server);
        FileTree.delete(server.resolve("world"), new ArrayList<>());

        assertEquals(List.of(), Backups.restoreAndDeleteCurrent(server, backup));
        assertEquals("old", Files.readString(level));
        assertEquals(List.of(backup), FileTree.children(backups));
    }

    @Test
    void damagedBackupKeepsWorld() throws Exception {
        write(server.resolve("world/a.dat"), "old a");
        write(server.resolve("world/b.dat"), "old b");
        byte[] complete = Files.readAllBytes(Backups.create(server));
        FileTree.delete(backups, new ArrayList<>());
        write(server.resolve("world/a.dat"), "current");

        assertRefused("error.backup.damaged", write(backups.resolve("text.zip"), "not a zip"));
        assertRefused("error.backup.damaged",
                Files.write(backups.resolve("cut-off.zip"), Arrays.copyOf(complete, complete.length - 30)));

        // Reading from the start stops at the second file, as if the archive ended there. Their order can differ.
        byte[] damaged = complete.clone();
        damaged[Math.max(indexOf(damaged, "world/a.dat"), indexOf(damaged, "world/b.dat")) - 30] = 0;
        assertRefused("error.backup.damaged", Files.write(backups.resolve("header.zip"), damaged));

        // The checksum of the file does not match its content.
        damaged = complete.clone();
        damaged[indexOf(damaged, "world/a.dat") + "world/a.dat".length() + 2] ^= 0x10;
        Path content = Files.write(backups.resolve("content.zip"), damaged);
        assertThrows(IOException.class, () -> Backups.restoreAndDeleteCurrent(server, content));
        assertCurrentWorldStays(content);

        Path missing = backups.resolve("missing.zip");
        assertThrows(NoSuchFileException.class, () -> Backups.restoreAndDeleteCurrent(server, missing));
        assertCurrentWorldStays();
    }

    @Test
    void refusesArchivesOfSomethingElse() throws Exception {
        write(server.resolve("world/a.dat"), "current");
        Path mod = write(server.resolve("mods/mod.jar"), "mod");
        assertRefused("error.backup.other-world", zip("mods/mod.jar"));
        assertRefused("error.backup.other-world", zip("world/level.dat", "mods/mod.jar"));
        assertRefused("error.backup.other-world", zip("world/level.dat", "readme.txt"));
        assertRefused("error.backup.other-world", zip("survival/level.dat"));
        assertRefused("error.backup.other-world", zip("world_nether/level.dat"));
        assertRefused("error.backup.other-world", zip("world/", "world_nether/level.dat"));
        assertRefused("error.backup.other-world", zip("world"));
        assertRefused("error.backup.empty", zip("world/"));
        assertEquals("mod", Files.readString(mod));
    }

    @Test
    void failureWhileMovingBringsEverythingBack() throws Exception {
        write(server.resolve("world/a.dat"), "old");
        Path nether = write(server.resolve("world_nether/level.dat"), "nether");
        Path backup = Backups.create(server);
        write(server.resolve("world/a.dat"), "current");

        // The main world is moved first, so it has already been moved away when this fails.
        try (AutoCloseable ignored = preventMoving(nether)) {
            assertThrows(IOException.class, () -> Backups.restoreAndDeleteCurrent(server, backup));
            assertCurrentWorldStays(backup);
            assertThrows(IOException.class, () -> Backups.restore(server, backup));
            assertCurrentWorldStays(backup);
        }
        assertEquals("nether", Files.readString(nether));

        assertEquals(List.of(), Backups.restoreAndDeleteCurrent(server, backup));
        assertEquals("old", Files.readString(server.resolve("world/a.dat")));
    }

    @Test
    void deletesLinksButNotWhatTheyLeadTo() throws Exception {
        write(server.resolve("world/level.dat"), "old");
        Path backup = Backups.create(server);
        FileTree.delete(server.resolve("world"), new ArrayList<>());
        Path level = write(disk.resolve("world/level.dat"), "current");
        Path region = write(disk.resolve("region/r.mca"), "region");
        link(server.resolve("world"), disk.resolve("world"));
        write(server.resolve("world_nether/level.dat"), "nether");
        link(server.resolve("world_nether/region"), disk.resolve("region"));
        link(server.resolve("world_the_end"), disk.resolve("missing"));

        assertEquals(List.of(), Backups.restoreAndDeleteCurrent(server, backup));
        assertRestoredInsteadOfLink(backup, level);
        assertEquals("region", Files.readString(region));
        assertFalse(Files.exists(server.resolve("world_the_end"), LinkOption.NOFOLLOW_LINKS));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void deletesJunctionButNotWhatItLeadsTo() throws Exception {
        write(server.resolve("world/level.dat"), "old");
        Path backup = Backups.create(server);
        FileTree.delete(server.resolve("world"), new ArrayList<>());
        Path level = write(disk.resolve("world/level.dat"), "current");
        Process process = new ProcessBuilder("cmd", "/c", "mklink", "/J",
                server.resolve("world").toString(), disk.resolve("world").toString())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectErrorStream(true).start();
        assertEquals(0, process.waitFor());

        assertEquals(List.of(), Backups.restoreAndDeleteCurrent(server, backup));
        assertRestoredInsteadOfLink(backup, level);
    }

    @Test
    void failedRestoreKeepsLink() throws Exception {
        write(disk.resolve("world/a.dat"), "current");
        link(server.resolve("world"), disk.resolve("world"));
        assertRefused("error.backup.damaged", write(backups.resolve("text.zip"), "not a zip"));
        assertTrue(Files.isSymbolicLink(server.resolve("world")));
    }

    @Test
    void reportsWhatCannotBeDeletedAndKeepsItInTheList() throws Exception {
        write(server.resolve("world/level.dat"), "old");
        Path backup = Backups.create(server);
        write(server.resolve("world/level.dat"), "current");
        Path locked = write(server.resolve("world/locked/r.mca"), "locked");
        // The world can still be moved, so the restore itself works.
        setDeletable(locked, false);
        List<Path> left = List.of();
        try {
            left = Backups.restoreAndDeleteCurrent(server, backup);
            assertEquals(1, left.size());
            assertTrue(left.get(0).endsWith(Path.of("world", "locked", "r.mca")), left.toString());
            assertEquals("locked", Files.readString(left.get(0)));
            assertEquals("old", Files.readString(server.resolve("world/level.dat")));
            assertFalse(Files.exists(server.resolve("world/locked")));

            Backup replaced = Backups.list(server).stream()
                    .filter(found -> found.kind() == Kind.REPLACED_WORLD)
                    .findFirst()
                    .orElseThrow();
            assertTrue(left.get(0).startsWith(replaced.file()));
            assertFalse(Files.exists(replaced.file().resolve("world/level.dat")));

            setDeletable(left.get(0), true);
            Backups.delete(server, replaced.file());
            assertEquals(List.of(backup), FileTree.children(backups));
        } finally {
            for (Path file : left) {
                if (Files.exists(file)) {
                    setDeletable(file, true);
                }
            }
        }
    }

    @Test
    void needsSpaceForTheExtractedBackup() throws Exception {
        Files.write(Files.createDirectory(server.resolve("world")).resolve("level.dat"), new byte[1024 * 1024 + 1]);
        Path backup = Backups.create(server);
        UserException error = assertThrows(UserException.class, () -> Backups.checkArchive(backup, 1024 * 1024));
        assertEquals("error.backup.space", error.key());
        assertArrayEquals(new Object[]{2L, 1L}, error.arguments());
        // The directory and the file.
        assertEquals(2, Backups.checkArchive(backup, 1024 * 1024 + 1).getAsInt());
    }

    private void assertRefused(String key, Path backup) throws IOException {
        assertEquals(key,
                assertThrows(UserException.class, () -> Backups.restoreAndDeleteCurrent(server, backup)).key());
        assertCurrentWorldStays(backup);
        Files.delete(backup);
    }

    /** Also checks that nothing else is left in the folder with the backups. */
    private void assertCurrentWorldStays(Path... expectedBackups) throws IOException {
        assertEquals("current", Files.readString(server.resolve("world/a.dat")));
        assertTrue(FileTree.children(backups).stream().noneMatch(Files::isDirectory));
        assertTrue(FileTree.children(backups).containsAll(List.of(expectedBackups)));
    }

    private void assertRestoredInsteadOfLink(Path backup, Path level) throws IOException {
        assertTrue(FileTree.isRealDirectory(server.resolve("world")));
        assertEquals("old", Files.readString(server.resolve("world/level.dat")));
        assertEquals("current", Files.readString(level));
        assertEquals(List.of(backup), FileTree.children(backups));
    }

    private Path zip(String... names) throws IOException {
        Path archive = backups.resolve("other.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            for (String name : names) {
                zip.putNextEntry(new ZipEntry(name));
                if (!name.endsWith("/")) {
                    zip.write(1);
                }
            }
        }
        return archive;
    }

    /** Returns where the name of a file is in its local header, which comes before the list at the end. */
    private static int indexOf(byte[] archive, String name) {
        byte[] wanted = name.getBytes();
        for (int i = 0; i <= archive.length - wanted.length; i++) {
            if (Arrays.equals(archive, i, i + wanted.length, wanted, 0, wanted.length)) {
                return i;
            }
        }
        return fail("There is no " + name);
    }

    private static AutoCloseable preventMoving(Path file) throws IOException {
        if (WINDOWS) {
            // Unlike Files.newInputStream, this does not let others move the folders above the open file.
            return new FileInputStream(file.toFile());
        }
        // Moving a folder to another one changes its ".." entry.
        setWritable(file.getParent(), false);
        return () -> setWritable(file.getParent(), true);
    }

    private static void setDeletable(Path file, boolean deletable) throws IOException {
        if (WINDOWS) {
            Files.setAttribute(file, "dos:readonly", !deletable);
        } else {
            setWritable(file.getParent(), deletable);
        }
    }

    private static void setWritable(Path folder, boolean writable) throws IOException {
        assumeFalse("root".equals(System.getProperty("user.name")), "Permissions do not stop root");
        Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString(writable ? "rwxr-xr-x" : "r-xr-xr-x"));
    }

    private static Path write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        return Files.writeString(file, content);
    }

    private static void link(Path link, Path target) throws IOException {
        try {
            Files.createSymbolicLink(link, target);
        } catch (FileSystemException e) {
            // Windows only allows this for administrators and in developer mode.
            if (WINDOWS) {
                throw new TestAbortedException("Links cannot be created here", e);
            }
            throw e;
        }
    }

}
