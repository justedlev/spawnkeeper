package io.github.justedlev.spawnkeeper.ui;

import io.github.justedlev.spawnkeeper.Configuration;
import io.github.justedlev.spawnkeeper.download.FakeInstaller;
import io.github.justedlev.spawnkeeper.download.FakeInstaller.Behavior;
import io.github.justedlev.spawnkeeper.download.FakeService;
import io.github.justedlev.spawnkeeper.download.VersionCatalog;
import io.github.justedlev.spawnkeeper.model.ServerProfile;
import io.github.justedlev.spawnkeeper.model.Theme;
import io.github.justedlev.spawnkeeper.mods.local.GameSetup;
import io.github.justedlev.spawnkeeper.mods.local.Loader;
import io.github.justedlev.spawnkeeper.mods.local.ServerSetup;
import javafx.application.ColorScheme;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Creates servers in the dialog, with a local web server and an imitation of the installers. */
@ExtendWith(JavaFxExtension.class)
@Timeout(180)
class NewServerDialogTest {

    @TempDir
    Path servers;

    private FakeService service;
    private NewServerDialog dialog;

    @BeforeEach
    void setUp() throws Exception {
        service = new FakeService();
        service.serve("/manifest", "{'versions':[{'id':'1.20.1','type':'release','url':'B/minecraft'},"
                + "{'id':'1.21.1','type':'release','url':'B/minecraft'}]}");
        service.serve("/minecraft", "{'javaVersion':{'majorVersion':17}}");
        service.serve("/promotions", "{'promos':{'1.20.1-recommended':'47.4.0'}}");
        service.serve("/net/minecraftforge/forge/maven-metadata.xml",
                "<metadata><version>1.20.1-47.4.0</version></metadata>".getBytes(StandardCharsets.UTF_8));
        service.serve("/net/neoforged/neoforge/maven-metadata.xml", ("<metadata><version>21.1.268</version>"
                + "<version>26.4.1.5-beta</version></metadata>").getBytes(StandardCharsets.UTF_8));
    }

    @AfterEach
    void tearDown() throws Exception {
        TestWindow.onInterface(() -> {
            if (dialog != null) {
                dialog.close();
            }
            return null;
        });
        service.close();
    }

    /** Opens the dialog, chooses Forge, and starts the installation. */
    private void createForge(Texts texts, Behavior behavior) throws Exception {
        serveInstaller("/net/minecraftforge/forge/1.20.1-47.4.0/forge-1.20.1-47.4.0-installer.jar",
                FakeInstaller.jar(behavior, FakeInstaller.FORGE));
        create(texts, "forge");
    }

    /** Opens the dialog, chooses NeoForge, and starts the installation. */
    private void createNeoForge(Texts texts, Behavior behavior) throws Exception {
        serveInstaller("/net/neoforged/neoforge/21.1.268/neoforge-21.1.268-installer.jar",
                FakeInstaller.jar(behavior, FakeInstaller.NEOFORGE));
        create(texts, "neoforge");
    }

    private void serveInstaller(String installer, byte[] jar) throws Exception {
        service.serve(installer, jar);
        service.serve(installer + ".sha256", HexFormat.of()
                .formatHex(MessageDigest.getInstance("SHA-256").digest(jar)).getBytes(StandardCharsets.UTF_8));
    }

    /** Opens the dialog, chooses the type, and starts the download. */
    private void create(Texts texts, String type) throws Exception {
        Configuration defaults = Configuration.defaults();
        Configuration configuration = new Configuration(service.uri().resolve("manifest"), service.uri(),
                service.uri(), service.uri(), service.uri(), service.uri(), service.uri().resolve("promotions"),
                service.uri(), service.uri(), service.uri(), Duration.ofSeconds(30), defaults.releaseCheckTimeout(),
                defaults.saveTimeout(), defaults.backupRetryDelay(), defaults.automaticRestarts(),
                defaults.stableUptime(), defaults.consoleLines(), defaults.usageInterval(), defaults.folderTimeout(),
                defaults.logFileSize(), defaults.logFiles(), defaults.logLevel());
        TestWindow.onInterface(() -> {
            Themes themes = new Themes(Theme.DARK, new SimpleObjectProperty<>(ColorScheme.DARK), theme -> { });
            dialog = new NewServerDialog(new UiContext(configuration, null, servers,
                    new VersionCatalog(configuration), null, new Background(), texts, new Dialogs(null, texts, themes),
                    address -> { }, language -> { }, Map.of(), shortcuts -> { }, true, wrap -> { },
                    themes, null));
            dialog.show();
            return null;
        });
        awaitReady();
        TestWindow.onInterface(() -> {
            ComboBox<?> types = comboBoxes().filter(box -> box.getItems().size() > 1).findFirst().orElseThrow();
            types.getSelectionModel().select(types.getItems().stream()
                    .map(Object::toString)
                    .toList()
                    .indexOf(type.toUpperCase(Locale.ROOT)));
            return null;
        });
        awaitReady();
        assertTrue(hasLabel(texts.get("create.note." + type)::equals));
        TestWindow.onInterface(() -> {
            createButton().fire();
            return null;
        });
    }

    private void awaitReady() throws Exception {
        TestWindow.awaitTrue("The versions were not loaded", () -> !createButton().isDisabled()
                && comboBoxes().allMatch(box -> box.getValue() != null));
    }

    private Button createButton() {
        return dialog.getDialogPane().getButtonTypes().stream()
                .filter(type -> type.getButtonData() == ButtonBar.ButtonData.OK_DONE)
                .map(type -> (Button) dialog.getDialogPane().lookupButton(type))
                .findFirst()
                .orElseThrow();
    }

    private Stream<ComboBox<?>> comboBoxes() {
        return dialog.getDialogPane().lookupAll(".combo-box").stream().map(node -> (ComboBox<?>) node);
    }

    private boolean hasLabel(Predicate<String> text) throws Exception {
        return TestWindow.onInterface(() -> dialog.getDialogPane().lookupAll(".label").stream()
                .filter(Node::isVisible)
                .filter(Label.class::isInstance)
                .anyMatch(label -> text.test(((Label) label).getText())));
    }

    private List<Path> folders() throws Exception {
        try (Stream<Path> files = Files.list(servers)) {
            return files.toList();
        }
    }

    @Test
    void createsForgeServer() throws Exception {
        createForge(new Texts("en"), Behavior.SUCCEED);
        TestWindow.awaitTrue("The dialog is still open", () -> !dialog.isShowing());
        ServerProfile profile = dialog.getResult();
        assertEquals(servers.resolve("Survival"), profile.directoryPath());
        assertTrue(profile.jarName().startsWith("run."), profile.jarName());
    }

    @Test
    void createsNeoForgeServer() throws Exception {
        createNeoForge(new Texts("en"), Behavior.SUCCEED);
        TestWindow.awaitTrue("The dialog is still open", () -> !dialog.isShowing());
        ServerProfile profile = dialog.getResult();
        assertEquals(servers.resolve("Survival"), profile.directoryPath());
        assertEquals(new GameSetup(Loader.NEOFORGE, "1.21.1"), ServerSetup.detectCertain(profile));
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void showsFailedNeoForgeInstallation(String language) throws Exception {
        Texts texts = new Texts(language);
        createNeoForge(texts, Behavior.FAIL);
        String message = texts.get("error.install.failed",
                "Установка\njava.io.IOException: Read timed out\nThere was an error during installation");
        TestWindow.awaitTrue("The error is not shown", () -> hasLabel(message::equals));
        assertNull(dialog.getResult());
        assertEquals(List.of(), folders());
    }

    /** Opens the dialog, chooses Quilt, and starts the installation. */
    private void createQuilt(Texts texts, Behavior behavior) throws Exception {
        byte[] server = "minecraft content".getBytes(StandardCharsets.UTF_8);
        byte[] installer = FakeInstaller.jar(behavior, FakeInstaller.QUILT);
        service.serve("/minecraft", "{'downloads':{'server':{'url':'B/server.jar','sha1':'"
                + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(server)) + "'}}}");
        service.serve("/server.jar", server);
        service.serve("/v3/versions/game", "[{'version':'1.21.1','stable':true}]");
        service.serve("/v3/versions/installer", "[{'version':'0.15.1','url':'B/quilt.jar','hashes':{'sha256':'"
                + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(installer)) + "'}}]");
        service.serve("/quilt.jar", installer);
        create(texts, "quilt");
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void createsQuiltServer(String language) throws Exception {
        createQuilt(new Texts(language), Behavior.SUCCEED);
        TestWindow.awaitTrue("The dialog is still open", () -> !dialog.isShowing());
        ServerProfile profile = dialog.getResult();
        assertEquals(servers.resolve("Survival"), profile.directoryPath());
        assertEquals("quilt-server-launch.jar", profile.jarName());
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void showsFailedQuiltInstallation(String language) throws Exception {
        Texts texts = new Texts(language);
        createQuilt(texts, Behavior.FAIL);
        String message = texts.get("error.install.failed",
                "Installing libraries\njava.io.IOException: Read timed out");
        TestWindow.awaitTrue("The error is not shown", () -> hasLabel(message::equals));
        assertNull(dialog.getResult());
        assertEquals(List.of(), folders());
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void createsFoliaServer(String language) throws Exception {
        byte[] jar = "folia content".getBytes(StandardCharsets.UTF_8);
        service.serve("/graphql", "{'data':{'project':{'versions':{'nodes':["
                + "{'key':'1.21.1','stable':{'nodes':[{'number':7}]},'latest':{'nodes':[{'number':7}]}}]}}}}");
        service.serve("/v3/projects/folia/versions/1.21.1", "{'version':{'java':{'version':{'minimum':21}}}}");
        service.serve("/v3/projects/folia/versions/1.21.1/builds/7",
                "{'downloads':{'server:default':{'url':'B/folia.jar','size':13,'checksums':{'sha256':'"
                        + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jar)) + "'}}}}");
        service.serve("/folia.jar", jar);
        create(new Texts(language), "folia");
        TestWindow.awaitTrue("The dialog is still open", () -> !dialog.isShowing());
        assertEquals("server.jar", dialog.getResult().jarName());
        assertArrayEquals(jar, Files.readAllBytes(servers.resolve("Survival").resolve("server.jar")));
    }

    @Test
    void createsPurpurServer() throws Exception {
        byte[] jar = "purpur content".getBytes(StandardCharsets.UTF_8);
        servePurpur("{'build':'7','result':'SUCCESS','md5':'"
                + HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(jar)) + "'}");
        service.serve("/v2/purpur/1.20.1/7/download", jar);
        create(new Texts("en"), "purpur");
        TestWindow.awaitTrue("The dialog is still open", () -> !dialog.isShowing());
        ServerProfile profile = dialog.getResult();
        assertEquals("server.jar", profile.jarName());
        assertArrayEquals(jar, Files.readAllBytes(servers.resolve("Survival").resolve("server.jar")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void showsMissingPurpurBuild(String language) throws Exception {
        Texts texts = new Texts(language);
        servePurpur("{'build':'7','result':'FAILURE','md5':''}");
        create(texts, "purpur");
        TestWindow.awaitTrue("The error is not shown",
                () -> hasLabel(texts.get("error.download.no-build", "1.20.1")::equals));
        assertEquals(texts.get("create.retry"), TestWindow.onInterface(() -> createButton().getText()));
        assertEquals(List.of(), folders());
    }

    private void servePurpur(String build) {
        service.serve("/v2/purpur", "{'metadata':{'current':'1.20.1'},'versions':['1.20.1']}");
        service.serve("/v2/purpur/1.20.1/latest", build);
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void showsFailedInstallation(String language) throws Exception {
        Texts texts = new Texts(language);
        createForge(texts, Behavior.FAIL);
        String message = texts.get("error.install.failed",
                "Установка\njava.io.IOException: Read timed out\nThere was an error during installation");
        TestWindow.awaitTrue("The error is not shown", () -> hasLabel(message::equals));
        assertEquals(texts.get("create.retry"), TestWindow.onInterface(() -> createButton().getText()));
        assertNull(dialog.getResult());
        assertEquals(List.of(), folders());
    }

    @Test
    void stopsInstallationWhenClosed() throws Exception {
        Texts texts = new Texts("en");
        createForge(texts, Behavior.WAIT);
        TestWindow.awaitTrue("The installation is not shown", () -> hasLabel(texts.get("create.installing")::equals));
        TestWindow.awaitTrue("The installer did not start",
                () -> Files.exists(servers.resolve("Survival").resolve("waiting")));
        TestWindow.onInterface(() -> {
            dialog.close();
            return null;
        });
        TestWindow.awaitTrue("The files were not deleted", () -> folders().isEmpty());
        assertNull(dialog.getResult());
    }

}
