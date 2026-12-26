package io.github.justedlev.spawnkeeper.ui;

import io.github.justedlev.spawnkeeper.server.Server;
import javafx.event.EventTarget;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The menu of a server in the list. It repeats items of the application menu, which act on the shown server, for the
 * server that was clicked.
 *
 * <p>It remembers the server and not its cell, because the list uses a cell for another server at any time.
 */
final class ServerContextMenu {

    private final ListView<Server> list;
    private final BiPredicate<MenuItem, Server> available;
    private final Predicate<Server> show;
    private final ContextMenu menu = new ContextMenu();
    /** The items of the Server menu by their copies in this menu. */
    private final Map<MenuItem, MenuItem> actions = new LinkedHashMap<>();
    private Server server;

    /**
     * @param available whether an item of the Server menu is possible for a server now
     * @param show      shows a server, and returns false if the user wants to stay on the current one
     */
    ServerContextMenu(ListView<Server> list, BiPredicate<MenuItem, Server> available, Predicate<Server> show) {
        this.list = list;
        this.available = available;
        this.show = show;
        menu.setOnHidden(event -> setServer(null));
        // Selecting could ask about unsaved changes, and that question would appear together with the menu.
        list.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() == MouseButton.SECONDARY) {
                event.consume();
            }
        });
        list.setOnContextMenuRequested(this::open);
        list.addEventHandler(KeyEvent.KEY_PRESSED, this::open);
    }

    /**
     * Fills the menu.
     *
     * @param serverItems the items of the Server menu
     * @param openText    the name of the submenu with the panes, which comes before the last group
     * @param panes       the items that open the dashboard and the tabs
     */
    void setItems(List<MenuItem> serverItems, String openText, List<MenuItem> panes) {
        List<MenuItem> items = new ArrayList<>();
        for (MenuItem item : serverItems) {
            if (item instanceof SeparatorMenuItem) {
                items.add(new SeparatorMenuItem());
            } else {
                MenuItem copy = copy(item);
                actions.put(copy, item);
                items.add(copy);
            }
        }
        Menu open = new Menu(openText);
        open.getItems().setAll(panes.stream().map(this::copy).toList());
        int lastGroup = IntStream.range(0, items.size())
                .filter(index -> items.get(index) instanceof SeparatorMenuItem)
                .max()
                .orElseThrow();
        items.addAll(lastGroup, List.of(new SeparatorMenuItem(), open));
        menu.getItems().setAll(items);
    }

    /** The server whose menu is open, or null. */
    Server server() {
        return server;
    }

    /** Follows the state of the server while the menu is open. */
    void refresh() {
        if (server == null) {
            return;
        }
        if (list.getItems().contains(server)) {
            actions.forEach((copy, item) -> copy.setDisable(!available.test(item, server)));
        } else {
            menu.hide();
        }
    }

    private MenuItem copy(MenuItem item) {
        MenuItem copy = new MenuItem(item.getText());
        copy.setId(item.getId());
        copy.setOnAction(event -> run(item));
        return copy;
    }

    private void run(MenuItem item) {
        // Hiding the menu forgets the server.
        Server target = server;
        menu.hide();
        // The state can change while the user answers the question about unsaved changes.
        if (target != null && show.test(target) && available.test(item, target)) {
            item.fire();
        }
    }

    private void open(ContextMenuEvent event) {
        if (event.isKeyboardTrigger()) {
            openForSelected();
        } else {
            clicked(event.getTarget()).ifPresent(target -> {
                prepare(target);
                menu.show(list, event.getScreenX(), event.getScreenY());
            });
        }
        event.consume();
    }

    /** Not every system reports these keys as a request for a menu. */
    private void open(KeyEvent event) {
        if (event.getCode() == KeyCode.CONTEXT_MENU || event.getCode() == KeyCode.F10 && event.isShiftDown()) {
            openForSelected();
            event.consume();
        }
    }

    private void openForSelected() {
        Server selected = list.getSelectionModel().getSelectedItem();
        // Some systems report both the key and the request.
        if (selected == null || menu.isShowing() && selected == server) {
            return;
        }
        Optional<Node> cell = cell(selected);
        if (cell.isEmpty()) {
            list.scrollTo(selected);
            list.layout();
            cell = cell(selected);
        }
        Node anchor = cell.orElse(list);
        Bounds bounds = anchor.localToScreen(anchor.getLayoutBounds());
        prepare(selected);
        menu.show(list, bounds.getMinX() + bounds.getWidth() / 4, bounds.getMinY() + bounds.getHeight() / 2);
    }

    private void prepare(Server target) {
        menu.hide();
        setServer(target);
        refresh();
    }

    private void setServer(Server target) {
        server = target;
        // The cell of the server is marked while its menu is open.
        list.refresh();
    }

    private Optional<Node> cell(Server target) {
        return list.lookupAll(".list-cell").stream()
                .filter(node -> node instanceof ServerCell cell && cell.isVisible() && cell.getItem() == target)
                .findFirst();
    }

    /** The server at the target of a click, unless it is in the empty part of the list. */
    private static Optional<Server> clicked(EventTarget target) {
        return Stream.iterate(target instanceof Node node ? node : null, node -> node != null, Node::getParent)
                .filter(ServerCell.class::isInstance)
                .map(ServerCell.class::cast)
                .filter(cell -> !cell.isEmpty())
                .map(ServerCell::getItem)
                .findFirst();
    }

}
