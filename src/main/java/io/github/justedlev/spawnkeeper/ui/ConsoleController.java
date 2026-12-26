package io.github.justedlev.spawnkeeper.ui;

import io.github.justedlev.spawnkeeper.files.FolderOpener;
import io.github.justedlev.spawnkeeper.server.ConsoleLog;
import io.github.justedlev.spawnkeeper.server.Server;
import io.github.palexdev.materialfx.controls.MFXButton;
import io.github.palexdev.materialfx.controls.MFXTextField;
import io.github.palexdev.mfxresources.fonts.MFXFontIcon;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.fxml.FXML;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.shape.Path;
import javafx.stage.FileChooser;

import java.io.File;
import java.nio.file.Files;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class ConsoleController {

    private static final Duration LOGS_CHECK = Duration.ofSeconds(1);
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss");

    /** The style classes of the lines. */
    private static final List<String> LOOKS = Stream.of(ConsoleLine.Kind.values())
            .map(kind -> kind.name().toLowerCase(Locale.ROOT)).toList();

    private static final Set<ConsoleLine.Kind> LEVELS = Collections.unmodifiableSet(
            EnumSet.complementOf(EnumSet.of(ConsoleLine.Kind.COMMAND)));
    private static final Set<ConsoleLine.Kind> PROBLEMS = Set.of(ConsoleLine.Kind.ERROR, ConsoleLine.Kind.WARNING);

    private final UiContext context;
    private final Texts texts;
    private final List<String> history = new ArrayList<>();
    private int historyIndex;
    private Server server;
    private long position;
    private ConsoleScroll scroll;
    /** All lines, also those that the filter hides. */
    private final List<ConsoleLine> all = new ArrayList<>();
    /** The levels that the filter shows. */
    private final ObjectProperty<Set<ConsoleLine.Kind>> shownLevels = new SimpleObjectProperty<>(LEVELS);
    private final BooleanProperty empty = new SimpleBooleanProperty(true);
    private final ConsoleSearch search = new ConsoleSearch();
    /** The found line whose text must still be scrolled into view, or null. */
    private ConsoleLine unseen;
    private final LatestValue<Boolean> logsExist;
    private final BooleanProperty noLogs = new SimpleBooleanProperty(true);

    @FXML private Label javaHint;
    @FXML private MFXButton clearButton;
    @FXML private ToggleButton wrapButton;
    @FXML private ToggleButton filterButton;
    @FXML private MFXButton levelsButton;
    @FXML private MFXButton copyAllButton;
    @FXML private MFXButton saveButton;
    @FXML private MFXButton logsButton;
    @FXML private MFXButton endButton;
    @FXML private HBox findBar;
    @FXML private TextField findField;
    @FXML private Label findCount;
    @FXML private MFXButton previousButton;
    @FXML private MFXButton nextButton;
    @FXML private ListView<ConsoleLine> lines;
    @FXML private Label playersTitle;
    @FXML private ListView<String> players;
    @FXML private MFXTextField command;
    @FXML private MFXButton sendButton;

    public ConsoleController(UiContext context) {
        this.context = context;
        this.texts = context.texts();
        logsExist = new LatestValue<>(context.background(), LOGS_CHECK, shown -> logs(shown).isDirectory());
    }

    @FXML
    void initialize() {
        javaHint.managedProperty().bind(javaHint.visibleProperty());
        wrapButton.setSelected(context.wrapLines());
        lines.setCellFactory(list -> new LineCell());
        scroll = new ConsoleScroll(lines);
        lines.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        lines.setContextMenu(createMenu());
        for (Node button : List.of(clearButton, copyAllButton, saveButton)) {
            button.disableProperty().bind(empty);
        }
        logsButton.disableProperty().bind(noLogs);
        endButton.visibleProperty().bind(scroll.awayProperty());
        shownLevels.addListener(observable -> filter());
        ContextMenu levels = new ContextMenu(createLevels());
        // Otherwise, a click on the button would close the menu and open it again.
        levels.setConsumeAutoHidingEvents(true);
        filterButton.setContextMenu(levels);
        levelsButton.setOnAction(event -> levels.show(levelsButton, Side.RIGHT, 0, 0));
        updateFilterButton();
        findBar.managedProperty().bind(findBar.visibleProperty());
        findField.textProperty().addListener(observable -> find());
        findField.addEventFilter(KeyEvent.KEY_PRESSED, this::browseMatches);
        players.setPlaceholder(new Label(texts.get("console.players.none")));
        players.setCellFactory(list -> new PlayerCell());
        command.addEventFilter(KeyEvent.KEY_PRESSED, this::browseHistory);
    }

    private ContextMenu createMenu() {
        MenuItem copy = item("console.copy", this::copySelection);
        copy.disableProperty().bind(lines.getSelectionModel().selectedItemProperty().isNull());
        MenuItem copyAll = item("console.copy-all", this::copyAll);
        copyAll.disableProperty().bind(empty);
        Menu levels = new Menu(texts.get("console.levels"), null, createLevels());
        MenuItem end = item("console.end", this::goToEnd);
        end.disableProperty().bind(scroll.awayProperty().not());
        MenuItem save = item("console.save", this::save);
        save.disableProperty().bind(empty);
        MenuItem logs = item("console.logs", this::openLogs);
        logs.disableProperty().bind(noLogs);
        MenuItem clear = item("console.clear", this::clear);
        clear.disableProperty().bind(empty);
        return new ContextMenu(copy, copyAll, new SeparatorMenuItem(), item("console.find", this::openFind), levels, end,
                new SeparatorMenuItem(), save, logs, new SeparatorMenuItem(), clear);
    }

    /** New items for a menu with the levels, because an item can only be in one menu. */
    private MenuItem[] createLevels() {
        MenuItem problems = item("console.filter", () -> shownLevels.set(PROBLEMS));
        MenuItem all = item("console.levels.all", () -> shownLevels.set(LEVELS));
        all.disableProperty().bind(shownLevels.isEqualTo(LEVELS));
        return Stream.concat(LEVELS.stream().map(this::createLevel),
                Stream.of(new SeparatorMenuItem(), problems, all)).toArray(MenuItem[]::new);
    }

    private MenuItem createLevel(ConsoleLine.Kind level) {
        CheckMenuItem item = new CheckMenuItem(texts.get("console.level." + level));
        item.setSelected(shownLevels.get().contains(level));
        shownLevels.addListener((observable, previous, shown) -> item.setSelected(shown.contains(level)));
        item.setOnAction(event -> shownLevels.set(LEVELS.stream()
                .filter(other -> other == level ? item.isSelected() : shownLevels.get().contains(other))
                .collect(Collectors.toUnmodifiableSet())));
        return item;
    }

    private MenuItem item(String key, Runnable action) {
        MenuItem item = new MenuItem(texts.get(key));
        item.setOnAction(event -> action.run());
        return item;
    }

    void show(Server newServer) {
        server = newServer;
        position = 0;
        removeLines();
        history.clear();
        historyIndex = 0;
        command.clear();
        refresh();
        scroll.toEnd();
    }

    void refresh() {
        ConsoleLog.Chunk chunk = server.process().log().readSince(position);
        if (!chunk.lines().isEmpty()) {
            position = chunk.position();
            append(chunk.lines());
        }
        logsExist.refresh(server, true);
        noLogs.set(!logsExist.get().orElse(false));
        List<String> online = server.process().players();
        if (!online.equals(players.getItems())) {
            players.getItems().setAll(online);
        }
        playersTitle.setText(texts.get("console.players", online.size()));
        javaHint.setVisible(server.process().needsNewerJava());
        boolean active = server.process().state().isActive();
        command.setDisable(!active);
        sendButton.setDisable(!active);
    }

    private void append(List<String> texts) {
        List<ConsoleLine> added = new ArrayList<>();
        ConsoleLine last = all.isEmpty() ? null : all.getLast();
        for (String text : texts) {
            last = ConsoleLine.after(last, text);
            added.add(last);
        }
        all.addAll(added);
        all.subList(0, Math.max(0, all.size() - context.configuration().consoleLines())).clear();
        empty.set(false);
        long oldest = all.getFirst().number();
        List<ConsoleLine> shown = added.stream().filter(this::isShown).toList();
        scroll.beforeChange();
        lines.getItems().addAll(shown);
        int excess = ConsoleLine.indexFrom(lines.getItems(), oldest);
        if (excess > 0) {
            lines.getItems().remove(0, excess);
            scroll.removedOldest(excess);
        }
        search.add(shown);
        search.removeBefore(oldest);
        showCount();
    }

    private void removeLines() {
        all.clear();
        empty.set(true);
        lines.getItems().clear();
        search.clear();
        showCount();
        updatePlaceholder();
    }

    private boolean isShown(ConsoleLine line) {
        // Commands have no level. They show what the user did before an error, and that a command was sent.
        return line.kind() == ConsoleLine.Kind.COMMAND || shownLevels.get().contains(line.look());
    }

    private boolean isFiltered() {
        return !shownLevels.get().equals(LEVELS);
    }

    /** One click shows only the problems, or all lines again if any levels are hidden. */
    @FXML
    void toggleFilter() {
        shownLevels.set(isFiltered() ? LEVELS : PROBLEMS);
    }

    private void updateFilterButton() {
        filterButton.setSelected(isFiltered());
        filterButton.setAccessibleText(texts.get(!isFiltered() || shownLevels.get().equals(PROBLEMS)
                ? "console.filter" : "console.filter.levels"));
        filterButton.getTooltip().setText(texts.get(isFiltered() ? "console.filter.active" : "console.filter.hint"));
    }

    @FXML
    void send() {
        String text = command.getText().trim();
        // Commands typed in the game start with a slash, but console commands do not.
        String line = text.startsWith("/") ? text.substring(1) : text;
        if (!line.isBlank()) {
            server.process().send(line);
            history.add(text);
            historyIndex = history.size();
            command.clear();
            refresh();
            scroll.toEnd();
        }
    }

    @FXML
    void clear() {
        server.process().log().clear();
        removeLines();
        scroll.toEnd();
    }

    private void filter() {
        updateFilterButton();
        List<ConsoleLine> selected = List.copyOf(lines.getSelectionModel().getSelectedItems());
        scroll.replace(all.stream().filter(this::isShown).toList(), lines.getSelectionModel().getSelectedIndex());
        int[] indices = selected.stream().filter(this::isShown)
                .mapToInt(line -> ConsoleLine.indexFrom(lines.getItems(), line.number())).toArray();
        if (indices.length > 0) {
            lines.getSelectionModel().selectIndices(indices[0], indices);
        }
        search.start(query(), lines.getItems());
        showCount();
        updatePlaceholder();
    }

    private void updatePlaceholder() {
        lines.setPlaceholder(isFiltered() ? new Label(texts.get("console.filter.none")) : null);
    }

    @FXML
    void goToEnd() {
        // The button disappears, and the focus would move to another one.
        lines.requestFocus();
        scroll.toEnd();
    }

    @FXML
    void openFind() {
        if (!findBar.isVisible()) {
            findBar.setVisible(true);
            find();
        }
        findField.requestFocus();
        findField.selectAll();
    }

    @FXML
    void closeFind() {
        findBar.setVisible(false);
        search.clear();
        find();
        scroll.release();
        (command.isDisabled() ? lines : command).requestFocus();
    }

    @FXML
    void findNext() {
        if (findBar.isVisible()) {
            search.next(firstShown()).ifPresent(this::goTo);
        } else {
            openFind();
        }
    }

    @FXML
    void findPrevious() {
        if (findBar.isVisible()) {
            search.previous(firstShown()).ifPresent(this::goTo);
        } else {
            openFind();
        }
    }

    private void browseMatches(KeyEvent event) {
        if (event.getCode() == KeyCode.ENTER) {
            if (event.isShiftDown()) {
                findPrevious();
            } else {
                findNext();
            }
            event.consume();
        } else if (event.getCode() == KeyCode.ESCAPE) {
            closeFind();
            event.consume();
        }
    }

    private String query() {
        return findBar.isVisible() ? findField.getText() : "";
    }

    private void find() {
        search.start(query(), lines.getItems());
        search.nearest(firstShown()).ifPresent(this::goTo);
        showCount();
        updateMarks();
    }

    private long firstShown() {
        int index = scroll.firstShown();
        return index < lines.getItems().size() ? lines.getItems().get(index).number() : 0;
    }

    private void goTo(ConsoleLine line) {
        int index = ConsoleLine.indexFrom(lines.getItems(), line.number());
        lines.getSelectionModel().clearAndSelect(index);
        unseen = line;
        scroll.show(index);
        updateMarks();
        showCount();
    }

    private void showCount() {
        int count = search.count();
        findCount.setText(!search.isActive() ? "" : count == 0 ? texts.get("console.find.none")
                : texts.get("console.find.count", search.position(), count));
        previousButton.setDisable(count == 0);
        nextButton.setDisable(count == 0);
    }

    /** The cells mark the found texts when they are laid out. */
    private void updateMarks() {
        lines.lookupAll(".list-cell").stream().map(Parent.class::cast).forEach(Parent::requestLayout);
    }

    /** A long line can contain the text far away from its beginning. */
    private void showMatch(ConsoleLine line, Bounds match) {
        int index = ConsoleLine.indexFrom(lines.getItems(), line.number());
        if (index >= lines.getItems().size() || !lines.getItems().get(index).equals(line)) {
            return;
        }
        scroll.show(index, match.getMinY(), match.getHeight());
        lines.lookupAll(".scroll-bar").stream().map(ScrollBar.class::cast)
                .filter(bar -> bar.getOrientation() == Orientation.HORIZONTAL && bar.isVisible())
                .filter(bar -> match.getMinX() < bar.getValue() || match.getMaxX() > bar.getValue() + bar.getWidth())
                .forEach(bar -> bar.setValue(Math.clamp(match.getMinX() - bar.getWidth() / 3, 0, bar.getMax())));
    }

    @FXML
    void copyAll() {
        copy(all);
    }

    @FXML
    void save() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(texts.get("console.save"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(texts.get("filter.txt"), "*.txt"));
        chooser.setInitialFileName("console-" + LocalDateTime.now().format(FILE_TIME) + ".txt");
        Optional.ofNullable(chooser.showSaveDialog(context.dialogs().owner())).ifPresent(this::saveTo);
    }

    void saveTo(File file) {
        List<String> saved = all.stream().map(ConsoleLine::text).toList();
        context.background().run(() -> Files.write(file.toPath(), saved),
                path -> context.dialogs().info(texts.get("console.save.done", path)), context.dialogs()::error);
    }

    @FXML
    void openLogs() {
        File folder = logs(server);
        context.background().run(() -> {
            FolderOpener.open(folder.toPath(), context.configuration().folderTimeout());
            return null;
        }, done -> { }, context.dialogs()::error);
    }

    /** Minecraft creates it when the server starts for the first time. */
    private static File logs(Server server) {
        return server.profile().directoryPath().resolve("logs").toFile();
    }

    @FXML
    void wrap() {
        // New cells, because the list keeps the old heights and widths of existing ones.
        scroll.beforeChange();
        lines.setCellFactory(list -> new LineCell());
        context.saveWrapLines().accept(wrapButton.isSelected());
    }

    boolean hasSelection() {
        return !lines.getSelectionModel().isEmpty();
    }

    void selectAll() {
        lines.getSelectionModel().selectAll();
    }

    void copySelection() {
        if (hasSelection()) {
            copy(lines.getSelectionModel().getSelectedItems());
        }
    }

    private static void copy(List<ConsoleLine> copied) {
        ClipboardContent content = new ClipboardContent();
        content.putString(copied.stream().map(ConsoleLine::text).collect(Collectors.joining("\n")));
        Clipboard.getSystemClipboard().setContent(content);
    }

    private void browseHistory(KeyEvent event) {
        int step = event.getCode() == KeyCode.UP ? -1 : event.getCode() == KeyCode.DOWN ? 1 : 0;
        if (step != 0) {
            historyIndex = Math.max(0, Math.min(history.size(), historyIndex + step));
            command.setText(historyIndex < history.size() ? history.get(historyIndex) : "");
            command.end();
            event.consume();
        }
    }

    private final class LineCell extends ListCell<ConsoleLine> {

        private final ConsoleText text = new ConsoleText();
        /** The background of the found texts. It is behind the text and does not change the size of the cell. */
        private final Path marks = new Path();

        private LineCell() {
            marks.getStyleClass().add("console-match");
            // Until the styles are applied, a path has a black line.
            marks.setStroke(null);
            marks.setManaged(false);
            marks.setMouseTransparent(true);
            boolean wrap = wrapButton.isSelected();
            setWrapText(wrap);
            // The list is as wide as its widest cell. Without a width of their own, the cells follow its visible part.
            setPrefWidth(wrap ? 0 : Region.USE_COMPUTED_SIZE);
            setSkin(new ConsoleLineSkin(this, text, marks));
        }

        @Override
        protected void updateItem(ConsoleLine line, boolean empty) {
            super.updateItem(line, empty);
            text.show(empty ? null : line);
            // The cell has no text of its own that a screen reader could find.
            setAccessibleText(empty ? null : line.text());
            getStyleClass().removeAll(LOOKS);
            if (!empty) {
                getStyleClass().add(line.look().name().toLowerCase(Locale.ROOT));
            }
        }

        @Override
        protected void layoutChildren() {
            super.layoutChildren();
            marks.getElements().clear();
            if (getItem() == null) {
                return;
            }
            marks.setLayoutX(text.getLayoutX());
            marks.setLayoutY(text.getLayoutY());
            for (MatchResult match : search.in(getItem().text())) {
                marks.getElements().addAll(text.rangeShape(match.start(), match.end()));
                if (getItem().equals(unseen)) {
                    ConsoleLine line = unseen;
                    Bounds bounds = marks.getBoundsInParent();
                    unseen = null;
                    // Scrolling must wait until the layout is finished.
                    Platform.runLater(() -> showMatch(line, bounds));
                }
            }
        }

    }

    private final class PlayerCell extends ListCell<String> {

        private final ContextMenu menu = new ContextMenu(
                item("player.op", "op "), item("player.deop", "deop "), item("player.kick", "kick "), ban());

        private MenuItem item(String key, String prefix) {
            MenuItem item = new MenuItem(texts.get(key));
            item.setOnAction(event -> server.process().send(prefix + getItem()));
            return item;
        }

        private MenuItem ban() {
            MenuItem item = new MenuItem(texts.get("player.ban"));
            item.setOnAction(event -> {
                String player = getItem();
                if (context.dialogs().confirm(texts.get("player.ban.confirm", player), texts.get("player.ban"))) {
                    server.process().send("ban " + player);
                }
            });
            return item;
        }

        @Override
        protected void updateItem(String player, boolean empty) {
            super.updateItem(player, empty);
            setText(empty ? null : player);
            setGraphicTextGap(8);
            setGraphic(empty ? null : new MFXFontIcon("fas-user", 12));
            setContextMenu(empty ? null : menu);
        }

    }

}
