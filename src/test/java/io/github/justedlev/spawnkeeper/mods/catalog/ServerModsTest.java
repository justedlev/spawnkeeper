package io.github.justedlev.spawnkeeper.mods.catalog;

import io.github.justedlev.spawnkeeper.Configuration;
import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.AppStorage;
import io.github.justedlev.spawnkeeper.files.LogFile;
import io.github.justedlev.spawnkeeper.model.ServerProfile;
import io.github.justedlev.spawnkeeper.mods.catalog.ServerMods.Overview;
import io.github.justedlev.spawnkeeper.mods.local.Loader;
import io.github.justedlev.spawnkeeper.server.Server;
import io.github.justedlev.spawnkeeper.server.ServerManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class ServerModsTest {

    @TempDir
    Path directory;

    private FakeModrinth modrinth;
    private ServerMods service;
    private ServerManager manager;
    private Server server;
    private Path mods;

    @BeforeEach
    void setUp() throws Exception {
        modrinth = new FakeModrinth();
        service = new ServerMods(modrinth.catalog());
        Path files = Files.createDirectory(directory.resolve("server"));
        mods = files.resolve("mods");
        manager = new ServerManager(AppStorage.inHome(directory), Configuration.defaults());
        server = manager.add(ServerProfile.create("Test", ModTargetTest.launcher(files, "1.21.1")));
    }

    @AfterEach
    void tearDown() {
        modrinth.close();
    }

    @Test
    void searchesWithoutIdentifyingUser() throws Exception {
        modrinth.version("a1", "A");
        List<ModProject> found = service.catalog().search(new ModTarget(Loader.FABRIC, "1.21.1"), "any thing&x=y");
        assertEquals("Mod A", found.get(0).title());
        assertEquals(List.of("Spawnkeeper"), modrinth.userAgents);
    }

    @Test
    void installsNewestFittingReleaseWithDependencies() throws Exception {
        modrinth.version("a1", "A");
        modrinth.version("a2", "A").needs("required", "B", null).needs("optional", "X", null);
        modrinth.version("a3", "A").with("version_type", "beta");
        modrinth.version("a4", "A").with("game_versions", List.of("1.20.1"));
        modrinth.version("a5", "A").with("loaders", List.of("forge"));
        modrinth.version("b1", "B").needs("required", null, "c1").needs("required", "A", null);
        modrinth.version("c1", "C");
        modrinth.version("c2", "C");

        InstallPlan plan = install("A");
        assertEquals(List.of("a2", "b1", "c1"), plan.changes().stream().map(change -> change.version().id()).toList());
        assertEquals(List.of(false, true, true), plan.changes().stream().map(InstallPlan.Change::dependency).toList());
        assertEquals("Mod B", plan.changes().get(1).title());
        assertFalse(Files.exists(mods));

        double[] progress = new double[1];
        service.apply(server, plan, value -> progress[0] = value);
        assertEquals(1.0, progress[0]);
        assertEquals(List.of("A-a2.jar", "B-b1.jar", "C-c1.jar"), ModFolderTest.names(mods));
        assertEquals("content of b1", Files.readString(mods.resolve("B-b1.jar")));
        assertFalse(server.isBusy());

        Overview overview = service.load(server);
        assertEquals(List.of("Mod A", "Mod B", "Mod C"), overview.mods().stream().map(InstalledMod::title).toList());
        assertEquals(List.of("Mod A"), ServerMods.dependents(overview, overview.mods().get(1)).stream()
                .map(InstalledMod::title)
                .toList());
        assertProblem("error.catalog.installed", () -> install("A"));
    }

    @ParameterizedTest
    @EnumSource(names = {"FABRIC", "FORGE", "NEOFORGE"})
    void searchesForLoaderOfServer(Loader loader) throws Exception {
        modrinth.version("a1", "A");
        service.catalog().search(new ModTarget(loader, "1.21.1"), "");
        String facets = modrinth.searches.get(0).get("facets");
        assertTrue(facets.contains("[\"categories:" + loader.name().toLowerCase(Locale.ROOT) + "\"]"), facets);
        assertTrue(facets.contains("[\"versions:1.21.1\"]"), facets);
    }

    @Test
    void searchesForModsOfQuiltAndFabric() throws Exception {
        modrinth.version("a1", "A");
        service.catalog().search(new ModTarget(Loader.QUILT, "1.21.1"), "");
        String facets = modrinth.searches.get(0).get("facets");
        assertTrue(facets.contains("[\"categories:quilt\",\"categories:fabric\"]"), facets);
    }

    @Test
    void prefersReleasesForQuilt() throws Exception {
        useQuilt("1.21.1");
        modrinth.version("a1", "A").with("loaders", List.of("quilt"));
        modrinth.version("a2", "A").with("loaders", List.of("fabric", "quilt")).needs("required", "B", null);
        modrinth.version("a3", "A");
        modrinth.version("b1", "B").with("loaders", List.of("quilt")).with("version_type", "beta");
        modrinth.version("b2", "B");
        modrinth.version("b3", "B").with("loaders", List.of("forge"));
        modrinth.version("c1", "C").with("loaders", List.of("neoforge"));

        InstallPlan plan = install("A");
        assertEquals(List.of("a2", "b2"), ids(plan));
        service.apply(server, plan, value -> { });
        assertEquals(List.of("A-a2.jar", "B-b2.jar"), ModFolderTest.names(mods));
        UserException missing = assertThrows(UserException.class, () -> install("C"));
        assertEquals(List.of("Mod C", "Quilt", "1.21.1"), List.of(missing.arguments()));
    }

    @Test
    void updatesModsOfQuilt() throws Exception {
        useQuilt("1.21.1");
        put("a1", modrinth.version("a1", "A").with("loaders", List.of("quilt")).content);
        modrinth.version("a2", "A");
        modrinth.version("b0", "B").with("loaders", List.of("quilt"));
        put("b1", modrinth.version("b1", "B").content);
        modrinth.version("b2", "B");
        put("c1", modrinth.version("c1", "C").content);
        modrinth.version("c2", "C").with("loaders", List.of("quilt"));
        modrinth.version("c3", "C");
        put("d1", modrinth.version("d1", "D").content);
        modrinth.version("d2", "D").with("loaders", List.of("quilt")).with("version_type", "beta");

        // A stays with the version for Quilt. The one of B is older than the installed file, and the one of D a beta.
        assertEquals(Set.of("b2", "c2"), updates());
        modrinth.version("a3", "A").with("loaders", List.of("quilt"));
        assertEquals(Set.of("a3", "b2", "c2"), updates());
    }

    @Test
    void replacesModsOfQuiltThatDoNotFitServer() throws Exception {
        useQuilt("1.21.1");
        put("a1", modrinth.version("a1", "A").with("loaders", List.of("quilt"))
                .with("game_versions", List.of("1.20.1")).content);
        modrinth.version("a2", "A");
        assertEquals(Set.of("a2"), updates());
    }

    @ParameterizedTest
    @CsvSource({QuiltLibraries.FABRIC_API + ", " + QuiltLibraries.QUILTED_FABRIC_API,
            QuiltLibraries.FABRIC_KOTLIN + ", " + QuiltLibraries.QUILT_KOTLIN})
    void neverInstallsLibraryOfFabricAndQuiltTogether(String fabric, String quilt) throws Exception {
        useQuilt("1.21.1");
        modrinth.version("f1", fabric);
        modrinth.version("q1", quilt).with("loaders", List.of("quilt"));
        modrinth.version("a1", "A").needs("required", fabric, null);
        modrinth.version("b1", "B").with("loaders", List.of("quilt")).needs("required", quilt, null);
        modrinth.version("c1", "C").needs("required", fabric, null);

        assertEquals(List.of("a1", "f1"), ids(install("A")));
        assertEquals(List.of("a1", "b1", "q1"), ids(install("A", "B")));
        assertEquals(List.of("b1", "a1", "q1"), ids(install("B", "A")));
        assertProblem("error.catalog.incompatible", () -> install(fabric, quilt));
        assertProblem("error.catalog.incompatible", () -> install(fabric, "B"));

        service.apply(server, install("A"), value -> { });
        InstallPlan plan = install("B");
        assertEquals(List.of("b1", "q1"), ids(plan));
        assertEquals(List.of("Mod " + fabric),
                plan.changes().get(1).replaced().stream().map(InstalledMod::title).toList());
        service.apply(server, plan, value -> { });
        assertEquals(Stream.of("A-a1.jar", "B-b1.jar", quilt + "-q1.jar").sorted().toList(),
                ModFolderTest.names(mods).stream().sorted().toList());

        assertEquals(List.of("c1"), ids(install("C")));
        assertProblem("error.catalog.incompatible", () -> install(fabric));
        Overview overview = service.load(server);
        InstalledMod library = overview.mods().stream().filter(mod -> mod.isProject(quilt)).findFirst().orElseThrow();
        assertEquals(List.of("Mod A", "Mod B"), ServerMods.dependents(overview, library).stream()
                .map(InstalledMod::title)
                .toList());
    }

    @Test
    void replacesLibraryOfQuiltForOtherMinecraftVersion() throws Exception {
        useQuilt("1.21.1");
        put("q1", modrinth.version("q1", QuiltLibraries.QUILTED_FABRIC_API).with("loaders", List.of("quilt"))
                .with("game_versions", List.of("1.20.1")).content);
        modrinth.version("f1", QuiltLibraries.FABRIC_API);
        modrinth.version("a1", "A").needs("required", QuiltLibraries.FABRIC_API, null);
        service.apply(server, install("A"), value -> { });
        assertEquals(List.of("A-a1.jar", QuiltLibraries.FABRIC_API + "-f1.jar"), ModFolderTest.names(mods));
    }

    /** Only Quilt has this rule. */
    @Test
    void keepsLibrariesOfOtherLoaders() throws Exception {
        modrinth.version("f1", QuiltLibraries.FABRIC_API);
        modrinth.version("q1", QuiltLibraries.QUILTED_FABRIC_API);
        assertEquals(List.of("f1", "q1"), ids(install(QuiltLibraries.FABRIC_API, QuiltLibraries.QUILTED_FABRIC_API)));
    }

    @ParameterizedTest
    @CsvSource({"minecraftforge/forge/1.21.1-52.1.22, Forge, forge, neoforge",
            "neoforged/neoforge/21.1.268, NeoForge, neoforge, forge"})
    void installsAndUpdatesModsOfForge(String version, String title, String loader, String other) throws Exception {
        useForge(version);
        modrinth.version("a1", "A").with("loaders", List.of(loader)).needs("required", "B", null);
        modrinth.version("a2", "A");
        modrinth.version("a3", "A").with("loaders", List.of(other));
        modrinth.version("b1", "B").with("loaders", List.of("fabric", loader));
        modrinth.version("b2", "B");
        modrinth.version("c1", "C");
        modrinth.version("d1", "D").with("loaders", List.of(loader)).needs("required", "C", null);

        UserException missing = assertThrows(UserException.class, () -> install("C"));
        assertEquals("error.catalog.no-version", missing.key());
        assertEquals(List.of("Mod C", title, "1.21.1"), List.of(missing.arguments()));
        UserException dependency = assertThrows(UserException.class, () -> install("D"));
        assertEquals("error.catalog.dependency", dependency.key());
        assertEquals(List.of("Mod D", "Mod C", title, "1.21.1"), List.of(dependency.arguments()));

        service.apply(server, install("A"), value -> { });
        assertEquals(List.of("A-a1.jar", "B-b1.jar"), ModFolderTest.names(mods));
        assertEquals(Map.of(), service.load(server).updates());

        modrinth.version("a4", "A").with("loaders", List.of(loader));
        modrinth.version("a5", "A");
        Overview overview = service.load(server);
        InstallPlan plan = service.planUpdate(overview, overview.mods());
        assertEquals(List.of("a4"), plan.changes().stream().map(change -> change.version().id()).toList());
        service.apply(server, plan, value -> { });
        assertEquals(List.of("A-a4.jar", "B-b1.jar"), ModFolderTest.names(mods));
    }

    @Test
    void installsNothingIfLoaderChanged() throws Exception {
        modrinth.version("a1", "A").with("loaders", List.of("fabric", "forge"));
        InstallPlan plan = install("A");
        useForge("minecraftforge/forge/1.21.1-52.1.22");
        assertProblem("error.catalog.server-changed", () -> service.apply(server, plan, value -> { }));
        assertFalse(Files.exists(mods));
    }

    @Test
    void refusesModsThatDoNotFit() {
        modrinth.version("a1", "A").with("game_versions", List.of("1.20.1"));
        modrinth.version("b1", "B").with("environment", "client_only");
        modrinth.version("c1", "C").needs("required", "A", null);
        modrinth.version("d1", "D").needs("incompatible", "E", null);
        modrinth.version("e1", "E");
        assertProblem("error.catalog.no-version", () -> install("A"));
        assertProblem("error.catalog.no-version", () -> install("B"));
        assertProblem("error.catalog.dependency", () -> install("C"));
        assertProblem("error.catalog.incompatible", () -> install("D", "E"));
        assertProblem("error.catalog.incompatible", () -> {
            put("d1");
            install("E");
        });
    }

    @Test
    void explainsDependenciesItLeavesOut() throws Exception {
        modrinth.version("a1", "A").needs("required", "B", null).needs("required", null, null);
        modrinth.version("b1", "B").with("environment", "client_only");
        InstallPlan plan = install("A");
        assertEquals(1, plan.changes().size());
        assertEquals(List.of("catalog.notice.client-only", "catalog.notice.external"),
                plan.notices().stream().map(InstallPlan.Notice::key).toList());
    }

    @Test
    void refusesDamagedAndUntrustedFiles() throws Exception {
        modrinth.version("a1", "A").file("hashes", Map.of("sha512", "0".repeat(128)));
        modrinth.version("b1", "B").file("size", 3);
        modrinth.version("c1", "C").file("filename", "../../evil.jar");
        modrinth.version("d1", "D").file("url", "http://example.invalid/d.jar");
        modrinth.version("e1", "E").file("hashes", Map.of("sha1", "00"));
        put("f1", modrinth.version("f1", "F").content);
        for (String damaged : List.of("A", "B")) {
            InstallPlan plan = install(damaged);
            assertProblem("error.download.checksum", () -> service.apply(server, plan, value -> { }));
        }
        InstallPlan outside = install("C");
        assertProblem("error.catalog.file-name", () -> service.apply(server, outside, value -> { }));
        assertProblem("error.catalog.no-version", () -> install("D"));
        assertProblem("error.catalog.no-version", () -> install("E"));
        assertEquals(List.of("f1.jar"), ModFolderTest.names(mods));
        assertFalse(modrinth.requests.contains("/files/c1"));
    }

    @Test
    void updatesModsAndAddsNewDependencies() throws Exception {
        put("a1", modrinth.version("a1", "A").content);
        put("b1", modrinth.version("b1", "B").content);
        put("own", "my own mod".getBytes());
        modrinth.version("a2", "A").needs("required", "C", null);
        modrinth.version("a3", "A").with("version_type", "beta");
        modrinth.version("c1", "C");

        Overview overview = service.load(server);
        assertNull(overview.problem());
        assertEquals("a2", overview.update(overview.mods().get(0)).orElseThrow().id());
        assertEquals(Optional.empty(), overview.update(overview.mods().get(1)));
        assertFalse(overview.mods().get(2).isKnown());

        InstallPlan plan = service.planUpdate(overview, overview.mods().subList(0, 1));
        assertEquals("a1.jar", plan.changes().get(0).replaced().get(0).entry().fileName());
        service.apply(server, plan, value -> { });
        assertEquals(List.of("A-a2.jar", "C-c1.jar", "b1.jar", "own.jar"), ModFolderTest.names(mods));
        assertEquals(Map.of(), service.load(server).updates());
    }

    @Test
    void neverOffersOlderVersionUnlessServerChanged() throws Exception {
        modrinth.version("a1", "A").with("game_versions", List.of("1.20.1", "1.21.1"));
        put("a2", modrinth.version("a2", "A").with("version_type", "beta").content);
        assertEquals(Map.of(), service.load(server).updates());

        ModTargetTest.launcher(directory.resolve("server"), "1.20.1");
        Overview overview = service.load(server);
        assertEquals("a1", overview.update(overview.mods().get(0)).orElseThrow().id());
    }

    @Test
    void changesOnlyStoppedServer() throws Exception {
        put("a1", modrinth.version("a1", "A").content);
        modrinth.version("b1", "B");
        InstallPlan plan = install("B");
        InstalledMod mod = service.load(server).mods().get(0);
        server.whileStopped(() -> {
            assertTrue(server.isBusy());
            assertProblem("error.server.busy", () -> service.apply(server, plan, value -> { }));
            assertProblem("error.server.busy", () -> service.remove(server, mod));
            assertProblem("error.server.busy", server::start);
            return null;
        });
        assertFalse(modrinth.requests.contains("/files/b1"));

        ModTargetTest.launcher(directory.resolve("server"), "1.20.1");
        assertProblem("error.catalog.server-changed", () -> service.apply(server, plan, value -> { }));
        service.remove(server, mod);
        assertEquals(List.of(), ModFolderTest.names(mods));
        assertFalse(server.isBusy());
    }

    @Test
    void showsFilesWithoutConnection() throws Exception {
        put("a1", modrinth.version("a1", "A").content);
        modrinth.status = 500;
        Overview overview = service.load(server);
        assertInstanceOf(IOException.class, overview.problem());
        assertEquals("a1.jar", overview.mods().get(0).title());
        modrinth.status = 429;
        assertEquals("error.catalog.limit", ((UserException) service.load(server).problem()).key());
    }

    @Test
    void readsUnknownSideAsUnknown() {
        assertEquals(ModSide.UNKNOWN, ModSide.of("something new"));
        assertEquals(ModSide.SERVER_ONLY, ModSide.of("server_only"));
        assertEquals(Set.of(ModSide.CLIENT_ONLY, ModSide.SINGLEPLAYER_ONLY), Set.of(ModSide.values()).stream()
                .filter(side -> !side.worksOnServer())
                .collect(Collectors.toSet()));
    }

    private void useForge(String version) throws Exception {
        Path script = ModTargetTest.forge(directory.resolve("server"), version);
        manager.update(server, ServerProfile.create("Test", script));
    }

    private void useQuilt(String version) throws Exception {
        Path launcher = ModTargetTest.quilt(directory.resolve("server"), version);
        manager.update(server, ServerProfile.create("Test", launcher));
    }

    @Test
    void logsChangesWithoutNamesOfUser() throws Exception {
        modrinth.version("a1", "A").with("date_published", "2020-01-01T00:00:00Z");
        put("Anna 1", "content of a1".getBytes());
        put("Anna 2", "private".getBytes());
        try (LogFile log = LogFile.start(directory.resolve("log"))) {
            modrinth.version("a2", "A");
            Overview overview = service.load(server);
            service.apply(server, service.planUpdate(overview, overview.mods()), value -> { });
            modrinth.version("b1", "B");
            service.apply(server, install("B"), value -> { });
            for (InstalledMod mod : service.load(server).mods()) {
                service.remove(server, mod);
            }
            List<String> messages = log.read().lines()
                    .map(line -> line.replaceFirst(".* : Server \\w{8}: ", ""))
                    .toList();
            assertEquals(List.of("updated a mod to A-a2.jar from A-a1.jar", "installed the mod B-b1.jar",
                    "removed the mod A-a2.jar", "removed the mod (unknown to Modrinth)",
                    "removed the mod B-b1.jar"), messages);
        }
    }

    private static List<String> ids(InstallPlan plan) {
        return plan.changes().stream().map(change -> change.version().id()).toList();
    }

    private Set<String> updates() throws Exception {
        return service.load(server).updates().values().stream().map(ModVersion::id).collect(Collectors.toSet());
    }

    private InstallPlan install(String... projects) throws Exception {
        return service.planInstall(service.load(server), List.of(projects).stream()
                .map(id -> new ModProject(id, "Mod " + id, "", "", 0))
                .toList());
    }

    private void put(String id) throws IOException {
        put(id, ("content of " + id).getBytes());
    }

    private void put(String name, byte[] content) throws IOException {
        Files.createDirectories(mods);
        Files.write(mods.resolve(name + ".jar"), content);
    }

    private static void assertProblem(String key, Executable action) {
        assertEquals(key, assertThrows(UserException.class, action).key());
    }

}
