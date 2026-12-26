package io.github.justedlev.spawnkeeper.ui;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.justedlev.spawnkeeper.files.AppStorage;
import io.github.justedlev.spawnkeeper.files.Eula;
import io.github.justedlev.spawnkeeper.files.PropertiesFile;
import io.github.justedlev.spawnkeeper.model.BackupSchedule;
import io.github.justedlev.spawnkeeper.model.BackupSchedule.Mode;
import io.github.justedlev.spawnkeeper.model.ServerProfile;
import io.github.justedlev.spawnkeeper.model.Theme;
import io.github.justedlev.spawnkeeper.server.FakeServer;
import io.github.justedlev.spawnkeeper.server.PlayerAddress;
import io.github.justedlev.spawnkeeper.server.Server;
import io.github.justedlev.spawnkeeper.server.ServerState;
import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.DialogPane;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioButton;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.Clipboard;
import javafx.scene.input.DataFormat;
import javafx.scene.input.KeyCode;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.HeaderBar;
import javafx.scene.layout.Region;
import javafx.scene.shape.MoveTo;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.io.TempDirDeletionStrategy;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Uses the main window like a user does. */
@ExtendWith(JavaFxExtension.class)
@Timeout(180)
class InterfaceTest {

    // The application may keep a file open until the process ends, and Windows cannot delete open files.
    @TempDir(deletionStrategy = TempDirDeletionStrategy.IgnoreFailures.class)
    Path home;

    @TempDir
    Path servers;

    /** Writes the saved files directly, so a new setting only matters here if a test uses it. */
    private TestWindow open(String language, String... names) throws Exception {
        prepare(language, names);
        return TestWindow.open(home);
    }

    private void prepare(String language, String... names) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ArrayNode profiles = mapper.createArrayNode();
        for (String name : names) {
            Path directory = Files.createDirectory(servers.resolve(name));
            ObjectNode profile = mapper.valueToTree(ServerProfile.create(name, FakeServer.createJar(directory)));
            profiles.add(profile.put("minRamMb", 512).put("maxRamMb", 512));
            Eula.setAccepted(directory, true);
            PropertiesFile.update(directory.resolve("server.properties"), Map.of("motd", "Welcome to " + name));
        }
        Path data = Files.createDirectory(home.resolve(".spawnkeeper"));
        // The tests must not use the internet, for example to look for new releases.
        mapper.writeValue(data.resolve("settings.json").toFile(), Map.of("language", language, "checkReleases", false));
        mapper.writeValue(data.resolve("servers.json").toFile(), profiles);
    }

    private ServerProfile savedServer() throws Exception {
        return AppStorage.inHome(home).loadServers().get(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void opensEveryTab(String language) throws Exception {
        Texts texts = new Texts(language);
        try (TestWindow window = open(language, "First")) {
            window.awaitText("serverName", "First");
            window.awaitText("stateLabel", texts.get("state.STOPPED"));
            List<String> tabs = window.read("tabs", TabPane.class,
                    pane -> pane.getTabs().stream().map(tab -> tab.getId()).toList());
            assertTrue(tabs.containsAll(List.of("consoleTab", "propertiesTab", "settingsTab", "backupsTab")));
            for (String tab : tabs) {
                window.selectTab(tab);
                window.await("tabs", TabPane.class, pane -> pane.getSelectionModel().getSelectedItem().getContent()
                        instanceof Region content && content.getWidth() > 0 && content.getHeight() > 0);
            }
            window.selectTab("consoleTab");
            window.awaitText("playersTitle", texts.get("console.players", 0));
            window.selectTab("propertiesTab");
            window.awaitProperty("motd", "Welcome to First");
            window.selectTab("settingsTab");
            window.await("name", TextInputControl.class, field -> field.getText().equals("First"));
            window.selectTab("backupsTab");
            window.await("backups", ListView.class,
                    list -> ((Label) list.getPlaceholder()).getText().equals(texts.get("backups.none")));
            window.selectTab("modsTab");
            window.click("reloadButton");
            window.awaitText("notice", texts.get("error.catalog.loader"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void switchesBetweenDashboardAndTabs(String language) throws Exception {
        Texts texts = new Texts(language);
        try (TestWindow window = open(language, "First")) {
            window.await("dashboardButton", RadioButton.class,
                    button -> button.getText().equals(texts.get("pane.dashboard")));
            window.await("manageButton", RadioButton.class,
                    button -> button.getText().equals(texts.get("pane.manage")) && button.isSelected());
            assertFalse(window.isShown("overview"));
            window.selectTab("backupsTab");

            window.click("dashboardButton");
            assertDashboard(window, texts);
            // A second click must not turn both panes off.
            window.click("dashboardButton");
            assertDashboard(window, texts);
            window.click("manageButton");
            assertTab(window, "backupsTab", texts);

            window.pressShortcut(KeyCode.DIGIT0);
            assertDashboard(window, texts);
            window.pressShortcut(KeyCode.DIGIT3);
            assertTab(window, "settingsTab", texts);
        }
    }

    @Test
    void menuActionsLeaveDashboard() throws Exception {
        Texts texts = new Texts("en");
        try (TestWindow window = open("en", "First")) {
            for (String tab : List.of("consoleTab", "propertiesTab", "settingsTab", "backupsTab", "modsTab")) {
                window.fireMenuItem("dashboard");
                window.await("overview", Region.class, pane -> true);
                window.fireMenuItem(tab);
                assertTab(window, tab, texts);
            }

            window.click("dashboardButton");
            window.fireMenuItem("deleteServer");
            TestWindow.answer("Spawnkeeper", texts.get("action.cancel"));
            assertTab(window, "settingsTab", texts);

            window.click("dashboardButton");
            window.click("startButton");
            assertTab(window, "consoleTab", "First");
            window.awaitText("stateLabel", texts.get("state.RUNNING"));

            window.click("dashboardButton");
            window.fireMenuItem("backUp");
            assertTab(window, "backupsTab", "First");
        }
    }

    /** Ctrl+S saves the open tab, so it must not save a form that the dashboard hides. */
    @Test
    void dashboardKeepsUnsavedChanges() throws Exception {
        Texts texts = new Texts("en");
        try (TestWindow window = open("en", "First", "Second")) {
            window.selectTab("settingsTab");
            window.type("name", "Survival");
            TestWindow.awaitTrue("The changes cannot be saved", () -> !window.isMenuItemDisabled("save"));
            window.click("dashboardButton");
            TestWindow.awaitTrue("The hidden form can be saved", () -> window.isMenuItemDisabled("save"));
            window.pressShortcut(KeyCode.S);
            assertEquals("First", savedServer().name());

            window.click("manageButton");
            window.await("name", TextInputControl.class, field -> field.getText().equals("Survival"));

            window.click("dashboardButton");
            window.selectServer("Second");
            TestWindow.answer("Spawnkeeper", texts.get("action.save"));
            window.awaitText("serverName", "Second");
            assertTrue(window.isShown("overview"));
            assertFalse(window.isShown("tabs"));
            assertEquals("Survival", savedServer().name());
        }
    }

    @Test
    void opensWithoutServers() throws Exception {
        try (TestWindow window = open("en")) {
            window.await("emptyPane", Region.class, pane -> pane.getHeight() > 0);
            assertFalse(window.isShown("serverPane"));
        }
    }

    /** Without a header bar at the top, users could not move the window. */
    @Test
    void hasMenuInTitleBar() throws Exception {
        try (TestWindow window = open("en")) {
            window.await("appMenu", MenuButton.class, menu -> menu.getParent() instanceof HeaderBar bar
                    && bar.localToScene(0, 0).getY() == 0 && bar.getWidth() == menu.getScene().getWidth());
        }
    }

    /** The dialog opens before its list of versions is loaded, so this does not need the internet. */
    @Test
    void opensNewServerDialogWithoutServers() throws Exception {
        Texts texts = new Texts("en");
        try (TestWindow window = open("en")) {
            window.fireMenuItem("createServer");
            TestWindow.awaitDialog(texts.get("create.title"), texts.get("action.cancel"));
        }
    }

    /** Closing the window fails if the canceled dialog left an exception behind. */
    @Test
    void cancelsNewServerDialog() throws Exception {
        Texts texts = new Texts("en");
        try (TestWindow window = open("en")) {
            window.fireMenuItem("createServer");
            TestWindow.answer(texts.get("create.title"), texts.get("action.cancel"));
            TestWindow.awaitNoDialog(texts.get("create.title"));
            assertTrue(window.isShown("emptyPane"));
            assertEquals(List.of(), AppStorage.inHome(home).loadServers());
        }
    }

    @Test
    void changesLanguageWithoutServers() throws Exception {
        try (TestWindow window = open("en")) {
            var russian = window.menuItem(item -> Texts.languages().get("ru").equals(item.getText()));
            TestWindow.onInterface(() -> {
                russian.fire();
                return null;
            });
            TestWindow.awaitTrue("The language did not change",
                    () -> AppStorage.inHome(home).loadSettings().language().equals("ru"));
            window.await("emptyPane", Region.class, pane -> pane.getHeight() > 0);
        }
    }

    @Test
    void forgetsDiscardedChangesOfRemovedServer() throws Exception {
        Texts texts = new Texts("en");
        try (TestWindow window = open("en", "First")) {
            window.selectTab("settingsTab");
            window.type("name", "Survival");
            window.fireMenuItem("removeServer");
            TestWindow.answer("Spawnkeeper", texts.get("settings.remove"));
            TestWindow.answer("Spawnkeeper", texts.get("unsaved.discard"));
            window.await("emptyPane", Region.class, pane -> pane.getHeight() > 0);

            window.fireMenuItem("createServer");
            TestWindow.awaitDialog(texts.get("create.title"), texts.get("action.cancel"));
        }
    }

    @Test
    void changesLanguage() throws Exception {
        try (TestWindow window = open("en", "First")) {
            window.awaitText("stateLabel", new Texts("en").get("state.STOPPED"));
            var russian = window.menuItem(item -> Texts.languages().get("ru").equals(item.getText()));
            TestWindow.onInterface(() -> {
                russian.fire();
                return null;
            });
            window.awaitText("stateLabel", new Texts("ru").get("state.STOPPED"));
            window.awaitText("serverName", "First");
            assertEquals("ru", AppStorage.inHome(home).loadSettings().language());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void changesTheme(String language) throws Exception {
        Texts texts = new Texts(language);
        try (TestWindow window = open(language, "First")) {
            assertTheme(window, Theme.DARK);
            assertTrue(isBackgroundDark(window));

            window.selectTab("settingsTab");
            window.type("name", "Survival");
            chooseTheme(window, texts, Theme.LIGHT);
            assertFalse(isBackgroundDark(window));
            // Nothing was reloaded.
            window.await("name", TextInputControl.class, field -> field.getText().equals("Survival"));
            window.awaitText("status", texts.get("unsaved"));

            window.fireMenuItem("about");
            TestWindow.awaitTrue("The dialog does not have the theme", () -> Window.getWindows().stream()
                    .map(shown -> shown.getScene().getRoot()).filter(DialogPane.class::isInstance)
                    .anyMatch(dialog -> !isDark((Region) dialog)));
            TestWindow.onInterface(() -> {
                List.copyOf(Window.getWindows()).stream()
                        .filter(shown -> shown.getScene().getRoot() instanceof DialogPane).forEach(Window::hide);
                return null;
            });
        }
        assertEquals(Theme.LIGHT, AppStorage.inHome(home).loadSettings().theme());
        // The data stays locked until the process ends, so the next start needs a copy.
        Path next = home.resolve("next");
        Files.createDirectories(next.resolve(".spawnkeeper"));
        for (String file : List.of("settings.json", "servers.json")) {
            Files.copy(home.resolve(".spawnkeeper").resolve(file), next.resolve(".spawnkeeper").resolve(file));
        }
        try (TestWindow window = TestWindow.open(next)) {
            assertTheme(window, Theme.LIGHT);
            assertFalse(isBackgroundDark(window));
            chooseTheme(window, texts, Theme.SYSTEM);
            assertEquals(TestWindow.onInterface(() -> Platform.getPreferences().getColorScheme()) == ColorScheme.DARK,
                    isBackgroundDark(window));
        }
        assertEquals(Theme.SYSTEM, AppStorage.inHome(next).loadSettings().theme());
    }

    /** Popups are windows of their own, are kept after they are closed, and only take new colors when they open. */
    @Test
    void openedMenuGetsNewTheme() throws Exception {
        try (TestWindow window = open("en", "First")) {
            // Several times, because wrong colors depend on when JavaFX draws the window.
            for (int i = 0; i < 10; i++) {
                assertTrue(isMenuDark(window, Theme.DARK));
                assertFalse(isMenuDark(window, Theme.LIGHT));
            }
        }
    }

    /** Opens the menu together with the change, so that JavaFX cannot draw the window in between. */
    private static boolean isMenuDark(TestWindow window, Theme theme) throws Exception {
        MenuItem item = window.menuItem(candidate -> theme == candidate.getUserData());
        CompletableFuture<Void> drawn = new CompletableFuture<>();
        Scene popup = window.read("appMenu", MenuButton.class, menu -> {
            item.fire();
            menu.show();
            Scene scene = menu.getItems().getFirst().getParentPopup().getScene();
            scene.addPostLayoutPulseListener(() -> drawn.complete(null));
            Platform.requestNextPulse();
            return scene;
        });
        // A menu only keeps wrong colors if it was drawn with them.
        TestWindow.awaitTrue("The menu was not drawn", drawn::isDone);
        return window.read("appMenu", MenuButton.class, menu -> {
            Color text = (Color) ((Label) popup.getRoot().lookup(".menu-item > .label")).getTextFill();
            menu.hide();
            return text.getBrightness() > 0.5;
        });
    }

    private static void chooseTheme(TestWindow window, Texts texts, Theme theme) throws Exception {
        MenuItem item = window.menuItem(candidate -> theme == candidate.getUserData());
        assertEquals(texts.get("theme." + theme), item.getText());
        TestWindow.onInterface(() -> {
            // A click does both.
            ((RadioMenuItem) item).setSelected(true);
            item.fire();
            return null;
        });
        assertTheme(window, theme);
    }

    private static void assertTheme(TestWindow window, Theme theme) throws Exception {
        for (Theme candidate : Theme.values()) {
            MenuItem item = window.menuItem(shown -> candidate == shown.getUserData());
            assertEquals(candidate == theme, ((RadioMenuItem) item).isSelected());
        }
    }

    private static boolean isBackgroundDark(TestWindow window) throws Exception {
        return window.read("appMenu", MenuButton.class, menu -> isDark((Region) menu.getScene().getRoot()));
    }

    private static boolean isDark(Region region) {
        region.applyCss();
        return ((Color) region.getBackground().getFills().getLast().getFill()).getBrightness() < 0.5;
    }

    @Test
    void showsSelectedServer() throws Exception {
        try (TestWindow window = open("en", "First", "Second")) {
            window.awaitText("serverName", "First");
            window.selectServer("Second");
            window.awaitText("serverName", "Second");
            window.selectTab("settingsTab");
            window.await("name", TextInputControl.class, field -> field.getText().equals("Second"));
            window.selectTab("propertiesTab");
            window.awaitProperty("motd", "Welcome to Second");
        }
    }

    @Test
    void savesLaunchSettings() throws Exception {
        Texts texts = new Texts("en");
        try (TestWindow window = open("en", "First")) {
            window.selectTab("settingsTab");
            assertTrue(window.isDisabled("saveButton"));

            window.type("name", "Survival");
            window.type("maxRam", "1024");
            window.awaitText("status", texts.get("unsaved"));
            assertEquals("First", savedServer().name());

            window.click("saveButton");
            window.awaitText("status", texts.get("properties.saved"));
            window.awaitText("serverName", "Survival");
            assertTrue(window.isDisabled("saveButton"));
            assertEquals("Survival", savedServer().name());
            assertEquals(1024, savedServer().maxRamMb());
        }
    }

    @Test
    void savesServerProperties() throws Exception {
        Texts texts = new Texts("ru");
        try (TestWindow window = open("ru", "First")) {
            Path file = servers.resolve("First").resolve("server.properties");
            window.selectTab("propertiesTab");
            assertTrue(window.isDisabled("saveButton"));

            window.typeProperty("motd", "Привет");
            window.typeProperty("max-players", "7");
            window.awaitText("status", texts.get("unsaved"));
            assertEquals("Welcome to First", PropertiesFile.read(file).get("motd"));

            window.click("saveButton");
            window.awaitText("status", texts.get("properties.saved"));
            assertTrue(window.isDisabled("saveButton"));
            assertEquals("Привет", PropertiesFile.read(file).get("motd"));
            assertEquals("7", PropertiesFile.read(file).get("max-players"));
        }
    }

    @Test
    void propertiesFollowFile() throws Exception {
        try (TestWindow window = open("en", "First", "Second")) {
            Path file = servers.resolve("First").resolve("server.properties");
            window.selectTab("propertiesTab");
            window.awaitProperty("motd", "Welcome to First");

            window.selectTab("consoleTab");
            PropertiesFile.update(file, Map.of("motd", "Changed", "new-setting", "1"));
            window.selectTab("propertiesTab");
            window.awaitProperty("motd", "Changed");
            window.awaitProperty("new-setting", "1");

            // Edits are more important than changes to the file, until the user reloads it.
            window.typeProperty("motd", "Edited");
            PropertiesFile.update(file, Map.of("motd", "Changed again"));
            window.selectTab("consoleTab");
            window.selectTab("propertiesTab");
            window.awaitProperty("motd", "Edited");
            assertEquals("Changed again", PropertiesFile.read(file).get("motd"));
            window.click("reloadButton");
            window.awaitProperty("motd", "Changed again");
            assertTrue(window.isDisabled("saveButton"));

            // A server selected while the tab is closed is shown when it opens.
            window.selectTab("consoleTab");
            window.selectServer("Second");
            window.selectTab("propertiesTab");
            window.awaitProperty("motd", "Welcome to Second");
        }
    }

    @Test
    void propertiesStayWhileFileIsUnchanged() throws Exception {
        try (TestWindow window = open("en", "First")) {
            window.selectTab("propertiesTab");
            window.withProperty("motd", field -> {
                field.appendText("!");
                return null;
            });
            window.awaitProperty("motd", "Welcome to First!");
            assertFalse(window.isDisabled("saveButton"));
            TextInputControl field = window.withProperty("motd", shown -> {
                shown.undo();
                return shown;
            });
            window.awaitProperty("motd", "Welcome to First");
            assertFalse(window.withProperty("motd", TextInputControl::isUndoable));
            assertTrue(window.isDisabled("saveButton"));

            window.type("filter", "port");
            assertTrue(window.isPropertyShown("server-port"));
            assertFalse(window.isPropertyShown("motd"));
            window.selectTab("consoleTab");
            window.selectTab("propertiesTab");
            assertFalse(window.isPropertyShown("motd"));
            assertSame(field, window.withProperty("motd", shown -> shown));
        }
    }

    @Test
    void marksWrongProperties() throws Exception {
        Texts texts = new Texts("en");
        try (TestWindow window = open("en", "First")) {
            window.selectTab("propertiesTab");
            window.typeProperty("server-port", "abc");
            window.type("filter", "motd");
            window.click("saveButton");
            window.awaitText("status", texts.get("properties.invalid"));
            assertTrue(window.isPropertyShown("server-port"));
            assertTrue(window.withProperty("server-port", Node::getStyleClass).contains("invalid"));

            window.typeProperty("server-port", "25570");
            assertFalse(window.withProperty("server-port", Node::getStyleClass).contains("invalid"));
            window.click("saveButton");
            window.awaitText("status", texts.get("properties.saved"));
            assertEquals("25570", PropertiesFile.read(
                    servers.resolve("First").resolve("server.properties")).get("server-port"));
        }
    }

    @Test
    void buttonsFollowServerState() throws Exception {
        Texts texts = new Texts("en");
        try (TestWindow window = open("en", "First")) {
            assertStopped(window, texts);

            window.click("startButton");
            window.awaitText("stateLabel", texts.get("state.RUNNING"));
            window.awaitHidden("startButton");
            assertFalse(window.isDisabled("stopButton"));
            assertFalse(window.isDisabled("restartButton"));
            assertFalse(window.isShown("killButton"));
            assertTrue(window.isMenuItemDisabled("start"));
            assertFalse(window.isMenuItemDisabled("stop"));
            assertFalse(window.isMenuItemDisabled("restart"));
            assertTrue(window.isMenuItemDisabled("removeServer"));
            assertTrue(window.isMenuItemDisabled("deleteServer"));
            assertTrue(window.isDisabled("deleteServerButton"));
            window.selectTab("settingsTab");
            assertTrue(window.isDisabled("removeButton"));

            window.selectTab("consoleTab");
            window.type("command", "/say hello");
            window.click("sendButton");
            awaitLine(window, "INFO]: say hello");

            window.click("stopButton");
            assertStopped(window, texts);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void deletesServerWithButton(String language) throws Exception {
        Texts texts = new Texts(language);
        Path first = servers.resolve("First");
        Path second = servers.resolve("Second");
        try (TestWindow window = open(language, "First", "Second")) {
            assertEquals(texts.get("action.delete"),
                    window.read("deleteServerButton", Node.class, Node::getAccessibleText));

            window.click("dashboardButton");
            window.click("deleteServerButton");
            TestWindow.answer("Spawnkeeper", texts.get("action.cancel"));
            window.awaitText("serverName", "First");
            assertTrue(Files.exists(first.resolve("server.properties")));
            assertEquals(2, AppStorage.inHome(home).loadServers().size());

            window.click("dashboardButton");
            window.click("deleteServerButton");
            TestWindow.answer("Spawnkeeper", texts.get("delete.action"));
            window.awaitText("serverName", "Second");
            assertFalse(Files.exists(first));
            assertTrue(Files.exists(second.resolve("server.properties")));
            assertEquals(List.of("Second"),
                    AppStorage.inHome(home).loadServers().stream().map(ServerProfile::name).toList());

            window.selectTab("consoleTab");
            window.click("manageButton");
            window.click("deleteServerButton");
            TestWindow.answer("Spawnkeeper", texts.get("delete.action"));
            window.await("emptyPane", Region.class, pane -> true);
            assertFalse(Files.exists(second));
            assertEquals(List.of(), AppStorage.inHome(home).loadServers());
        }
    }

    /** Backups and restores reserve the server in the same way. */
    @Test
    void cannotDeleteBusyServer() throws Exception {
        try (TestWindow window = open("en", "First")) {
            assertFalse(window.isDisabled("deleteServerButton"));
            Server server = window.read("serverList", ListView.class, list -> (Server) list.getItems().getFirst());
            server.whileStopped(() -> {
                window.await("deleteServerButton", Node.class, Node::isDisabled);
                assertTrue(window.isMenuItemDisabled("deleteServer"));
                return null;
            });
            window.await("deleteServerButton", Node.class, button -> !button.isDisabled());
            assertFalse(window.isMenuItemDisabled("deleteServer"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void serverMenuRepeatsActions(String language) throws Exception {
        Texts texts = new Texts(language);
        try (TestWindow window = open(language, "First", "Second")) {
            window.rightClickServer("Second");
            ContextMenu menu = TestWindow.serverMenu().orElseThrow();
            assertEquals(Stream.of("action.start", "action.stop", "action.restart", "action.kill", "",
                    "backups.create", "mods.add", "settings.script", "action.folder", "",
                    "menu.open", "", "settings.remove", "delete.menu")
                    .map(key -> key.isEmpty() ? "" : texts.get(key)).toList(), itemTexts(menu.getItems()));
            Menu open = (Menu) menu.getItems().get(10);
            assertEquals(Stream.of("pane.dashboard", "tab.console", "tab.properties", "tab.settings", "tab.backups",
                    "tab.mods").map(texts::get).toList(), itemTexts(open.getItems()));
            // Only the action selects the server.
            window.awaitText("serverName", "First");
            TestWindow.awaitTrue("The server is not marked", () -> window.markedServers().equals(List.of("Second")));

            for (String tab : List.of("dashboard", "consoleTab", "propertiesTab", "settingsTab", "backupsTab",
                    "modsTab")) {
                window.selectServer("First");
                window.awaitText("serverName", "First");
                window.rightClickServer("Second");
                TestWindow.fireServerMenuItem(tab);
                window.awaitText("serverName", "Second");
                if (tab.equals("dashboard")) {
                    assertTrue(window.isShown("overview"));
                } else {
                    assertTab(window, tab, "Second");
                }
                assertEquals("Second", selectedServer(window));
                assertTrue(TestWindow.serverMenu().isEmpty());
                TestWindow.awaitTrue("The server is still marked", () -> window.markedServers().isEmpty());
            }
        }
    }

    private static List<String> itemTexts(List<MenuItem> items) {
        return items.stream().map(item -> item instanceof SeparatorMenuItem ? "" : item.getText()).toList();
    }

    private static String selectedServer(TestWindow window) throws Exception {
        return window.read("serverList", ListView.class,
                list -> ((Server) list.getSelectionModel().getSelectedItem()).profile().name());
    }

    @Test
    void serverMenuOpensWithKeyboard() throws Exception {
        try (TestWindow window = open("en", "First", "Second")) {
            window.selectServer("Second");
            window.awaitText("serverName", "Second");
            window.pressInServerList(KeyCode.F10, false);
            assertTrue(TestWindow.serverMenu().isEmpty());
            window.pressInServerList(KeyCode.F10, true);
            assertEquals(List.of("Second"), awaitMarked(window));
            hideServerMenu();
            window.pressInServerList(KeyCode.CONTEXT_MENU, false);
            assertEquals(List.of("Second"), awaitMarked(window));
        }
    }

    private static List<String> awaitMarked(TestWindow window) throws Exception {
        TestWindow.awaitTrue("No server is marked", () -> !window.markedServers().isEmpty());
        assertTrue(TestWindow.serverMenu().isPresent());
        return window.markedServers();
    }

    private static void hideServerMenu() throws Exception {
        ContextMenu menu = TestWindow.serverMenu().orElseThrow();
        TestWindow.onInterface(() -> {
            menu.hide();
            return null;
        });
    }

    @Test
    void emptyPartOfListHasNoMenu() throws Exception {
        try (TestWindow window = open("en", "First")) {
            window.rightClickEmptyPart();
            assertTrue(TestWindow.serverMenu().isEmpty());
            window.fireMenuItem("removeServer");
            TestWindow.answer("Spawnkeeper", new Texts("en").get("settings.remove"));
            window.await("emptyPane", Region.class, pane -> true);
            window.rightClickEmptyPart();
            window.pressInServerList(KeyCode.F10, true);
            assertTrue(TestWindow.serverMenu().isEmpty());
        }
    }

    /** The shown server is stopped, so the rules must come from the server that was clicked. */
    @Test
    void serverMenuFollowsClickedServer() throws Exception {
        Texts texts = new Texts("en");
        try (TestWindow window = open("en", "First", "Second")) {
            window.rightClickServer("Second");
            TestWindow.fireServerMenuItem("start");
            window.awaitText("serverName", "Second");
            window.awaitText("stateLabel", texts.get("state.RUNNING"));
            window.selectServer("First");
            window.awaitText("serverName", "First");

            window.rightClickServer("Second");
            assertServerMenuDisabled(Set.of("start", "kill", "addMods", "removeServer", "deleteServer"));
            Server second = window.read("serverList", ListView.class, list -> (Server) list.getItems().get(1));
            second.process().stop();
            // The menu stays open and follows the state.
            TestWindow.awaitTrue("The menu does not follow the state",
                    () -> !TestWindow.isServerMenuItemDisabled("start"));
            assertServerMenuDisabled(Set.of("stop", "restart", "kill"));
            second.whileStopped(() -> {
                TestWindow.awaitTrue("The menu does not follow the backup",
                        () -> TestWindow.isServerMenuItemDisabled("start"));
                assertServerMenuDisabled(Set.of("start", "stop", "restart", "kill", "backUp", "addMods",
                        "removeServer", "deleteServer"));
                return null;
            });
            window.awaitText("serverName", "First");
        }
    }

    private static void assertServerMenuDisabled(Set<String> expected) throws Exception {
        ContextMenu menu = TestWindow.serverMenu().orElseThrow();
        assertEquals(expected, TestWindow.onInterface(() -> menu.getItems().stream().filter(MenuItem::isDisable)
                .map(MenuItem::getId).collect(Collectors.toSet())));
    }

    /** After the user decides to keep editing, no action may reach the clicked server or the shown one. */
    @Test
    void canceledServerMenuActionDoesNothing() throws Exception {
        Texts texts = new Texts("en");
        try (TestWindow window = open("en", "First", "Second")) {
            PropertiesFile.update(servers.resolve("Second").resolve("server.properties"),
                    Map.of("server-port", "25570"));
            for (String name : List.of("First", "Second")) {
                window.selectServer(name);
                window.awaitText("serverName", name);
                window.click("startButton");
                window.awaitText("stateLabel", texts.get("state.RUNNING"));
            }
            window.selectServer("First");
            window.awaitText("serverName", "First");
            window.selectTab("settingsTab");
            window.type("name", "Survival");
            List<Server> both = window.read("serverList", ListView.class,
                    list -> ((ListView<?>) list).getItems().stream().map(Server.class::cast).toList());

            for (String action : List.of("stop", "restart", "backUp", "dashboard", "backupsTab")) {
                keepEditing(window, action, texts);
                both.forEach(server -> assertEquals(ServerState.RUNNING, server.process().state(), action));
            }

            both.forEach(server -> server.process().stop());
            for (Server server : both) {
                TestWindow.awaitTrue("The server does not stop",
                        () -> server.process().state() == ServerState.STOPPED);
            }
            for (String action : List.of("start", "removeServer", "deleteServer")) {
                keepEditing(window, action, texts);
                both.forEach(server -> assertEquals(ServerState.STOPPED, server.process().state(), action));
                assertEquals(2, AppStorage.inHome(home).loadServers().size());
            }
            for (String name : List.of("First", "Second")) {
                assertTrue(Files.exists(servers.resolve(name).resolve("server.properties")));
                assertFalse(Files.exists(servers.resolve(name).resolve("backups")));
            }
        }
    }

    private static void keepEditing(TestWindow window, String action, Texts texts) throws Exception {
        window.rightClickServer("Second");
        TestWindow.fireServerMenuItem(action);
        TestWindow.answer("Spawnkeeper", texts.get("unsaved.stay"));
        TestWindow.awaitNoDialogs();
        // An action that ran anyway would do so before the interface handles the next event.
        assertTab(window, "settingsTab", "First");
        assertEquals("First", selectedServer(window));
        window.await("name", TextInputControl.class, field -> field.getText().equals("Survival"));
        TestWindow.awaitNoDialogs();
    }

    @Test
    void serverMenuActionsReachOnlyClickedServer() throws Exception {
        Texts texts = new Texts("en");
        Path first = servers.resolve("First");
        try (TestWindow window = open("en", "First", "Second", "Third")) {
            // Without unsaved changes.
            window.rightClickServer("Third");
            TestWindow.fireServerMenuItem("removeServer");
            TestWindow.answer("Spawnkeeper", texts.get("settings.remove"));
            window.awaitText("serverName", "First");
            assertEquals(List.of("First", "Second"), savedNames());
            assertTrue(Files.exists(servers.resolve("Third").resolve("server.properties")));

            window.selectTab("settingsTab");
            window.type("name", "Survival");
            window.rightClickServer("Second");
            TestWindow.fireServerMenuItem("deleteServer");
            TestWindow.answer("Spawnkeeper", texts.get("action.save"));
            // The confirmation of the deletion is still there.
            TestWindow.answer("Spawnkeeper", texts.get("action.cancel"));
            window.awaitText("serverName", "Second");
            assertEquals(List.of("Survival", "Second"), savedNames());

            window.selectServer("Survival");
            window.awaitText("serverName", "Survival");
            window.type("name", "Discarded");
            window.rightClickServer("Second");
            TestWindow.fireServerMenuItem("deleteServer");
            TestWindow.answer("Spawnkeeper", texts.get("unsaved.discard"));
            TestWindow.answer("Spawnkeeper", texts.get("delete.action"));
            window.awaitText("serverName", "Survival");
            assertEquals(List.of("Survival"), savedNames());
            assertFalse(Files.exists(servers.resolve("Second")));
            assertTrue(Files.exists(first.resolve("server.properties")));
        }
    }

    private List<String> savedNames() throws Exception {
        return AppStorage.inHome(home).loadServers().stream().map(ServerProfile::name).toList();
    }

    @Test
    void serverMenuStopsOnlyClickedServer() throws Exception {
        Texts texts = new Texts("en");
        try (TestWindow window = open("en", "First", "Second")) {
            PropertiesFile.update(servers.resolve("Second").resolve("server.properties"),
                    Map.of("server-port", "25570"));
            for (String name : List.of("First", "Second")) {
                window.selectServer(name);
                window.awaitText("serverName", name);
                window.click("startButton");
                window.awaitText("stateLabel", texts.get("state.RUNNING"));
            }
            window.rightClickServer("First");
            TestWindow.fireServerMenuItem("stop");
            window.awaitText("serverName", "First");
            window.awaitText("stateLabel", texts.get("state.STOPPED"));
            window.selectServer("Second");
            window.awaitText("serverName", "Second");
            window.awaitText("stateLabel", texts.get("state.RUNNING"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void clearsConsole(String language) throws Exception {
        Texts texts = new Texts(language);
        try (TestWindow window = open(language, "First", "Second")) {
            window.selectTab("consoleTab");
            assertTrue(window.isDisabled("clearButton"));
            assertEquals(texts.get("console.clear"), window.read("clearButton", Node.class, Node::getAccessibleText));
            MenuItem clear = window.read("lines", ListView.class, list -> list.getContextMenu().getItems().stream()
                    .filter(item -> texts.get("console.clear").equals(item.getText())).findFirst().orElseThrow());
            assertTrue(TestWindow.onInterface(clear::isDisable));

            window.click("startButton");
            window.awaitText("stateLabel", texts.get("state.RUNNING"));
            window.type("command", "say old");
            window.click("sendButton");
            awaitLine(window, "INFO]: say old");
            window.click("clearButton");
            window.type("command", "say new");
            window.click("sendButton");
            awaitLine(window, "INFO]: say new");
            assertEquals(List.of("> say new", "[12:00:02] [Server thread/INFO]: say new"), consoleLines(window));

            // The console reads the whole log again when a server is selected.
            window.selectServer("Second");
            window.awaitText("serverName", "Second");
            assertEquals(List.of(), consoleLines(window));
            window.selectServer("First");
            window.awaitText("serverName", "First");
            assertEquals(List.of("> say new", "[12:00:02] [Server thread/INFO]: say new"), consoleLines(window));
            window.awaitText("stateLabel", texts.get("state.RUNNING"));

            window.click("stopButton");
            window.awaitText("stateLabel", texts.get("state.STOPPED"));
            awaitLine(window, "Exit code: 0");
            TestWindow.onInterface(() -> {
                clear.fire();
                return null;
            });
            assertEquals(List.of(), consoleLines(window));
            assertTrue(window.isDisabled("clearButton"));
            assertTrue(TestWindow.onInterface(clear::isDisable));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void wrapsConsoleLines(String language) throws Exception {
        Texts texts = new Texts(language);
        String words = "[12:00:03] [Server thread/INFO]: Mods: " + "fabric-api 1.2.3, ".repeat(40) + "end";
        String path = "/" + "very-long-folder.with.a.package".repeat(20);
        try (TestWindow window = open(language, "First")) {
            window.selectTab("consoleTab");
            assertEquals(texts.get("console.wrap"), window.read("wrapButton", Node.class, Node::getAccessibleText));
            assertTrue(isWrapped(window));
            addLines(window, List.of("short", words, path));
            awaitAtEnd(window);
            assertLinesFit(window);
            assertTrue(lineHeight(window, 1) > 2 * lineHeight(window, 0));
            assertTrue(lineHeight(window, 2) > 2 * lineHeight(window, 0));

            window.read("lines", ListView.class, list -> {
                list.getSelectionModel().select(1);
                return null;
            });
            putInClipboard("old");
            window.fireMenuItem("copy");
            TestWindow.awaitTrue("The line was not copied as one line",
                    () -> words.equals(Clipboard.getSystemClipboard().getString()));

            window.click("wrapButton");
            assertFalse(isWrapped(window));
            TestWindow.awaitTrue("The lines still wrap", () -> lineHeight(window, 1) == lineHeight(window, 0)
                    && lineHeight(window, 2) == lineHeight(window, 0));
            assertFalse(AppStorage.inHome(home).loadSettings().wrapLines());
            assertEquals(List.of("short", words, path), consoleLines(window));
        }
        // The data stays locked until the process ends, so the next start needs a copy.
        Path next = home.resolve("next");
        Files.createDirectories(next.resolve(".spawnkeeper"));
        for (String file : List.of("settings.json", "servers.json")) {
            Files.copy(home.resolve(".spawnkeeper").resolve(file), next.resolve(".spawnkeeper").resolve(file));
        }
        try (TestWindow window = TestWindow.open(next)) {
            window.selectTab("consoleTab");
            assertFalse(isWrapped(window));
            window.click("wrapButton");
            assertTrue(isWrapped(window));
        }
        assertTrue(AppStorage.inHome(next).loadSettings().wrapLines());
    }

    @Test
    void colorsPartsOfConsoleLines() throws Exception {
        String info = "[12:00:00] [Server thread/INFO]: ";
        String longWord = "[12:00:03] [Server thread/WARN]: " + "very-long-word".repeat(40);
        List<String> added = List.of(info + "Done", "[12:00:01 ERROR]: Broken", "\tat com.example.Main",
                "[12:00:02] [main/DEBUG] [mojang/Main]: Details", "plain text", "", "> list", longWord);
        try (TestWindow window = open("en", "First")) {
            window.selectTab("consoleTab");
            addLines(window, added);
            for (Theme theme : List.of(Theme.DARK, Theme.LIGHT)) {
                chooseTheme(window, new Texts("en"), theme);
                TestWindow.awaitTrue("The colors are wrong", () -> List.of(
                        List.of("-sk-muted", "-sk-info", "-sk-muted", "-sk-text"),
                        List.of("-sk-muted", "-sk-danger", "-sk-muted", "-sk-danger"),
                        List.of("-sk-danger"), List.of("-sk-muted", "-sk-debug", "-sk-muted", "-sk-text"),
                        List.of("-sk-text"), List.of(), List.of("-sk-grass"), List.of("-sk-muted", "-sk-warning", "-sk-muted", "-sk-warning"))
                        .equals(IntStream.range(0, added.size()).mapToObj(i -> colors(window, i, theme)).toList()));
            }
            // The parts are measured together, and an empty line is as high as a short one.
            assertEquals(lineHeight(window, 0), lineHeight(window, 5));
            assertTrue(lineHeight(window, 7) > 2 * lineHeight(window, 0));
            assertLinesFit(window);
            assertTrue(parts(window, 7).stream().allMatch(part -> part.getBoundsInParent().getMaxX()
                    <= part.getParent().getLayoutBounds().getWidth()));
            // The parts without text do not take the first character of a line.
            for (int index : List.of(2, 4, 6)) {
                assertEquals(0, parts(window, index).getFirst().getBoundsInParent().getMinX(), 1, added.get(index));
            }

            // Texts are found across the parts, which have one mark together.
            window.click("findButton");
            window.type("findField", "thread/info]: do");
            TestWindow.awaitTrue("The match is not marked once", () -> marks(window, 0) == 1);
            awaitMarkInView(window);
            // The menu works with the text field of the search while that has the focus.
            window.click("closeFindButton");
            window.awaitHidden("findBar");
            putInClipboard("old");
            window.fireMenuItem("selectAll");
            window.fireMenuItem("copy");
            TestWindow.awaitTrue("The lines were not copied as plain text",
                    () -> String.join("\n", added).equals(Clipboard.getSystemClipboard().getString()));
        }
    }

    /** The parts of a line that is in view, without those that are empty. */
    private static List<Text> parts(TestWindow window, int index) throws Exception {
        return window.read("lines", ListView.class, list -> ((Parent) flow(list).getVisibleCell(index)
                .lookup("ConsoleText")).getChildrenUnmodifiable().stream().map(Text.class::cast)
                .filter(part -> !part.getText().isEmpty()).toList());
    }

    /** The variables of the theme that the parts of a line use. */
    private static List<String> colors(TestWindow window, int index, Theme theme) {
        Map<String, String> names = Stream.of("muted", "text", "info", "debug", "warning", "danger", "grass")
                .map(name -> "-sk-" + name)
                .collect(Collectors.toMap(name -> ThemesTest.color(theme, name), name -> name));
        try {
            return parts(window, index).stream()
                    .map(part -> names.getOrDefault(part.getFill().toString(), "unknown")).toList();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void consoleShowsNewestLineAfterManyCommands() throws Exception {
        try (TestWindow window = open("en", "First")) {
            window.click("startButton");
            window.awaitText("stateLabel", new Texts("en").get("state.RUNNING"));
            for (boolean wrap : List.of(true, false)) {
                assertEquals(wrap, isWrapped(window));
                for (int i = 0; i < 40; i++) {
                    window.type("command", "say " + wrap + i + (i % 7 == 0 ? " long".repeat(60) : ""));
                    window.click("sendButton");
                }
                awaitLine(window, "INFO]: say " + wrap + 39);
                awaitAtEnd(window);
                window.click("wrapButton");
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void consoleFollowsNewestLine(boolean wrap) throws Exception {
        try (TestWindow window = open("en", "First")) {
            window.selectTab("consoleTab");
            if (!wrap) {
                window.click("wrapButton");
            }
            addLines(window, manyLines(0, 5000));
            awaitAtEnd(window);
            for (int i = 0; i < 6; i++) {
                addLines(window, manyLines(5000 + i * 50, 50));
                // Both happen while the new lines arrive.
                window.click("wrapButton");
                resize(window, i % 2 == 0 ? -120 : 120);
                awaitAtEnd(window);
            }
            assertEquals(5000, consoleLines(window).size());

            // New lines must not move the text while the user reads older lines. The list is full, so it loses lines too.
            scroll(window, 700);
            awaitScrolled(window);
            assertFalse(isAtEnd(window));
            Object read = window.read("lines", ListView.class, list -> flow(list).getFirstVisibleCell().getItem());
            double top = topOf(window, read);
            for (int i = 0; i < 5; i++) {
                addLines(window, manyLines(5300 + i * 7, 7));
                TestWindow.awaitTrue("The text moved", () -> Math.abs(topOf(window, read) - top) <= 1);
            }
            assertFalse(isAtEnd(window));
            // The first line can move a little, because it can be lower without wrapping.
            window.click("wrapButton");
            TestWindow.awaitTrue("The text is not shown anymore", () -> !Double.isNaN(topOf(window, read)));
            assertFalse(isAtEnd(window));

            // The distance depends on how many rows the lines need.
            for (int i = 0; i < 200 && !isAtEnd(window); i++) {
                scroll(window, -100);
            }
            awaitAtEnd(window);
            addLines(window, manyLines(6000, 50));
            awaitLine(window, "line 6049");
            awaitAtEnd(window);

            // A command always shows its answer.
            window.click("clearButton");
            addLines(window, manyLines(7000, 200));
            awaitLine(window, "line 7199");
            awaitAtEnd(window);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void findsTextInConsole(String language) throws Exception {
        Texts texts = new Texts(language);
        try (TestWindow window = open(language, "First", "Second")) {
            window.selectTab("consoleTab");
            assertEquals(texts.get("console.find"), window.read("findButton", Node.class, Node::getAccessibleText));
            addLines(window, List.of("a Match and a match", "other", "MATCH", "[12:00:00] [main/WARN]: match"));
            assertFalse(window.isShown("findBar"));
            window.pressShortcut(KeyCode.F);
            window.await("findField", TextInputControl.class, Node::isFocused);
            assertTrue(window.isDisabled("nextButton"));

            window.type("findField", "match");
            window.awaitText("findCount", texts.get("console.find.count", 1, 3));
            assertSelected(window, "a Match and a match");
            // Each rectangle begins with a move.
            TestWindow.awaitTrue("Not every match is marked", () -> marks(window, 0) == 2 && marks(window, 1) == 0
                    && marks(window, 2) == 1);
            window.click("nextButton");
            assertSelected(window, "MATCH");
            window.press("findField", KeyCode.ENTER, false);
            window.awaitText("findCount", texts.get("console.find.count", 3, 3));
            window.fireMenuItem("findNext");
            window.awaitText("findCount", texts.get("console.find.count", 1, 3));
            window.fireMenuItem("findPrevious");
            window.awaitText("findCount", texts.get("console.find.count", 3, 3));
            window.press("findField", KeyCode.ENTER, true);
            window.awaitText("findCount", texts.get("console.find.count", 2, 3));

            // New lines, the filter, and wrapping do not lose the place.
            addLines(window, List.of("new match"));
            window.awaitText("findCount", texts.get("console.find.count", 2, 4));
            window.click("wrapButton");
            TestWindow.awaitTrue("The marks are lost", () -> marks(window, 0) == 2);
            window.click("filterButton");
            window.awaitText("findCount", texts.get("console.find.count", 0, 2));
            window.click("filterButton");
            window.awaitText("findCount", texts.get("console.find.count", 2, 4));

            window.type("findField", "[main/");
            window.awaitText("findCount", texts.get("console.find.count", 1, 1));
            window.type("findField", "missing");
            window.awaitText("findCount", texts.get("console.find.none"));
            window.type("findField", "match");
            window.click("clearButton");
            window.awaitText("findCount", texts.get("console.find.none"));
            addLines(window, List.of("a match"));
            window.awaitText("findCount", texts.get("console.find.count", 0, 1));
            window.selectServer("Second");
            window.awaitText("findCount", texts.get("console.find.none"));
            window.selectServer("First");
            window.awaitText("findCount", texts.get("console.find.count", 0, 1));

            window.press("findField", KeyCode.ESCAPE, false);
            window.awaitHidden("findBar");
            TestWindow.awaitTrue("The marks stay", () -> marks(window, 0) == 0);
            // The shortcut opens the search again, with the last text.
            window.fireMenuItem("findNext");
            window.awaitText("findCount", texts.get("console.find.count", 1, 1));
            window.click("closeFindButton");
            window.awaitHidden("findBar");
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void foundLineStaysInViewUntilGoingToEnd(boolean wrap) throws Exception {
        try (TestWindow window = open("en", "First")) {
            window.selectTab("consoleTab");
            if (!wrap) {
                window.click("wrapButton");
            }
            addLines(window, manyLines(0, 5000));
            awaitAtEnd(window);
            assertFalse(window.isShown("endButton"));

            window.click("findButton");
            for (String text : List.of("line 2503", "line 16", "line 4999", "line 4990")) {
                window.type("findField", text);
                window.await("findCount", Label.class, label -> label.getText().contains(" of "));
                Object found = window.read("lines", ListView.class, list -> list.getSelectionModel().getSelectedItem());
                assertTrue(found.toString().contains(text), found.toString());
                awaitMarkInView(window);
            }
            // The end is in view, but the found line must not scroll away.
            Object found = window.read("lines", ListView.class, list -> list.getSelectionModel().getSelectedItem());
            Thread.sleep(300);
            double top = topOf(window, found);
            for (int i = 0; i < 5; i++) {
                addLines(window, manyLines(5000 + i * 100, 100));
                TestWindow.awaitTrue("The text moved", () -> Math.abs(topOf(window, found) - top) <= 1);
            }
            window.await("endButton", Node.class, button -> true);
            window.click("endButton");
            awaitAtEnd(window);
            window.awaitHidden("endButton");
            addLines(window, manyLines(5500, 100));
            awaitAtEnd(window);
            assertEquals(5000, consoleLines(window).size());

            window.click("closeFindButton");
            awaitAtEnd(window);
            scroll(window, 700);
            window.await("endButton", Node.class, button -> true);
            window.click("endButton");
            awaitAtEnd(window);
            addLines(window, manyLines(5600, 50));
            awaitAtEnd(window);
            window.awaitHidden("endButton");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void filtersConsole(String language) throws Exception {
        Texts texts = new Texts(language);
        String error = "[12:00:03] [main/ERROR]: Broken";
        String trace = "\tat com.example.Main.main(Main.java:1)";
        String nextTrace = "\tat com.example.Main.next(Main.java:2)";
        String info = "[12:00:04] [main/INFO]: Continuing";
        try (TestWindow window = open(language, "First", "Second")) {
            window.selectTab("consoleTab");
            assertEquals(texts.get("console.filter"), window.read("filterButton", Node.class, Node::getAccessibleText));
            addLines(window, manyLines(0, 4000));
            addLines(window, List.of(error, trace, info));
            List<String> all = consoleLines(window);
            awaitAtEnd(window);
            scroll(window, 700);
            awaitScrolled(window);
            assertFalse(isAtEnd(window));
            Object read = window.read("lines", ListView.class, list -> flow(list).getFirstVisibleCell().getItem());

            window.click("filterButton");
            // The ordinary lines of manyLines that follow a warning have a time and a level, except for each "at".
            List<String> problems = consoleLines(window);
            assertEquals(401, problems.stream().filter(line -> line.startsWith("[")).count());
            assertEquals(List.of(error, trace), problems.subList(problems.size() - 2, problems.size()));
            // Hidden lines still arrive, and a stack trace goes on in the next lines.
            Server server = window.read("serverList", ListView.class, list -> (Server) list.getItems().getFirst());
            server.process().log().add(info);
            server.process().log().add(error);
            addLines(window, List.of(nextTrace));
            assertEquals(problems.size() + 2, consoleLines(window).size());

            window.click("filterButton");
            assertEquals(Stream.concat(all.stream(), Stream.of(info, error, nextTrace)).toList(), consoleLines(window));
            TestWindow.awaitTrue("The console went to the end", () -> !isAtEnd(window));
            TestWindow.awaitTrue("The place is lost", () -> !Double.isNaN(topOf(window, read)));

            // A line that the user selected keeps its place, so they see what happened before it.
            window.click("filterButton");
            scroll(window, 3000);
            awaitScrolled(window);
            window.read("lines", ListView.class, list -> {
                list.layout();
                list.getSelectionModel().clearAndSelect(flow(list).getFirstVisibleCell().getIndex() + 2);
                return null;
            });
            Object selected = window.read("lines", ListView.class, list -> list.getSelectionModel().getSelectedItem());
            TestWindow.awaitTrue("The line is not shown", () -> !Double.isNaN(topOf(window, selected)));
            window.click("filterButton");
            TestWindow.awaitTrue("The selected line is lost", () -> !Double.isNaN(topOf(window, selected))
                    && selected == window.read("lines", ListView.class, list -> list.getSelectionModel().getSelectedItem()));

            // The filter also applies to other servers.
            window.click("filterButton");
            window.selectServer("Second");
            window.awaitText("serverName", "Second");
            assertEquals(List.of(), consoleLines(window));
            assertTrue(window.isDisabled("clearButton"));
            window.selectServer("First");
            window.awaitText("serverName", "First");
            assertEquals(problems.size() + 2, consoleLines(window).size());
            awaitAtEnd(window);

            // Clearing also removes the hidden lines.
            window.click("clearButton");
            window.click("filterButton");
            assertEquals(List.of(), consoleLines(window));
        }
    }

    /** The name of each line says to which level it belongs. */
    private static final List<String> LEVEL_LINES = List.of("other", "[12:00:00] [main/INFO]: info",
            "[12:00:00] [main/DEBUG]: debug", "[12:00:00] [main/TRACE]: debug", "[12:00:00] [main/WARN]: warning",
            "\tat com.example.warning", "> command", "\tat com.example.warning", "[12:00:00] [main/ERROR]: error",
            "\tat com.example.error", "[12:00:00] [main/FATAL]: error", "[12:00:00] [main/INFO]: info",
            "2013-10-01 12:00:00 [SEVERE] error");

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void choosesConsoleLevels(String language) throws Exception {
        Texts texts = new Texts(language);
        List<String> levels = List.of("ERROR", "WARNING", "INFO", "DEBUG", "OTHER");
        try (TestWindow window = open(language, "First")) {
            window.selectTab("consoleTab");
            addLines(window, LEVEL_LINES);
            List<MenuItem> menu = levelMenu(window, texts);
            assertEquals(Stream.concat(levels.stream().map(level -> texts.get("console.level." + level)),
                    Stream.of("", texts.get("console.filter"), texts.get("console.levels.all"))).toList(), itemTexts(menu));
            assertLevels(window, texts, "ERROR", "WARNING", "INFO", "DEBUG", "OTHER");
            assertFalse(isFiltered(window));

            // Each level alone, beginning with only one of them hidden.
            for (String level : levels) {
                for (String other : levels) {
                    if (!other.equals(level)) {
                        chooseLevel(window, texts, other);
                        assertTrue(isFiltered(window));
                    }
                }
                assertLevels(window, texts, level);
                // One click shows everything again.
                window.click("filterButton");
                assertFalse(isFiltered(window));
                assertLevels(window, texts, "ERROR", "WARNING", "INFO", "DEBUG", "OTHER");
            }

            chooseLevel(window, texts, "DEBUG");
            assertLevels(window, texts, "ERROR", "WARNING", "INFO", "OTHER");
            chooseLevel(window, texts, "WARNING");
            assertLevels(window, texts, "ERROR", "INFO", "OTHER");
            // Choosing the last hidden level is the same as turning the filter off.
            chooseLevel(window, texts, "WARNING");
            chooseLevel(window, texts, "DEBUG");
            assertFalse(isFiltered(window));

            window.click("filterButton");
            assertLevels(window, texts, "ERROR", "WARNING");
            chooseLevel(window, texts, "WARNING");
            assertLevels(window, texts, "ERROR");
            chooseLevel(window, texts, "ERROR");
            assertLevels(window, texts);
            fireLevelItem(window, texts, "console.filter");
            assertLevels(window, texts, "ERROR", "WARNING");
            fireLevelItem(window, texts, "console.levels.all");
            assertFalse(isFiltered(window));
            assertEquals(LEVEL_LINES, consoleLines(window));

            // The button opens the same menu.
            window.click("levelsButton");
            List<MenuItem> buttonMenu = window.read("filterButton", ToggleButton.class, button -> {
                assertTrue(button.getContextMenu().isShowing());
                return List.copyOf(button.getContextMenu().getItems());
            });
            assertEquals(itemTexts(menu), itemTexts(buttonMenu));
            chooseLevel(buttonMenu, texts, "INFO");
            assertLevels(window, texts, "ERROR", "WARNING", "DEBUG", "OTHER");
        }
    }

    @Test
    void newLinesFollowChosenLevels() throws Exception {
        Texts texts = new Texts("en");
        try (TestWindow window = open("en", "First")) {
            window.selectTab("consoleTab");
            window.click("filterButton");
            assertEquals(texts.get("console.filter.none"),
                    window.read("lines", ListView.class, list -> ((Label) list.getPlaceholder()).getText()));
            chooseLevel(window, texts, "WARNING");
            addLines(window, LEVEL_LINES);
            assertLevels(window, texts, "ERROR");
            // A stack trace can go on in lines that arrive later, also after another level was chosen.
            addLines(window, List.of("\tat com.example.next.error"));
            chooseLevel(window, texts, "WARNING");
            chooseLevel(window, texts, "ERROR");
            Server server = window.read("serverList", ListView.class, list -> (Server) list.getItems().getFirst());
            server.process().log().add("\tat com.example.last.error");
            addLines(window, List.of("> list"));
            assertLevels(window, texts, "WARNING", "> list");
            window.click("filterButton");
            assertEquals(Stream.concat(LEVEL_LINES.stream(), Stream.of("\tat com.example.next.error",
                    "\tat com.example.last.error", "> list")).toList(), consoleLines(window));
        }
    }

    @Test
    void changingLevelsKeepsSelectionSearchAndPlace() throws Exception {
        Texts texts = new Texts("en");
        try (TestWindow window = open("en", "First")) {
            window.selectTab("consoleTab");
            addLines(window, manyLines(0, 2000));
            awaitAtEnd(window);
            window.click("findButton");
            window.type("findField", "line 1006");
            window.awaitText("findCount", texts.get("console.find.count", 1, 1));
            awaitMarkInView(window);
            awaitScrolled(window);
            Object found = window.read("lines", ListView.class, list -> list.getSelectionModel().getSelectedItem());
            double top = topOf(window, found);
            // It is a warning, which stays while the lines around it disappear and return.
            for (String level : List.of("INFO", "OTHER", "ERROR", "INFO")) {
                chooseLevel(window, texts, level);
                awaitScrolled(window);
                assertEquals(top, topOf(window, found), 1);
                assertEquals(List.of(found), selectedLines(window));
                assertEquals(texts.get("console.find.count", 1, 1),
                        window.read("findCount", Label.class, Label::getText));
            }

            // Hidden lines are neither selected nor found, and no other line takes their place.
            chooseLevel(window, texts, "WARNING");
            assertEquals(List.of(), selectedLines(window));
            window.awaitText("findCount", texts.get("console.find.none"));
            window.click("filterButton");
            window.awaitText("findCount", texts.get("console.find.count", 1, 1));
            awaitScrolled(window);
            assertFalse(Double.isNaN(topOf(window, found)));

            // Several selected lines stay selected, except for the hidden ones.
            window.read("lines", ListView.class, list -> {
                list.getSelectionModel().clearSelection();
                list.getSelectionModel().selectIndices(1005, 1006, 1016);
                return null;
            });
            chooseLevel(window, texts, "INFO");
            assertEquals(2, selectedLines(window).size());
            assertTrue(selectedLines(window).stream().allMatch(line -> line.toString().contains("/WARN]")));
        }
    }

    private static List<?> selectedLines(TestWindow window) throws Exception {
        return window.read("lines", ListView.class,
                list -> List.copyOf(((ListView<?>) list).getSelectionModel().getSelectedItems()));
    }

    private static boolean isFiltered(TestWindow window) throws Exception {
        return window.read("filterButton", ToggleButton.class, ToggleButton::isSelected);
    }

    private static List<MenuItem> levelMenu(TestWindow window, Texts texts) throws Exception {
        return window.read("lines", ListView.class, list -> ((ListView<?>) list).getContextMenu().getItems().stream()
                .filter(item -> texts.get("console.levels").equals(item.getText()))
                .flatMap(item -> ((Menu) item).getItems().stream()).toList());
    }

    private static MenuItem levelItem(List<MenuItem> menu, Texts texts, String key) {
        return menu.stream().filter(item -> texts.get(key).equals(item.getText())).findFirst().orElseThrow();
    }

    private static void fireLevelItem(TestWindow window, Texts texts, String key) throws Exception {
        MenuItem item = levelItem(levelMenu(window, texts), texts, key);
        TestWindow.onInterface(() -> {
            item.fire();
            return null;
        });
    }

    private static void chooseLevel(TestWindow window, Texts texts, String level) throws Exception {
        chooseLevel(levelMenu(window, texts), texts, level);
    }

    private static void chooseLevel(List<MenuItem> menu, Texts texts, String level) throws Exception {
        CheckMenuItem item = (CheckMenuItem) levelItem(menu, texts, "console.level." + level);
        TestWindow.onInterface(() -> {
            // A click does both.
            item.setSelected(!item.isSelected());
            item.fire();
            return null;
        });
    }

    /** Checks the lines and both menus. Commands are always shown. */
    private static void assertLevels(TestWindow window, Texts texts, String... expected) throws Exception {
        List<String> levels = Stream.of(expected).filter(text -> !text.startsWith(">")).toList();
        List<String> ends = Stream.concat(levels.stream().map(level -> level.toLowerCase(Locale.ROOT)),
                Stream.of("command")).toList();
        List<String> lines = Stream.concat(
                LEVEL_LINES.stream().filter(line -> ends.stream().anyMatch(line::endsWith)),
                Stream.of(expected).filter(text -> text.startsWith(">"))).toList();
        assertEquals(lines, consoleLines(window));
        List<MenuItem> buttonMenu = window.read("filterButton", ToggleButton.class,
                button -> List.copyOf(button.getContextMenu().getItems()));
        for (List<MenuItem> menu : List.of(levelMenu(window, texts), buttonMenu)) {
            assertEquals(levels.stream().map(level -> texts.get("console.level." + level)).toList(),
                    TestWindow.onInterface(() -> menu.stream()
                            .filter(item -> item instanceof CheckMenuItem check && check.isSelected())
                            .map(MenuItem::getText).toList()));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void copiesAndSavesConsole(String language) throws Exception {
        Texts texts = new Texts(language);
        try (TestWindow window = open(language, "First")) {
            window.selectTab("consoleTab");
            assertTrue(window.isDisabled("copyAllButton"));
            assertTrue(window.isDisabled("saveButton"));
            List<String> added = List.of("first", "[12:00:00] [main/WARN]: second", "[12:00:00] [main/INFO]: третья");
            addLines(window, added);
            // The filter only hides lines.
            window.click("filterButton");
            assertEquals(1, consoleLines(window).size());
            putInClipboard("old");
            window.click("copyAllButton");
            assertEquals(String.join("\n", added),
                    TestWindow.onInterface(() -> Clipboard.getSystemClipboard().getString()));

            Path file = home.resolve("console.txt");
            ConsoleController console = window.console();
            Platform.runLater(() -> console.saveTo(file.toFile()));
            TestWindow.answer("Spawnkeeper", texts.get("action.close"));
            assertEquals(added, Files.readAllLines(file));
            Platform.runLater(() -> console.saveTo(home.resolve("missing").resolve("console.txt").toFile()));
            TestWindow.answer(texts.get("error.title"), texts.get("action.close"));
            TestWindow.awaitNoDialogs();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void consoleMenuRepeatsActions(String language) throws Exception {
        Texts texts = new Texts(language);
        try (TestWindow window = open(language, "First")) {
            window.selectTab("consoleTab");
            Map<String, MenuItem> menu = window.read("lines", ListView.class, list -> ((ListView<?>) list).getContextMenu()
                    .getItems().stream().filter(item -> item.getText() != null)
                    .collect(Collectors.toMap(MenuItem::getText, item -> item)));
            assertEquals(Stream.of("copy", "copy-all", "find", "levels", "end", "save", "logs", "clear")
                    .map(key -> texts.get("console." + key)).collect(Collectors.toSet()), menu.keySet());
            assertEquals(Stream.of("find", "levels").map(key -> texts.get("console." + key))
                    .collect(Collectors.toSet()), enabled(menu));

            // Without the folder, there is nothing to open.
            assertTrue(window.isDisabled("logsButton"));
            Files.createDirectory(servers.resolve("First").resolve("logs"));
            window.await("logsButton", Node.class, button -> !button.isDisabled());
            addLines(window, List.of("one"));
            window.read("lines", ListView.class, list -> {
                list.getSelectionModel().select(0);
                return null;
            });
            assertEquals(Stream.of("copy", "copy-all", "find", "levels", "save", "logs", "clear")
                    .map(key -> texts.get("console." + key)).collect(Collectors.toSet()), enabled(menu));

            TestWindow.onInterface(() -> {
                ((Menu) menu.get(texts.get("console.levels"))).getItems().stream()
                        .filter(item -> texts.get("console.filter").equals(item.getText())).forEach(MenuItem::fire);
                menu.get(texts.get("console.find")).fire();
                return null;
            });
            assertTrue(window.isShown("findBar"));
            assertTrue(window.read("filterButton", ToggleButton.class, ToggleButton::isSelected));

            // The shortcuts of the search belong to the console.
            window.click("closeFindButton");
            window.selectTab("settingsTab");
            window.pressShortcut(KeyCode.F);
            window.selectTab("consoleTab");
            window.await("lines", ListView.class, list -> true);
            assertFalse(window.isShown("findBar"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void consoleFitsIntoSmallestWindow(String language) throws Exception {
        List<String> buttons = List.of("findButton", "filterButton", "levelsButton", "wrapButton", "clearButton", "copyAllButton",
                "saveButton", "logsButton", "endButton", "sendButton");
        try (TestWindow window = open(language, "First")) {
            window.click("startButton");
            window.awaitText("stateLabel", new Texts(language).get("state.RUNNING"));
            window.read("lines", ListView.class, list -> {
                Stage stage = (Stage) list.getScene().getWindow();
                stage.setWidth(stage.getMinWidth());
                stage.setHeight(stage.getMinHeight());
                return null;
            });
            addLines(window, manyLines(0, 100));
            scroll(window, 700);
            // The server repeats the text, which shows the notice about Java.
            window.type("command", "UnsupportedClassVersionError");
            window.click("sendButton");
            window.await("javaHint", Label.class, hint -> true);
            awaitAtEnd(window);
            scroll(window, 700);
            for (String button : buttons) {
                window.await(button, Node.class, node -> node.getScene().getRoot().getLayoutBounds()
                        .contains(node.localToScene(node.getLayoutBounds())));
            }
            // They must not cover each other either.
            double send = window.read("sendButton", Node.class, node -> node.localToScene(0, 0).getY());
            for (String button : buttons.subList(0, buttons.size() - 1)) {
                assertTrue(window.read(button, Node.class,
                        node -> node.localToScene(node.getLayoutBounds()).getMaxY()) <= send, button);
            }
        }
    }

    private static Set<String> enabled(Map<String, MenuItem> menu) throws Exception {
        return TestWindow.onInterface(() -> menu.values().stream().filter(item -> !item.isDisable())
                .map(MenuItem::getText).collect(Collectors.toSet()));
    }

    private static void assertSelected(TestWindow window, String line) throws Exception {
        assertEquals(line, window.read("lines", ListView.class,
                list -> list.getSelectionModel().getSelectedItem().toString()));
    }

    /** How many matches are marked in a line that is in view. */
    private static long marks(TestWindow window, int index) throws Exception {
        return window.read("lines", ListView.class, list -> {
            list.layout();
            return flow(list).getVisibleCell(index).lookupAll(".console-match").stream()
                    .flatMap(node -> ((javafx.scene.shape.Path) node).getElements().stream()).filter(MoveTo.class::isInstance).count();
        });
    }

    /** Waits until the marked text of the selected line can be seen, also in a long line. */
    private static void awaitMarkInView(TestWindow window) throws Exception {
        TestWindow.awaitTrue("The found text is not in view", () -> window.read("lines", ListView.class, list -> {
            list.layout();
            IndexedCell<?> cell = flow(list).getVisibleCell(list.getSelectionModel().getSelectedIndex());
            Node mark = cell == null ? null : cell.lookup(".console-match");
            return mark != null && list.localToScene(list.getLayoutBounds())
                    .contains(mark.localToScene(mark.getLayoutBounds()));
        }));
    }

    /** The list estimates where its end is, so lines close to it can be hard to reach. */
    @Test
    void findsLinesCloseToEnd() throws Exception {
        try (TestWindow window = open("en", "First")) {
            window.selectTab("consoleTab");
            addLines(window, manyLines(0, 5000));
            window.click("findButton");
            for (int i = 0; i < 10; i++) {
                resize(window, i < 5 ? -28 : 28);
                for (String text : List.of("line 2503", "line 16", "line " + (4999 - i % 3))) {
                    window.type("findField", text);
                    awaitMarkInView(window);
                }
            }
        }
    }

    @Test
    void resizingKeepsPlace() throws Exception {
        try (TestWindow window = open("en", "First")) {
            window.selectTab("consoleTab");
            addLines(window, manyLines(0, 5000));
            window.click("findButton");
            for (String text : List.of("line 503", "line 4990", "line 2506")) {
                window.type("findField", text);
                awaitMarkInView(window);
                drawnFrames(window, 8);
                Object found = window.read("lines", ListView.class, list -> list.getSelectionModel().getSelectedItem());
                double top = topOf(window, found);
                for (int i = 0; i < 4; i++) {
                    resize(window, i % 2 == 0 ? -200 : 200);
                    drawnFrames(window, 8);
                    TestWindow.awaitTrue("The text moved", () -> Math.abs(topOf(window, found) - top) <= 1.5);
                }
            }
        }
    }

    /**
     * Whether each of the next frames shows the end of the console. Between the frames, the list can have a wrong
     * position, which is corrected before anything is drawn.
     */
    private static List<Boolean> drawnFrames(TestWindow window, int count) throws Exception {
        List<Boolean> frames = new ArrayList<>();
        CompletableFuture<Void> done = new CompletableFuture<>();
        window.read("lines", ListView.class, list -> {
            Scene scene = list.getScene();
            // The console added its listener before, so it has already corrected the position.
            scene.addPostLayoutPulseListener(new Runnable() {
                @Override
                public void run() {
                    IndexedCell<?> last = flow(list).getVisibleCell(list.getItems().size() - 1);
                    frames.add(last != null
                            && last.getLayoutY() + last.getHeight() <= flow(list).getViewportLength() + 1);
                    if (frames.size() < count) {
                        Platform.requestNextPulse();
                    } else {
                        scene.removePostLayoutPulseListener(this);
                        done.complete(null);
                    }
                }
            });
            Platform.requestNextPulse();
            return null;
        });
        done.get(TestWindow.TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        return frames;
    }

    /** The position that the list reports is an estimate, and depends on the size of the window and on its lines. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void scrollingUpLeavesEnd(boolean beforeLayout) throws Exception {
        try (TestWindow window = open("en", "First")) {
            window.selectTab("consoleTab");
            addLines(window, manyLines(0, 97));
            for (int i = 0; i < 25; i++) {
                resize(window, i < 12 ? -14 : 14);
                addLines(window, manyLines(100 + i, 1));
                awaitAtEnd(window);
                if (beforeLayout) {
                    // Twice, so the same lines are new to the list again.
                    TestWindow.onInterface(() -> {
                        window.click("filterButton");
                        window.click("filterButton");
                        scroll(window, 700);
                        return null;
                    });
                } else {
                    scroll(window, 700);
                }
                assertEquals(List.of(), drawnFrames(window, 8).stream().filter(atEnd -> atEnd).toList(),
                        "The console went back to the end at step " + i);
                window.click("endButton");
            }
        }
    }

    /** Lines of all lengths, also with words that are longer than the window. */
    private static List<String> manyLines(int start, int count) {
        return IntStream.range(start, start + count).mapToObj(i -> switch (i % 10) {
            case 3 -> "    at " + "com.example.package".repeat(25) + " line " + i;
            case 6 -> "[12:00:03] [Server thread/WARN]: " + "some words ".repeat(5 + i % 60) + "line " + i;
            default -> "[12:00:03] [Server thread/INFO]: line " + i;
        }).toList();
    }

    private static void addLines(TestWindow window, List<String> added) throws Exception {
        Server server = window.read("serverList", ListView.class, list -> (Server) list.getItems().getFirst());
        added.forEach(server.process().log()::add);
        awaitLine(window, added.getLast());
    }

    private static boolean isWrapped(TestWindow window) throws Exception {
        return window.read("wrapButton", ToggleButton.class, ToggleButton::isSelected);
    }

    private static double lineHeight(TestWindow window, int index) throws Exception {
        return window.read("lines", ListView.class, list -> flow(list).getVisibleCell(index).getHeight());
    }

    private static void assertLinesFit(TestWindow window) throws Exception {
        boolean scrollsSideways = window.read("lines", ListView.class,
                list -> ((ListView<?>) list).lookupAll(".scroll-bar").stream().map(ScrollBar.class::cast)
                        .anyMatch(bar -> bar.getOrientation() == Orientation.HORIZONTAL && bar.isVisible()));
        assertFalse(scrollsSideways);
    }

    private static void resize(TestWindow window, double difference) throws Exception {
        window.read("lines", ListView.class, list -> {
            Window stage = list.getScene().getWindow();
            stage.setWidth(stage.getWidth() + difference);
            stage.setHeight(stage.getHeight() + difference / 2);
            return null;
        });
    }

    /** Turns the mouse wheel over the console. Positive values show older lines. */
    private static void scroll(TestWindow window, double pixels) throws Exception {
        window.read("lines", ListView.class, list -> {
            Event.fireEvent(flow(list), new ScrollEvent(ScrollEvent.SCROLL, 0, 0, 0, 0, false, false, false, false,
                    false, false, 0, pixels, 0, pixels, ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                    ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
            return null;
        });
    }

    /**
     * Waits until the console has its final position. Call it before reading the position after scrolling: until the next
     * frame, a layout can move the text for a moment, and only then does the console move it back.
     */
    private static void awaitScrolled(TestWindow window) throws Exception {
        drawnFrames(window, 8);
    }

    /** The position of a line in the console, or NaN if it is not shown. */
    private static double topOf(TestWindow window, Object line) throws Exception {
        return window.read("lines", ListView.class, list -> {
            list.layout();
            VirtualFlow<?> flow = flow(list);
            return IntStream.rangeClosed(flow.getFirstVisibleCell().getIndex(), flow.getLastVisibleCell().getIndex())
                    .mapToObj(flow::getVisibleCell).filter(cell -> line.equals(cell.getItem()))
                    .mapToDouble(IndexedCell::getLayoutY).findFirst().orElse(Double.NaN);
        });
    }

    private static void awaitAtEnd(TestWindow window) throws Exception {
        // Also after the next layout, in case the console only passed the end.
        for (int i = 0; i < 3; i++) {
            TestWindow.awaitTrue("The console does not show the end of the newest line", () -> isAtEnd(window));
            Thread.sleep(50);
        }
        assertTrue(isAtEnd(window));
    }

    private static boolean isAtEnd(TestWindow window) throws Exception {
        return window.read("lines", ListView.class, list -> {
            list.layout();
            VirtualFlow<?> flow = flow(list);
            IndexedCell<?> last = flow.getVisibleCell(list.getItems().size() - 1);
            if (last == null) {
                return false;
            }
            double end = last.getLayoutY() + last.getHeight();
            return end <= flow.getViewportLength() + 1
                    && (end >= flow.getViewportLength() - 1 || flow.getFirstVisibleCell().getIndex() == 0);
        });
    }

    private static VirtualFlow<?> flow(ListView<?> list) {
        return (VirtualFlow<?>) list.lookup(".virtual-flow");
    }

    private static void awaitLine(TestWindow window, String end) throws Exception {
        window.await("lines", ListView.class, list -> ((ListView<?>) list).getItems().stream()
                .anyMatch(line -> line.toString().endsWith(end)));
    }

    private static List<String> consoleLines(TestWindow window) throws Exception {
        return window.read("lines", ListView.class,
                list -> ((ListView<?>) list).getItems().stream().map(Object::toString).toList());
    }

    @Test
    void overviewFollowsServer() throws Exception {
        String unknown = "\u2013";
        try (TestWindow window = open("en", "First", "Second")) {
            PropertiesFile.update(servers.resolve("Second").resolve("server.properties"),
                    Map.of("server-port", "25570", "max-players", "7"));
            window.click("dashboardButton");
            window.awaitText("portValue", "25565");
            window.selectServer("Second");
            window.awaitText("portValue", "25570");
            for (String value : List.of("playersValue", "uptimeValue", "cpuValue", "downloadValue", "uploadValue")) {
                window.awaitText(value, unknown);
            }
            window.awaitText("memoryValue", unknown + " / 512 MB");

            window.click("startButton");
            // Starting shows the console.
            window.await("lines", ListView.class, list -> true);
            window.click("dashboardButton");
            window.awaitText("playersValue", "0 / 7");
            window.await("uptimeValue", Label.class, label -> label.getText().matches("0:00:\\d\\d"));
            window.await("memoryValue", Label.class, label -> label.getText().matches("\\d+ / 512 MB"));

            for (String chart : List.of("playersChart", "cpuChart", "memoryChart", "networkChart")) {
                window.await(chart, UsageChart.class, shown -> shown.lineCount() > 0);
            }
            window.await("highestMemory", Label.class,
                    label -> label.getText().matches("Highest since the start: \\d+ MB"));
            window.await("highestCpu", Label.class,
                    label -> label.getText().matches("Highest since the start: [\\d.]+%"));

            window.selectServer("First");
            window.awaitText("playersValue", unknown);
            window.await("memoryChart", UsageChart.class, chart -> chart.lineCount() == 0);
            window.awaitText("highestMemory", "Highest since the start: " + unknown);
            window.awaitText("memoryValue", unknown + " / 512 MB");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void dashboardShowsDetails(String language) throws Exception {
        Texts texts = new Texts(language);
        String unknown = "\u2013";
        try (TestWindow window = open(language, "First", "Second")) {
            Path directory = servers.resolve("First");
            Files.write(Files.createDirectories(directory.resolve("world")).resolve("level.dat"),
                    new byte[3 * 1024 * 1024]);
            window.click("dashboardButton");
            // Known without a running server.
            window.awaitText("worldsSize", texts.get("unit.mb", language.equals("ru") ? "3,0" : "3.0"));
            window.awaitText("backupsSize", texts.get("unit.mb", language.equals("ru") ? "0,0" : "0.0"));
            for (String size : List.of("totalSize", "freeSpace")) {
                window.await(size, Label.class, label -> !label.getText().equals(unknown));
            }
            window.await("javaVersion", Label.class, label -> Runtime.version().toString().startsWith(label.getText()));
            // The type of the test server is not known, and nothing has happened yet.
            for (String value : List.of("serverType", "minecraftVersion", "lastStart", "crashes", "automaticRestarts",
                    "lastBackup", "backupResult")) {
                window.awaitText(value, unknown);
            }
            window.awaitText("nextBackup", texts.get("overview.backup.next.off"));

            window.fireMenuItem("backUp");
            window.await("backups", ListView.class, list -> !list.getItems().isEmpty());
            window.click("startButton");
            window.awaitText("stateLabel", texts.get("state.RUNNING"));
            window.type("command", "crash");
            window.click("sendButton");
            window.awaitText("stateLabel", texts.get("state.CRASHED"));
            window.click("dashboardButton");
            window.awaitText("backupResult", texts.get("overview.backup.successful"));
            window.awaitText("crashes", "1");
            window.awaitText("automaticRestarts", "0");
            for (String time : List.of("lastStart", "lastBackup")) {
                window.await(time, Label.class, label -> !label.getText().equals(unknown));
            }

            window.selectServer("Second");
            for (String value : List.of("worldsSize", "lastStart", "crashes", "lastBackup")) {
                window.awaitText(value, unknown);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void copiesAddress(String language) throws Exception {
        Texts texts = new Texts(language);
        String previous = TestWindow.onInterface(() -> Clipboard.getSystemClipboard().getString());
        try (TestWindow window = open(language, "First", "Second")) {
            Path properties = servers.resolve("First").resolve("server.properties");
            PropertiesFile.update(properties, Map.of("server-ip", "127.0.0.1", "server-port", "25570"));
            window.click("dashboardButton");
            copyAddress(window, texts, "127.0.0.1:25570");
            window.awaitText("addressNote", texts.get("overview.address.note.COMPUTER"));

            window.click("startButton");
            window.awaitText("stateLabel", texts.get("state.RUNNING"));
            // The running server still uses the previous address.
            PropertiesFile.update(properties, Map.of("server-ip", "", "server-port", "25580"));
            window.click("dashboardButton");
            window.awaitText("portValue", "25570");
            copyAddress(window, texts, "127.0.0.1:25570");
            window.click("stopButton");
            window.awaitText("portValue", "25580");

            // The other addresses depend on the computer, but this one always exists.
            window.selectServer("Second");
            window.awaitText("portValue", "25565");
            window.read("address", ComboBox.class, list -> {
                list.getSelectionModel().selectLast();
                return null;
            });
            copyAddress(window, texts, "localhost");

            PropertiesFile.update(servers.resolve("Second").resolve("server.properties"), Map.of("server-port", "0"));
            window.awaitText("addressNote", texts.get("overview.address.note.none"));
            assertTrue(window.isDisabled("copyAddressButton"));
        } finally {
            if (previous != null) {
                putInClipboard(previous);
            }
        }
    }

    private static void copyAddress(TestWindow window, Texts texts, String expected) throws Exception {
        putInClipboard("");
        window.await("address", ComboBox.class,
                list -> list.getValue() instanceof PlayerAddress address && address.text().equals(expected));
        window.click("copyAddressButton");
        window.awaitText("addressNote", texts.get("overview.address.copied"));
        assertEquals(expected, TestWindow.onInterface(() -> Clipboard.getSystemClipboard().getString()));
    }

    private static void putInClipboard(String text) throws Exception {
        TestWindow.onInterface(() -> Clipboard.getSystemClipboard().setContent(Map.of(DataFormat.PLAIN_TEXT, text)));
    }

    @Test
    void keepsRunningIfExitIsCanceled() throws Exception {
        Texts texts = new Texts("en");
        try (TestWindow window = open("en", "First")) {
            window.click("startButton");
            window.awaitText("stateLabel", texts.get("state.RUNNING"));
            window.fireMenuItem("exit");
            TestWindow.answer("Spawnkeeper", texts.get("action.cancel"));
            window.click("stopButton");
            assertStopped(window, texts);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void choosesWhenBackupsAreMade(String language) throws Exception {
        Texts texts = new Texts(language);
        try (TestWindow window = open(language, "First", "Second")) {
            window.selectTab("backupsTab");
            window.await("mode", ComboBox.class, box -> box.getValue() == Mode.OFF);
            assertFalse(window.isShown("interval") || window.isShown("time") || window.isShown("days"));
            assertTrue(window.isDisabled("keep"));
            window.awaitText("next", "");

            choose(window, "mode", Mode.INTERVAL);
            choose(window, "interval", 6);
            assertFalse(window.isShown("time") || window.isShown("days"));
            assertEquals(new BackupSchedule(6, 10), savedSchedule());

            choose(window, "mode", Mode.DAILY);
            choose(window, "time", LocalTime.of(23, 30));
            choose(window, "keep", 20);
            assertFalse(window.isShown("interval") || window.isShown("days"));
            BackupSchedule daily = savedSchedule();
            assertEquals(BackupSchedule.daily(LocalTime.of(23, 30), 20, daily.since()), daily);
            Instant planned = daily.nextAfter(daily.since(), ZoneId.systemDefault());
            window.awaitText("next", texts.get("backups.auto.next",
                    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(Locale.forLanguageTag(language))
                            .format(planned.atZone(ZoneId.systemDefault()))));

            choose(window, "mode", Mode.WEEKLY);
            // At least one day must stay.
            assertTrue(window.isDisabled("MONDAY"));
            window.click("SATURDAY");
            window.click("MONDAY");
            assertTrue(window.isDisabled("SATURDAY"));
            assertEquals(Set.of(DayOfWeek.SATURDAY), savedSchedule().days());

            window.selectServer("Second");
            window.await("mode", ComboBox.class, box -> box.getValue() == Mode.OFF);
            window.selectServer("First");
            window.await("mode", ComboBox.class, box -> box.getValue() == Mode.WEEKLY);
            window.await("time", ComboBox.class, box -> LocalTime.of(23, 30).equals(box.getValue()));
            window.await("SATURDAY", CheckBox.class, CheckBox::isSelected);
            assertEquals(Set.of(DayOfWeek.SATURDAY), savedSchedule().days());

            choose(window, "mode", Mode.OFF);
            window.awaitText("next", "");
            assertEquals(new BackupSchedule(0, 20), savedSchedule());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru"})
    void explainsBackupsOfFolia(String language) throws Exception {
        Texts texts = new Texts(language);
        prepare(language, "First", "Second");
        Path directory = servers.resolve("First");
        FakeServer.createFoliaJar(directory);
        Files.writeString(Files.createDirectory(directory.resolve("world")).resolve("level.dat"), "world");
        AppStorage.inHome(home).saveBackupSchedules(Map.of(savedServer().id(), new BackupSchedule(6, 10)));
        try (TestWindow window = TestWindow.open(home)) {
            window.selectTab("backupsTab");
            window.awaitText("problem", texts.get("backups.auto.folia"));
            window.awaitText("next", "");
            window.click("dashboardButton");
            window.awaitText("nextBackup", texts.get("overview.backup.next.folia"));

            window.click("startButton");
            window.awaitText("stateLabel", texts.get("state.RUNNING"));
            window.selectTab("backupsTab");
            window.click("createButton");
            TestWindow.awaitTrue("The dialog does not explain the problem", () -> Window.getWindows().stream()
                    .map(shown -> shown.getScene().getRoot()).filter(DialogPane.class::isInstance)
                    .anyMatch(dialog -> texts.get("error.backup.folia").equals(((DialogPane) dialog).getContentText())));
            TestWindow.onInterface(() -> {
                List.copyOf(Window.getWindows()).stream()
                        .filter(shown -> shown.getScene().getRoot() instanceof DialogPane).forEach(Window::hide);
                return null;
            });
            window.awaitText("problem", texts.get("backups.auto.folia"));
            window.click("stopButton");
            assertStopped(window, texts);
            window.selectTab("backupsTab");
            window.click("createButton");
            window.await("backups", ListView.class, list -> list.getItems().size() == 1);

            // A saved schedule can be turned off, but not on again.
            choose(window, "mode", Mode.OFF);
            assertEquals(new BackupSchedule(0, 10), savedSchedule());
            assertTrue(window.isDisabled("mode"));

            window.selectServer("Second");
            window.awaitHidden("problem");
            window.await("mode", ComboBox.class, box -> !box.isDisabled());
            choose(window, "mode", Mode.INTERVAL);
        }
    }

    @SuppressWarnings("unchecked")
    private static void choose(TestWindow window, String id, Object value) throws Exception {
        window.await(id, ComboBox.class, box -> !box.isDisabled());
        window.read(id, ComboBox.class, box -> {
            assertTrue(box.getItems().contains(value));
            box.setValue(value);
            return null;
        });
    }

    private BackupSchedule savedSchedule() throws Exception {
        return AppStorage.inHome(home).loadBackupSchedules().get(savedServer().id());
    }

    private static void assertDashboard(TestWindow window, Texts texts) throws Exception {
        window.await("overview", Region.class, pane -> pane.getWidth() > 0 && pane.getHeight() > 0);
        window.awaitText("portValue", "25565");
        assertFalse(window.isShown("tabs"));
        assertHeader(window, texts);
    }

    private static void assertTab(TestWindow window, String tab, Texts texts) throws Exception {
        assertTab(window, tab, "First");
        assertHeader(window, texts);
    }

    private static void assertTab(TestWindow window, String tab, String server) throws Exception {
        window.await("tabs", TabPane.class,
                pane -> tab.equals(pane.getSelectionModel().getSelectedItem().getId()));
        assertFalse(window.isShown("overview"));
        window.awaitText("serverName", server);
    }

    /** The name, state, and actions of the stopped server. */
    private static void assertHeader(TestWindow window, Texts texts) throws Exception {
        window.awaitText("serverName", "First");
        window.awaitText("stateLabel", texts.get("state.STOPPED"));
        assertTrue(window.isShown("startButton"));
    }

    private static void assertStopped(TestWindow window, Texts texts) throws Exception {
        window.awaitText("stateLabel", texts.get("state.STOPPED"));
        assertFalse(window.isDisabled("startButton"));
        for (String button : List.of("stopButton", "restartButton", "killButton")) {
            assertFalse(window.isShown(button), button);
        }
        assertFalse(window.isMenuItemDisabled("start"));
        assertTrue(window.isMenuItemDisabled("stop"));
        assertTrue(window.isMenuItemDisabled("restart"));
        assertFalse(window.isMenuItemDisabled("removeServer"));
        assertFalse(window.isMenuItemDisabled("deleteServer"));
        assertFalse(window.isDisabled("deleteServerButton"));
        window.selectTab("settingsTab");
        assertFalse(window.isDisabled("removeButton"));
        window.selectTab("consoleTab");
        assertTrue(window.isDisabled("command"));
        assertTrue(window.isDisabled("sendButton"));
    }

}
