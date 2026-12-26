package io.github.justedlev.spawnkeeper.ui;

import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.Eula;
import io.github.justedlev.spawnkeeper.files.FolderOpener;
import io.github.justedlev.spawnkeeper.model.ServerProfile;
import io.github.justedlev.spawnkeeper.model.Theme;
import io.github.justedlev.spawnkeeper.server.Server;
import io.github.justedlev.spawnkeeper.server.ServerPorts;
import io.github.justedlev.spawnkeeper.server.ServerState;
import io.github.palexdev.materialfx.controls.MFXButton;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioButton;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.Clipboard;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Stream;

public class MainController {

    private static final String PROJECT = "https://github.com/justedlev/spawnkeeper";

    private final UiContext context;
    private final Texts texts;
    // Server threads update their own state; the window reads it at a fixed rate, however much a server logs.
    private final Timeline refresh = new Timeline(new KeyFrame(Duration.millis(200), event -> refresh()));
    private final ExitSteps exit;
    private List<ServerState> shownStates = List.of();
    private List<Boolean> shownBackupProblems = List.of();
    /** The server in the forms. The selection in the list can differ until the user decides about unsaved changes. */
    private Server shown;
    private boolean reloading;
    private UnsavedChanges unsavedChanges;
    private TextEditing editing;
    private Shortcuts shortcuts;
    /** When the items of the Server menu are possible. Items that are not here are always possible. */
    private Map<MenuItem, Predicate<Server>> rules;
    private ServerContextMenu contextMenu;

    @FXML private ListView<Server> serverList;
    @FXML private MenuButton appMenu;
    @FXML private MenuItem saveItem;
    @FXML private Menu editMenu;
    @FXML private MenuItem undoItem;
    @FXML private MenuItem redoItem;
    @FXML private MenuItem cutItem;
    @FXML private MenuItem copyItem;
    @FXML private MenuItem pasteItem;
    @FXML private MenuItem selectAllItem;
    @FXML private MenuItem findItem;
    @FXML private MenuItem findNextItem;
    @FXML private MenuItem findPreviousItem;
    @FXML private Menu viewMenu;
    @FXML private MenuItem dashboardItem;
    @FXML private Menu serverMenu;
    @FXML private MenuItem startItem;
    @FXML private MenuItem stopItem;
    @FXML private MenuItem restartItem;
    @FXML private MenuItem killItem;
    @FXML private MenuItem backupItem;
    @FXML private MenuItem addModsItem;
    @FXML private MenuItem removeItem;
    @FXML private MenuItem deleteItem;
    @FXML private Menu languageMenu;
    @FXML private Menu themeMenu;
    @FXML private CheckMenuItem checkReleasesItem;
    @FXML private Hyperlink newVersionLink;
    @FXML private VBox emptyPane;
    @FXML private VBox serverPane;
    @FXML private Label serverName;
    @FXML private Label stateLabel;
    @FXML private MFXButton startButton;
    @FXML private MFXButton stopButton;
    @FXML private MFXButton restartButton;
    @FXML private MFXButton killButton;
    @FXML private MFXButton deleteServerButton;
    @FXML private RadioButton dashboardButton;
    @FXML private RadioButton manageButton;
    @FXML private Node overview;
    @FXML private TabPane tabs;
    @FXML private Tab consoleTab;
    @FXML private Tab propertiesTab;
    @FXML private Tab settingsTab;
    @FXML private Tab backupsTab;
    @FXML private Tab modsTab;
    @FXML private OverviewController overviewController;
    @FXML private ConsoleController consoleController;
    @FXML private PropertiesController propertiesController;
    @FXML private SettingsController settingsController;
    @FXML private BackupsController backupsController;
    @FXML private ModsController modsController;

    public MainController(UiContext context) {
        this.context = context;
        this.texts = context.texts();
        this.exit = new ExitSteps(context.manager(), context.dialogs(), texts, Platform::exit);
    }

    @FXML
    void initialize() {
        editing = new TextEditing(appMenu);
        appMenu.setOnShowing(event -> updateEditMenu());
        // A disabled item also ignores its shortcut, and the state is only known while the menu is open.
        appMenu.setOnHidden(event -> editMenu.getItems().forEach(item -> item.setDisable(false)));
        for (int i = 0; i < tabs.getTabs().size(); i++) {
            Tab tab = tabs.getTabs().get(i);
            MenuItem item = new MenuItem(tab.getText());
            item.setId(tab.getId());
            item.setAccelerator(KeyCombination.valueOf("Shortcut+" + (i + 1)));
            item.setOnAction(event -> openTab(tab));
            item.disableProperty().bind(serverPane.visibleProperty().not());
            // After the dashboard.
            viewMenu.getItems().add(i + 1, item);
        }
        dashboardItem.disableProperty().bind(serverPane.visibleProperty().not());
        serverMenu.disableProperty().bind(serverPane.visibleProperty().not());
        ToggleGroup languages = new ToggleGroup();
        Texts.languages().forEach((code, name) -> addLanguage(code, name, languages));
        ToggleGroup themes = new ToggleGroup();
        Stream.of(Theme.values()).forEach(theme -> addTheme(theme, themes));
        shortcuts = new Shortcuts(appMenu.getItems(), context.shortcuts());
        rules = Map.of(
                startItem, server -> isIdle(server) && !exit.isAccepted(),
                stopItem, MainController::canStop,
                restartItem, MainController::canStop,
                killItem, server -> server.process().state() == ServerState.STOPPING,
                backupItem, server -> !server.isBusy(),
                addModsItem, MainController::isIdle,
                removeItem, MainController::isIdle,
                deleteItem, MainController::isIdle);
        contextMenu = new ServerContextMenu(serverList, this::isPossible, this::leaveFor);
        contextMenu.setItems(serverMenu.getItems(), texts.get("menu.open"),
                viewMenu.getItems().subList(0, tabs.getTabs().size() + 1));

        showNewVersion();
        serverList.setCellFactory(list -> new ServerCell(texts, contextMenu::server));
        serverList.getSelectionModel().selectedItemProperty().addListener((property, old, server) -> select(server));
        overview.visibleProperty().bind(dashboardButton.selectedProperty());
        tabs.visibleProperty().bind(manageButton.selectedProperty());
        tabs.getSelectionModel().selectedItemProperty().addListener((property, old, tab) -> refreshOpenTab());
        tabs.visibleProperty().addListener((property, old, visible) -> refreshOpenTab());
        unsavedChanges = new UnsavedChanges(names -> context.dialogs().askToSave(
                texts.get("unsaved.confirm", shown.profile().name(), String.join(", ", names))),
                form(propertiesTab, propertiesController::canSave, propertiesController::save),
                form(settingsTab, settingsController::canSave, settingsController::save));
        settingsController.onSaved(this::refreshProfile);
        propertiesController.onLoaded(overviewController::showProperties);
        settingsController.setUnsavedChanges(unsavedChanges);
        settingsController.onRemoved(() -> reloadServers(null));
        emptyPane.managedProperty().bind(emptyPane.visibleProperty());
        reloadServers(null);
        // Otherwise the menu button, as the first control, would be highlighted when the window opens.
        Platform.runLater(serverList::requestFocus);
        refresh.setCycleCount(Timeline.INDEFINITE);
        refresh.play();
    }

    /** Reads again what can have changed while another tab or the dashboard was shown. */
    private void refreshOpenTab() {
        if (isOpen(propertiesTab)) {
            propertiesController.refresh();
        } else if (isOpen(backupsTab)) {
            backupsController.refresh();
        } else if (isOpen(modsTab)) {
            modsController.open();
        }
    }

    /** Also leaves the dashboard, which hides the tabs. */
    private void openTab(Tab tab) {
        tabs.getSelectionModel().select(tab);
        manageButton.setSelected(true);
    }

    /**
     * A tab stays selected while the dashboard hides it. {@link Tab#isSelected} is still false when the selection model
     * reports a new tab, so it cannot be used here.
     */
    private boolean isOpen(Tab tab) {
        return tabs.isVisible() && tabs.getSelectionModel().getSelectedItem() == tab;
    }

    private void showNewVersion() {
        ReadOnlyStringProperty version = context.releaseNotice().newVersion();
        newVersionLink.textProperty().bind(Bindings.createStringBinding(
                () -> version.get() == null ? "" : texts.get("sidebar.new-version", version.get()), version));
        newVersionLink.visibleProperty().bind(version.isNotNull());
        newVersionLink.managedProperty().bind(newVersionLink.visibleProperty());
        checkReleasesItem.setSelected(context.releaseNotice().isEnabled());
        context.releaseNotice().start();
    }

    private void addLanguage(String code, String name, ToggleGroup group) {
        RadioMenuItem item = new RadioMenuItem(name);
        item.setToggleGroup(group);
        item.setUserData(code);
        item.setSelected(code.equals(texts.language()));
        item.setOnAction(event -> {
            if (!code.equals(texts.language())) {
                // The menu is still handling the click, so replace the window afterwards.
                Platform.runLater(() -> changeLanguage(code, group));
            }
        });
        languageMenu.getItems().add(item);
    }

    private void changeLanguage(String code, ToggleGroup group) {
        if (unsavedChanges.canLeave()) {
            context.changeLanguage().accept(code);
        } else {
            group.getToggles().stream()
                    .filter(item -> texts.language().equals(item.getUserData()))
                    .forEach(group::selectToggle);
        }
    }

    private void addTheme(Theme theme, ToggleGroup group) {
        RadioMenuItem item = new RadioMenuItem(texts.get("theme." + theme));
        item.setToggleGroup(group);
        item.setUserData(theme);
        item.setSelected(theme == context.themes().theme());
        item.setOnAction(event -> context.themes().choose(theme));
        themeMenu.getItems().add(item);
    }

    /** Stops updating this window. Called before it is replaced by one in another language. */
    public void dispose() {
        refresh.stop();
    }

    @FXML
    void createServer() {
        // Asked first, because staying after the download would leave a new server that is not in the list.
        if (unsavedChanges.canLeave()) {
            new NewServerDialog(context).showAndWait().ifPresent(this::add);
        }
    }

    @FXML
    void importServer() {
        if (!unsavedChanges.canLeave()) {
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle(texts.get("import.title"));
        ServerFileChooser.choose(context, chooser).ifPresent(file -> {
            Path jar = file.toPath().toAbsolutePath();
            Path folder = jar.getParent().getFileName();
            add(ServerProfile.create(folder == null ? "Minecraft" : folder.toString(), jar), false);
        });
    }

    @FXML
    void start() {
        Server server = selected();
        if (!confirmPort(server, "port.start")) {
            return;
        }
        Path directory = server.profile().directoryPath();
        try {
            if (!Eula.isAccepted(directory)) {
                if (!context.dialogs().acceptEula(() -> context.openDocument().accept(Eula.URL))) {
                    return;
                }
                Eula.setAccepted(directory, true);
            }
            server.start();
            openTab(consoleTab);
            refresh();
        } catch (UserException | IOException e) {
            context.dialogs().error(e);
        }
    }

    @FXML
    void stop() {
        selected().process().stop();
        refresh();
    }

    @FXML
    void restart() {
        Server server = selected();
        // Asked before stopping, so the server keeps running if the user cancels.
        if (confirmPort(server, "port.restart")) {
            server.restart();
            refresh();
        }
    }

    @FXML
    void kill() {
        Server server = selected();
        if (context.dialogs().confirm(texts.get("kill.confirm", server.profile().name()), texts.get("action.kill"))) {
            server.process().kill();
            refresh();
        }
    }

    @FXML
    void openFolder() {
        Path folder = selected().profile().directoryPath();
        context.background().run(() -> {
            FolderOpener.open(folder, context.configuration().folderTimeout());
            return null;
        }, done -> { }, context.dialogs()::error);
    }

    @FXML
    void save() {
        if (isOpen(propertiesTab) && propertiesController.canSave()) {
            propertiesController.save();
        } else if (isOpen(settingsTab) && settingsController.canSave()) {
            settingsController.save();
        }
    }

    @FXML
    void undo() {
        editing.edit(TextInputControl::undo);
    }

    @FXML
    void redo() {
        editing.edit(TextInputControl::redo);
    }

    @FXML
    void cut() {
        editing.edit(TextInputControl::cut);
    }

    @FXML
    void copy() {
        if (editing.hasSelection()) {
            editing.edit(TextInputControl::copy);
        } else if (isOpen(consoleTab)) {
            consoleController.copySelection();
        }
    }

    @FXML
    void paste() {
        editing.edit(TextInputControl::paste);
    }

    @FXML
    void selectAll() {
        if (editing.field().isPresent()) {
            editing.edit(TextInputControl::selectAll);
        } else if (isOpen(consoleTab)) {
            consoleController.selectAll();
        }
    }

    @FXML
    void find() {
        if (isOpen(consoleTab)) {
            consoleController.openFind();
        }
    }

    @FXML
    void findNext() {
        if (isOpen(consoleTab)) {
            consoleController.findNext();
        }
    }

    @FXML
    void findPrevious() {
        if (isOpen(consoleTab)) {
            consoleController.findPrevious();
        }
    }

    @FXML
    void showDashboard() {
        dashboardButton.setSelected(true);
    }

    @FXML
    void backUp() {
        openTab(backupsTab);
        backupsController.create();
    }

    @FXML
    void addMods() {
        new ClientModsDialog(context, selected()).showAndWait();
        modsController.refresh(isOpen(modsTab));
    }

    @FXML
    void createScript() {
        openTab(settingsTab);
        settingsController.createScript();
    }

    @FXML
    void removeServer() {
        settingsController.remove();
    }

    @FXML
    void deleteServer() {
        openTab(settingsTab);
        settingsController.delete();
    }

    @FXML
    void minimize() {
        stage().setIconified(true);
    }

    @FXML
    void maximize() {
        stage().setMaximized(!stage().isMaximized());
    }

    @FXML
    void toggleFullScreen() {
        stage().setFullScreenExitHint(texts.get("window.full-screen.hint"));
        stage().setFullScreen(!stage().isFullScreen());
    }

    @FXML
    void openGuide() {
        context.openDocument().accept(PROJECT + "/blob/main/docs/user-guide.md");
    }

    @FXML
    void openReleases() {
        context.openDocument().accept(PROJECT + "/releases");
    }

    @FXML
    void openNewVersion() {
        context.openDocument().accept(PROJECT + "/releases/tag/v" + context.releaseNotice().newVersion().get());
    }

    @FXML
    void changeReleaseCheck() {
        context.releaseNotice().setEnabled(checkReleasesItem.isSelected());
    }

    @FXML
    void reportProblem() {
        context.openDocument().accept(PROJECT + "/issues/new/choose");
    }

    @FXML
    void showShortcuts() {
        context.dialogs().show(texts.get("help.shortcuts"), new ShortcutsPane(context, appMenu.getItems(), shortcuts));
    }

    @FXML
    void showThirdParty() {
        context.dialogs().show(texts.get("help.third-party"), InfoPanes.thirdParty(context));
    }

    @FXML
    void about() {
        context.dialogs().show(texts.get("help.about"), InfoPanes.about(context, PROJECT, this::showThirdParty));
    }

    /** Exits, after finishing backup work and stopping the running servers if the user agrees. */
    public void exit() {
        if ((exit.isAccepted() || unsavedChanges.canLeave()) && exit.request()) {
            // The regular refresh stops the servers and exits when everything has finished.
            closeForms();
            refresh();
        }
    }

    /** Asks before a start that is likely to fail. It may still work: some programs do not use server.properties. */
    private boolean confirmPort(Server server, String action) {
        return ServerPorts.findConflict(server, context.manager().servers())
                .map(conflict -> context.dialogs().confirm(texts.get("port.confirm", conflict.server().profile().name(),
                        conflict.port(), server.profile().name()), texts.get(action)))
                .orElse(true);
    }

    /** Adds a server that was just created, and gives it a port of its own. */
    private void add(ServerProfile profile) {
        add(profile, true);
    }

    private void add(ServerProfile profile, boolean created) {
        try {
            Server server = context.manager().add(profile);
            try {
                if (created) {
                    ServerPorts.assignFree(server, context.manager().servers());
                }
            } finally {
                reloadServers(server);
            }
        } catch (UserException | IOException e) {
            context.dialogs().error(e);
        }
    }

    private Stage stage() {
        return (Stage) context.dialogs().owner();
    }

    private void updateEditMenu() {
        Optional<TextInputControl> field = editing.field();
        Optional<TextInputControl> editable = field.filter(TextInputControl::isEditable);
        boolean console = serverPane.isVisible() && isOpen(consoleTab);
        undoItem.setDisable(editable.filter(TextInputControl::isUndoable).isEmpty());
        redoItem.setDisable(editable.filter(TextInputControl::isRedoable).isEmpty());
        cutItem.setDisable(editable.isEmpty() || !editing.hasSelection());
        copyItem.setDisable(!editing.hasSelection() && !(console && consoleController.hasSelection()));
        pasteItem.setDisable(editable.isEmpty() || !Clipboard.getSystemClipboard().hasString());
        selectAllItem.setDisable(field.isEmpty() && !console);
        List.of(findItem, findNextItem, findPreviousItem).forEach(item -> item.setDisable(!console));
    }

    private void updateMenu(Server server) {
        saveItem.setDisable(server == null || !(isOpen(propertiesTab) && propertiesController.canSave()
                || isOpen(settingsTab) && settingsController.canSave()));
        rules.keySet().forEach(item -> item.setDisable(server == null || !isPossible(item, server)));
        deleteServerButton.setDisable(deleteItem.isDisable());
    }

    private boolean isPossible(MenuItem item, Server server) {
        return rules.getOrDefault(item, any -> true).test(server);
    }

    private static boolean canStop(Server server) {
        ServerState state = server.process().state();
        return state == ServerState.STARTING || state == ServerState.RUNNING;
    }

    private static boolean isIdle(Server server) {
        return !server.process().state().isActive() && !server.isBusy();
    }

    private Server selected() {
        return shown;
    }

    private void select(Server server) {
        if (reloading || server == shown) {
            return;
        }
        if (propertiesController.canSave() || settingsController.canSave()) {
            // The list is still handling the click, so ask and change the selection back afterwards.
            Platform.runLater(this::leaveForSelection);
        } else {
            show(server);
        }
    }

    private void leaveForSelection() {
        Server target = serverList.getSelectionModel().getSelectedItem();
        if (target == shown) {
            return;
        }
        selectInList(shown);
        leaveFor(target);
    }

    /** Shows another server, unless the user wants to keep editing this one. Returns whether it is shown. */
    private boolean leaveFor(Server target) {
        if (target == shown) {
            return true;
        }
        // The target can leave the list while the question is open.
        if (!unsavedChanges.canLeave() || target != null && !serverList.getItems().contains(target)) {
            return false;
        }
        show(target);
        selectInList(target);
        return true;
    }

    private void selectInList(Server server) {
        if (server == null) {
            serverList.getSelectionModel().clearSelection();
        } else {
            serverList.getSelectionModel().select(server);
        }
    }

    private UnsavedChanges.Form form(Tab tab, BooleanSupplier canSave, Runnable save) {
        // Without a server, the forms are hidden and can still have the discarded changes of a removed one.
        BooleanSupplier changed = () -> shown != null && canSave.getAsBoolean();
        return new UnsavedChanges.Form(tab.getText(), changed, () -> {
            // A form can only point to a wrong value while it is visible.
            Tab previous = tabs.getSelectionModel().getSelectedItem();
            boolean dashboard = dashboardButton.isSelected();
            openTab(tab);
            save.run();
            if (!changed.getAsBoolean()) {
                dashboardButton.setSelected(dashboard);
                tabs.getSelectionModel().select(previous);
            }
        });
    }

    /** Discards changes and prevents new ones, which would be lost when the application exits by itself. */
    private void closeForms() {
        if (shown != null) {
            propertiesController.show(shown, isOpen(propertiesTab));
            settingsController.show(shown);
        }
        propertiesTab.getContent().setDisable(true);
        settingsTab.getContent().setDisable(true);
    }

    private void reloadServers(Server selection) {
        reloading = true;
        serverList.getItems().setAll(context.manager().servers());
        if (selection != null) {
            serverList.getSelectionModel().select(selection);
        } else {
            serverList.getSelectionModel().selectFirst();
        }
        reloading = false;
        show(serverList.getSelectionModel().getSelectedItem());
    }

    /** A deletion ends in the background, possibly after this window has replaced the one where it began. */
    private void dropDeletedServers() {
        List<Server> servers = context.manager().servers();
        if (servers.containsAll(serverList.getItems())) {
            return;
        }
        if (servers.contains(selected())) {
            serverList.getItems().retainAll(servers);
        } else {
            reloadServers(null);
        }
    }

    private void refreshProfile() {
        ServerProfile profile = selected().profile();
        serverName.setText(profile.name());
        serverList.refresh();
    }

    private void show(Server server) {
        shown = server;
        emptyPane.setVisible(server == null);
        serverPane.setVisible(server != null);
        if (server != null) {
            refreshProfile();
            consoleController.show(server);
            propertiesController.show(server, isOpen(propertiesTab));
            settingsController.show(server);
            backupsController.show(server);
            modsController.show(server, isOpen(modsTab));
            refresh();
        }
    }

    private void refresh() {
        if (exit.isAccepted() && exit.proceed()) {
            return;
        }
        dropDeletedServers();
        List<ServerState> states = serverList.getItems().stream().map(item -> item.process().state()).toList();
        if (!states.equals(shownStates)) {
            shownStates = states;
            serverList.refresh();
        }
        List<Boolean> backupProblems = serverList.getItems().stream()
                .map(item -> item.automaticBackups().hasProblem())
                .toList();
        if (!backupProblems.equals(shownBackupProblems)) {
            shownBackupProblems = backupProblems;
            serverList.refresh();
        }
        Server server = selected();
        updateMenu(server);
        contextMenu.refresh();
        overviewController.refresh(server, overview.isVisible());
        if (server == null) {
            return;
        }
        ServerState state = server.process().state();
        stateLabel.setText(texts.get("state." + state));
        stateLabel.getStyleClass().setAll("label", "pill", ServerCell.styleClass(state));
        boolean canStop = canStop(server);
        setShown(startButton, !state.isActive());
        setShown(stopButton, canStop);
        setShown(restartButton, canStop);
        setShown(killButton, state == ServerState.STOPPING);
        startButton.setDisable(exit.isAccepted() || server.isBusy());
        consoleController.refresh();
        settingsController.refresh();
        backupsController.refreshState();
        modsController.refreshState();
    }

    private static void setShown(MFXButton button, boolean shown) {
        button.setVisible(shown);
        button.setManaged(shown);
    }

}
