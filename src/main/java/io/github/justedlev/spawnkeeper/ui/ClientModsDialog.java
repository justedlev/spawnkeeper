package io.github.justedlev.spawnkeeper.ui;

import io.github.justedlev.spawnkeeper.mods.local.ClientFolder;
import io.github.justedlev.spawnkeeper.mods.local.ClientScan;
import io.github.justedlev.spawnkeeper.mods.local.CopyPlan;
import io.github.justedlev.spawnkeeper.mods.local.ModCopy;
import io.github.justedlev.spawnkeeper.mods.local.ModFile;
import io.github.justedlev.spawnkeeper.mods.local.Side;
import io.github.justedlev.spawnkeeper.server.Server;
import io.github.palexdev.materialfx.controls.MFXButton;
import io.github.palexdev.materialfx.controls.MFXProgressBar;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBoxTreeItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.control.cell.CheckBoxTreeCell;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

/** Copies mods from a Minecraft client on this computer to a server. */
final class ClientModsDialog extends Dialog<Void> {

    private static final int WIDTH = 660;
    private static final int HEIGHT = 660;
    /** More names than this would push the buttons out of the window. */
    private static final int MAX_NAMES = 5;

    private final UiContext context;
    private final Texts texts;
    private final Server server;
    private final ComboBox<Path> folder = new ComboBox<>();
    private final MFXButton browse = new MFXButton();
    private final Label warnings = new Label();
    private final TreeView<String> tree = new TreeView<>();
    private final MFXProgressBar progress = new MFXProgressBar();
    private final Label status = new Label();
    private final Node copyButton;
    private final Map<CheckBoxTreeItem<String>, ModFile> items = new LinkedHashMap<>();
    private ClientScan scan;
    private CopyPlan plan;
    private Future<?> scanning;

    ClientModsDialog(UiContext context, Server server) {
        this.context = context;
        this.texts = context.texts();
        this.server = server;
        ButtonType copyType = new ButtonType(texts.get("mods.copy"), ButtonBar.ButtonData.OK_DONE);
        setTitle(texts.get("mods.title", server.profile().name()));
        setHeaderText(null);
        setResizable(true);
        getDialogPane().setContent(content());
        getDialogPane().getButtonTypes().setAll(copyType,
                new ButtonType(texts.get("action.close"), ButtonBar.ButtonData.CANCEL_CLOSE));
        context.dialogs().style(this);
        // The texts change while the dialog is open, and the list gives them the space they need.
        getDialogPane().setPrefHeight(HEIGHT);
        copyButton = getDialogPane().lookupButton(copyType);
        copyButton.getStyleClass().add("primary");
        copyButton.addEventFilter(ActionEvent.ACTION, event -> {
            // The dialog stays open until the files are copied.
            event.consume();
            copy();
        });
        setOnHidden(event -> {
            if (scanning != null) {
                scanning.cancel(true);
            }
        });
        setBusy(false);
        status.setText(texts.get("mods.choose"));
        folder.valueProperty().addListener((property, old, chosen) -> scan(chosen));
        findClients();
    }

    private Node content() {
        folder.setMaxWidth(Double.MAX_VALUE);
        folder.setAccessibleText(texts.get("mods.folder"));
        folder.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(Path path, boolean empty) {
                super.updateItem(path, empty);
                // The end of a long path is what tells the clients apart.
                setTextOverrun(OverrunStyle.LEADING_ELLIPSIS);
                setText(empty || path == null ? "" : path.toString());
            }
        });
        HBox.setHgrow(folder, Priority.ALWAYS);
        browse.setText(texts.get("action.browse"));
        browse.setMinWidth(MFXButton.USE_PREF_SIZE);
        browse.setOnAction(event -> chooseFolder());
        warnings.getStyleClass().add("notice");
        warnings.managedProperty().bind(warnings.visibleProperty());
        warnings.visibleProperty().bind(warnings.textProperty().isNotEmpty());
        tree.setShowRoot(false);
        tree.setCellFactory(view -> new ModCell());
        tree.setMinHeight(120);
        tree.setPrefHeight(120);
        VBox.setVgrow(tree, Priority.ALWAYS);
        progress.setMaxWidth(Double.MAX_VALUE);
        progress.setProgress(MFXProgressBar.INDETERMINATE_PROGRESS);
        Label hint = new Label(texts.get("mods.hint"));
        hint.getStyleClass().add("muted");
        for (Label label : List.of(warnings, status, hint)) {
            label.setWrapText(true);
            label.setMaxWidth(Double.MAX_VALUE);
            label.setPrefWidth(WIDTH);
            // Otherwise the list would take the space of the text.
            label.setMinHeight(Label.USE_PREF_SIZE);
        }
        VBox content = new VBox(10, new Label(texts.get("mods.folder")), new HBox(8, folder, browse),
                hint, warnings, tree, progress, status);
        content.setPrefWidth(WIDTH);
        return content;
    }

    private void findClients() {
        // Fails only if the home folder is unusable. The user can still choose a folder.
        context.background().run(ClientFolder::suggestions, found -> {
            found.stream().filter(path -> !folder.getItems().contains(path)).forEach(folder.getItems()::add);
            if (folder.getValue() == null && !found.isEmpty()) {
                folder.setValue(found.get(0));
            }
        }, error -> { });
    }

    private void chooseFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle(texts.get("mods.folder"));
        File chosen = chooser.showDialog(getDialogPane().getScene().getWindow());
        if (chosen == null) {
            return;
        }
        Path path = chosen.toPath();
        if (path.equals(folder.getValue())) {
            scan(path);
            return;
        }
        if (!folder.getItems().contains(path)) {
            folder.getItems().add(path);
        }
        folder.setValue(path);
    }

    private void scan(Path chosen) {
        showScan(null);
        setBusy(true);
        status.setText(texts.get("mods.scanning"));
        scanning = context.background().run(() -> ClientScan.of(chosen, server.profile()), result -> {
            setBusy(false);
            showScan(result);
        }, error -> {
            setBusy(false);
            status.setText(texts.describe(error));
        });
    }

    private void showScan(ClientScan result) {
        scan = result;
        plan = null;
        items.clear();
        TreeItem<String> root = new TreeItem<>();
        tree.setRoot(root);
        warnings.setText(result == null ? "" : result.warnings().stream()
                .map(warning -> texts.get(warning.key(), warning.arguments().toArray()))
                .collect(Collectors.joining("\n")));
        if (result == null) {
            return;
        }
        for (Side side : Side.values()) {
            addGroup(root, side);
        }
        addInformation(root, "mods.group.existing", result.existing().stream().map(this::describe).toList());
        addInformation(root, "mods.group.damaged", result.damaged());
        updatePlan();
    }

    private void addGroup(TreeItem<String> root, Side side) {
        List<ModFile> mods = scan.mods().stream().filter(mod -> mod.side() == side).toList();
        if (mods.isEmpty()) {
            return;
        }
        CheckBoxTreeItem<String> group = new CheckBoxTreeItem<>(texts.get("mods.group." + side, mods.size()));
        List<ModFile> recommended = scan.recommended();
        for (ModFile mod : mods) {
            CheckBoxTreeItem<String> item = new CheckBoxTreeItem<>(describe(mod));
            items.put(item, mod);
            group.getChildren().add(item);
            item.setSelected(recommended.contains(mod));
            item.selectedProperty().addListener((property, old, selected) -> updatePlan());
        }
        group.setExpanded(side != Side.CLIENT);
        root.getChildren().add(group);
    }

    private void addInformation(TreeItem<String> root, String key, List<String> lines) {
        if (!lines.isEmpty()) {
            TreeItem<String> group = new TreeItem<>(texts.get(key, lines.size()));
            lines.forEach(line -> group.getChildren().add(new TreeItem<>(line)));
            root.getChildren().add(group);
        }
    }

    private String describe(ModFile mod) {
        List<String> parts = new ArrayList<>();
        parts.add(mod.version().isEmpty() ? mod.name() : mod.name() + " " + mod.version());
        if (!mod.name().equals(mod.fileName())) {
            parts.add(mod.fileName());
        }
        if (scan.isDuplicate(mod)) {
            parts.add(texts.get("mods.note.duplicate"));
        }
        if (!scan.fitsServer(mod)) {
            parts.add(texts.get("mods.note.loader", mod.loaders().stream()
                    .sorted()
                    .map(loader -> loader.title())
                    .collect(Collectors.joining(", "))));
        }
        return String.join("  \u2022  ", parts);
    }

    private String describe(ClientScan.Existing existing) {
        String name = existing.mod().name();
        return existing.sameVersion() ? name : name + "  \u2022  " + texts.get("mods.note.version",
                version(existing.mod()), version(existing.onServer()));
    }

    private static String version(ModFile mod) {
        return mod.version().isEmpty() ? "?" : mod.version();
    }

    private void updatePlan() {
        List<ModFile> selected = items.entrySet().stream()
                .filter(item -> item.getKey().isSelected())
                .map(Map.Entry::getValue)
                .toList();
        plan = CopyPlan.of(scan, selected);
        List<String> lines = new ArrayList<>();
        if (items.isEmpty()) {
            lines.add(texts.get("mods.none"));
        } else {
            lines.add(texts.get("mods.selected", plan.files().size()));
        }
        if (!plan.dependencies().isEmpty()) {
            lines.add(texts.get("mods.dependencies", names(plan.dependencies().stream().map(ModFile::name).toList())));
        }
        if (!plan.missing().isEmpty()) {
            lines.add(texts.get("mods.missing", names(plan.missing().entrySet().stream()
                    .map(entry -> entry.getKey() + " (" + names(List.copyOf(entry.getValue())) + ")")
                    .toList())));
        }
        if (!plan.conflicts().isEmpty()) {
            lines.add(texts.get("mods.conflicts", names(List.copyOf(plan.conflicts()))));
        }
        status.setText(String.join("\n", lines));
        copyButton.setDisable(plan.files().isEmpty() || !plan.conflicts().isEmpty());
    }

    private static String names(List<String> names) {
        return names.size() <= MAX_NAMES ? String.join(", ", names)
                : String.join(", ", names.subList(0, MAX_NAMES)) + "... (" + names.size() + ")";
    }

    private void copy() {
        List<ModFile> files = plan.files();
        setBusy(true);
        status.setText(texts.get("mods.copying"));
        // Not cancelled when the dialog is closed: the copy ends by itself, and its result is still shown.
        context.background().run(() -> ModCopy.copy(server, files), result -> {
            close();
            String message = texts.get("mods.copied", result.copied().size());
            String text = result.skipped().isEmpty() ? message : message + "\n\n"
                    + texts.get("mods.skipped", names(result.skipped().stream().map(ModFile::fileName).toList()));
            // JavaFX stops updating the windows if another dialog opens before this one has really closed.
            Platform.runLater(() -> context.dialogs().info(text));
        }, error -> {
            setBusy(false);
            updatePlan();
            context.dialogs().error(error);
        });
    }

    private void setBusy(boolean busy) {
        progress.setVisible(busy);
        for (Node node : List.of(folder, browse, tree)) {
            node.setDisable(busy);
        }
        copyButton.setDisable(true);
    }

    /** Has a check box only for items that can be selected. */
    private static final class ModCell extends CheckBoxTreeCell<String> {

        @Override
        public void updateItem(String text, boolean empty) {
            super.updateItem(text, empty);
            if (!empty && !(getTreeItem() instanceof CheckBoxTreeItem)) {
                setGraphic(null);
            }
        }

    }

}
