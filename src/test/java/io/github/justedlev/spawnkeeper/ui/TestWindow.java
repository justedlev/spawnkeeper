package io.github.justedlev.spawnkeeper.ui;

import io.github.justedlev.spawnkeeper.SpawnkeeperApplication;
import io.github.justedlev.spawnkeeper.server.Server;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The real application in a window, with its data in another home folder.
 *
 * <p>Controls are found by their {@code fx:id} and only while they are shown, so the layout can change freely. All
 * methods can be called from the test thread. Closing it stops the servers, and fails if the interface threw an
 * exception that nothing else noticed.
 */
final class TestWindow implements AutoCloseable {

    static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final SpawnkeeperApplication application;
    private Stage stage;
    private List<Server> servers = List.of();

    private TestWindow(SpawnkeeperApplication application) {
        this.application = application;
    }

    static TestWindow open(Path home) throws Exception {
        TestWindow window = new TestWindow(createApplication(home));
        try {
            onInterface(() -> {
                window.stage = new Stage();
                window.application.start(window.stage);
                return null;
            });
            window.servers = window.read("serverList", ListView.class,
                    list -> ((ListView<?>) list).getItems().stream().map(Server.class::cast).toList());
            return window;
        } catch (Throwable e) {
            try {
                window.close();
            } catch (Throwable suppressed) {
                e.addSuppressed(suppressed);
            }
            throw e;
        }
    }

    /** The application chooses its data folder when it is created, so the real one is never used. */
    private static SpawnkeeperApplication createApplication(Path home) {
        String realHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        try {
            return new SpawnkeeperApplication();
        } finally {
            System.setProperty("user.home", realHome);
        }
    }

    /** Waits until a control is shown and its value matches. */
    <T extends Node> void await(String id, Class<T> type, Predicate<T> condition) throws Exception {
        awaitTrue("#" + id + " did not reach the expected state",
                () -> shown(id, type).filter(condition).findFirst().isPresent());
    }

    void awaitText(String id, String text) throws Exception {
        await(id, Labeled.class, label -> label.getText().equals(text));
    }

    void awaitHidden(String id) throws Exception {
        awaitTrue("#" + id + " is still shown", () -> !isShown(id));
    }

    boolean isShown(String id) throws Exception {
        return onInterface(() -> shown(id, Node.class).findFirst().isPresent());
    }

    boolean isDisabled(String id) throws Exception {
        return read(id, Node.class, Node::isDisabled);
    }

    /** Waits until a control is shown and reads a value from it. */
    <T extends Node, R> R read(String id, Class<T> type, Function<T, R> value) throws Exception {
        await(id, type, node -> true);
        return onInterface(() -> value.apply(shown(id, type).findFirst().orElseThrow()));
    }

    /** Waits until a button can be used and presses it. */
    void click(String id) throws Exception {
        await(id, ButtonBase.class, button -> !button.isDisabled());
        onInterface(() -> {
            shown(id, ButtonBase.class).findFirst().orElseThrow().fire();
            return null;
        });
    }

    void type(String id, String text) throws Exception {
        await(id, TextInputControl.class, field -> !field.isDisabled() && field.isEditable());
        onInterface(() -> {
            shown(id, TextInputControl.class).findFirst().orElseThrow().setText(text);
            return null;
        });
    }

    /** Changes a value of {@code server.properties}, whose fields have no {@code fx:id}. */
    void typeProperty(String key, String text) throws Exception {
        awaitTrue("There is no field for " + key, () -> property(key).findFirst().isPresent());
        onInterface(() -> {
            property(key).findFirst().orElseThrow().setText(text);
            return null;
        });
    }

    void awaitProperty(String key, String expected) throws Exception {
        awaitTrue(key + " is not " + expected,
                () -> property(key).anyMatch(field -> field.getText().equals(expected)));
    }

    /** Reads from the field of a setting, or edits it like a user, which can be undone. */
    <R> R withProperty(String key, Function<TextInputControl, R> action) throws Exception {
        awaitTrue("There is no field for " + key, () -> property(key).findFirst().isPresent());
        return onInterface(() -> action.apply(property(key).findFirst().orElseThrow()));
    }

    /** The filter hides fields without removing them. */
    boolean isPropertyShown(String key) throws Exception {
        return onInterface(() -> property(key).anyMatch(TestWindow::isTreeVisible));
    }

    void selectTab(String id) throws Exception {
        read("tabs", TabPane.class, tabs -> {
            tabs.getSelectionModel().select(tabs.getTabs().stream()
                    .filter(tab -> id.equals(tab.getId()))
                    .findFirst()
                    .orElseThrow());
            return null;
        });
    }

    /** Presses a key together with Ctrl, as a user does while the window has the focus. */
    void pressShortcut(KeyCode key) throws Exception {
        onInterface(() -> {
            Event.fireEvent(stage.getScene(),
                    new KeyEvent(KeyEvent.KEY_PRESSED, "", key.getName(), key, false, true, false, false));
            return null;
        });
    }

    /** Presses a key in a control. */
    void press(String id, KeyCode key, boolean shift) throws Exception {
        read(id, Node.class, node -> {
            Event.fireEvent(node, new KeyEvent(KeyEvent.KEY_PRESSED, "", key.getName(), key, shift, false, false, false));
            return null;
        });
    }

    /** For actions that begin with a dialog of the operating system, which tests cannot use. */
    ConsoleController console() throws Exception {
        return onInterface(() -> {
            Field main = SpawnkeeperApplication.class.getDeclaredField("controller");
            main.setAccessible(true);
            Field console = MainController.class.getDeclaredField("consoleController");
            console.setAccessible(true);
            return (ConsoleController) console.get(main.get(application));
        });
    }

    void selectServer(String name) throws Exception {
        read("serverList", ListView.class, list -> {
            for (Object item : list.getItems()) {
                if (((Server) item).profile().name().equals(name)) {
                    list.getSelectionModel().select(list.getItems().indexOf(item));
                    return null;
                }
            }
            return fail("There is no server " + name);
        });
    }

    MenuItem menuItem(Predicate<MenuItem> condition) throws Exception {
        return read("appMenu", MenuButton.class,
                menu -> flatten(menu.getItems()).filter(condition).findFirst().orElseThrow());
    }

    boolean isMenuItemDisabled(String id) throws Exception {
        MenuItem item = menuItem(candidate -> id.equals(candidate.getId()));
        return onInterface(item::isDisable);
    }

    /** Does not wait for the action, because one that opens a dialog only returns when the dialog is closed. */
    void fireMenuItem(String id) throws Exception {
        MenuItem item = menuItem(candidate -> id.equals(candidate.getId()));
        awaitTrue(id + " is still disabled", () -> !item.isDisable());
        Platform.runLater(item::fire);
    }

    /** Right-clicks a server in the list. */
    void rightClickServer(String name) throws Exception {
        awaitTrue("There is no cell for " + name, () -> cell(name).findFirst().isPresent());
        onInterface(() -> {
            // The name in the cell, because users rarely hit the cell itself.
            rightClick(cell(name).findFirst().orElseThrow().lookup(".section"));
            return null;
        });
    }

    /** Right-clicks the list below its last server. */
    void rightClickEmptyPart() throws Exception {
        read("serverList", ListView.class, list -> {
            rightClick((Node) list.lookupAll(".list-cell").stream()
                    .filter(node -> node instanceof ServerCell cell && cell.isEmpty())
                    .findFirst()
                    .orElse(list));
            rightClick(list);
            return null;
        });
    }

    private static void rightClick(Node node) {
        Bounds bounds = node.localToScreen(node.getBoundsInLocal());
        double x = bounds.getCenterX();
        double y = bounds.getCenterY();
        Event.fireEvent(node, new MouseEvent(MouseEvent.MOUSE_PRESSED, 0, 0, x, y, MouseButton.SECONDARY, 1, false,
                false, false, false, false, false, true, false, true, true, null));
        Event.fireEvent(node, new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 0, 0, x, y, false, null));
    }

    /** Presses a key in the list of servers. */
    void pressInServerList(KeyCode key, boolean shift) throws Exception {
        read("serverList", ListView.class, list -> {
            Event.fireEvent(list, new KeyEvent(KeyEvent.KEY_PRESSED, "", key.getName(), key, shift, false, false, false));
            return null;
        });
    }

    /** The open menu of a server in the list. */
    static Optional<ContextMenu> serverMenu() throws Exception {
        return onInterface(() -> List.copyOf(Window.getWindows()).stream()
                .filter(ContextMenu.class::isInstance)
                .map(ContextMenu.class::cast)
                .filter(menu -> menu.getItems().stream().anyMatch(item -> "deleteServer".equals(item.getId())))
                .findFirst());
    }

    static MenuItem serverMenuItem(String id) throws Exception {
        ContextMenu menu = serverMenu().orElseThrow(() -> new AssertionError("The menu of the server is not open"));
        return onInterface(() -> flatten(menu.getItems())
                .filter(item -> id.equals(item.getId()))
                .findFirst()
                .orElseThrow());
    }

    static boolean isServerMenuItemDisabled(String id) throws Exception {
        MenuItem item = serverMenuItem(id);
        return onInterface(item::isDisable);
    }

    /** Does not wait for the action, like {@link #fireMenuItem}. */
    static void fireServerMenuItem(String id) throws Exception {
        MenuItem item = serverMenuItem(id);
        awaitTrue(id + " is still disabled", () -> !item.isDisable());
        Platform.runLater(item::fire);
    }

    /** The servers whose cell shows that their menu is open. */
    List<String> markedServers() throws Exception {
        return onInterface(() -> shown("serverList", ListView.class)
                .flatMap(list -> ((ListView<?>) list).lookupAll(".list-cell:menu-open").stream())
                .map(node -> ((ServerCell) node).getItem().profile().name())
                .toList());
    }

    private Stream<ServerCell> cell(String name) {
        return shown("serverList", ListView.class)
                .flatMap(list -> ((ListView<?>) list).lookupAll(".list-cell").stream())
                .filter(ServerCell.class::isInstance)
                .map(ServerCell.class::cast)
                .filter(cell -> !cell.isEmpty() && cell.getItem().profile().name().equals(name));
    }

    /** Waits until a dialog with this title and button is open. */
    static void awaitDialog(String title, String button) throws Exception {
        awaitTrue("There is no dialog \"" + title + "\" with the button \"" + button + "\"",
                () -> dialogButton(title, button).findFirst().isPresent());
    }

    /** Waits for a dialog and presses one of its buttons. */
    static void answer(String title, String button) throws Exception {
        awaitDialog(title, button);
        onInterface(() -> {
            dialogButton(title, button).findFirst().orElseThrow().fire();
            return null;
        });
    }

    static void awaitNoDialog(String title) throws Exception {
        awaitTrue("The dialog \"" + title + "\" is still open", () -> List.copyOf(Window.getWindows()).stream()
                .noneMatch(window -> window instanceof Stage dialog && title.equals(dialog.getTitle())));
    }

    /** The main window has the same title as most questions. */
    static void awaitNoDialogs() throws Exception {
        awaitTrue("A dialog is still open", () -> List.copyOf(Window.getWindows()).stream()
                .noneMatch(window -> window.getScene().getRoot() instanceof DialogPane));
    }

    private static Stream<Button> dialogButton(String title, String text) {
        return List.copyOf(Window.getWindows()).stream()
                .filter(window -> window instanceof Stage dialog && title.equals(dialog.getTitle()))
                .map(window -> window.getScene().getRoot())
                .filter(DialogPane.class::isInstance)
                .map(DialogPane.class::cast)
                .flatMap(pane -> pane.getButtonTypes().stream().map(pane::lookupButton))
                .filter(Button.class::isInstance)
                .map(Button.class::cast)
                .filter(button -> text.equals(button.getText()));
    }

    private static Stream<MenuItem> flatten(List<MenuItem> items) {
        return items.stream().flatMap(item -> item instanceof Menu menu
                ? Stream.concat(Stream.of(item), flatten(menu.getItems())) : Stream.of(item));
    }

    private Stream<TextInputControl> property(String key) {
        return shown("rows", Node.class)
                .flatMap(rows -> rows.lookupAll("*").stream())
                .filter(node -> key.equals(node.getAccessibleText()))
                .filter(TextInputControl.class::isInstance)
                .map(TextInputControl.class::cast);
    }

    /** Several tabs use the same names, but only one tab is shown at a time. */
    private <T extends Node> Stream<T> shown(String id, Class<T> type) {
        return stage.getScene().getRoot().lookupAll("#" + id).stream()
                .filter(type::isInstance)
                .map(type::cast)
                .filter(TestWindow::isTreeVisible);
    }

    private static boolean isTreeVisible(Node node) {
        for (Node current = node; current != null; current = current.getParent()) {
            if (!current.isVisible()) {
                return false;
            }
        }
        return node.getScene() != null;
    }

    static void awaitTrue(String message, Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        while (!onInterface(condition)) {
            failOnUncaught();
            if (System.nanoTime() > deadline) {
                fail(message + openDialogs());
            }
            Thread.sleep(20);
        }
    }

    /** Runs work on the JavaFX thread and waits for its result. */
    static <T> T onInterface(Callable<T> work) throws Exception {
        if (Platform.isFxApplicationThread()) {
            return work.call();
        }
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                result.complete(work.call());
            } catch (Throwable e) {
                result.completeExceptionally(e);
            }
        });
        try {
            return result.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            // An action that opens a dialog only returns when the dialog is closed.
            throw new AssertionError("The interface did not finish the action" + openDialogs(), e);
        }
    }

    /** Dialogs explain most failures, for example with an error message. */
    private static String openDialogs() {
        CompletableFuture<List<String>> texts = new CompletableFuture<>();
        Platform.runLater(() -> texts.complete(Window.getWindows().stream()
                .map(window -> window.getScene() == null ? null : window.getScene().getRoot())
                .filter(DialogPane.class::isInstance)
                .map(root -> Objects.toString(((DialogPane) root).getContentText(), ""))
                .toList()));
        return ". Open dialogs: " + texts.completeOnTimeout(List.of("unknown"), 5, TimeUnit.SECONDS).join();
    }

    @Override
    public void close() throws Exception {
        servers.forEach(server -> server.process().kill());
        onInterface(() -> {
            application.stop();
            List.copyOf(Window.getWindows()).forEach(Window::hide);
            return null;
        });
        awaitTrue("A server is still running",
                () -> servers.stream().noneMatch(server -> server.process().state().isActive()));
        failOnUncaught();
    }

    private static void failOnUncaught() {
        List<Throwable> errors = JavaFxExtension.takeUncaught();
        if (!errors.isEmpty()) {
            AssertionError failure = new AssertionError("The interface threw exceptions: " + errors);
            errors.forEach(failure::addSuppressed);
            throw failure;
        }
    }

}
