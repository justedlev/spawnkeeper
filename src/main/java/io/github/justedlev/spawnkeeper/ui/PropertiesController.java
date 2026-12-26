package io.github.justedlev.spawnkeeper.ui;

import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.PropertiesFile;
import io.github.justedlev.spawnkeeper.files.PropertyRules;
import io.github.justedlev.spawnkeeper.files.ServerLayout;
import io.github.justedlev.spawnkeeper.server.Server;
import io.github.palexdev.materialfx.controls.MFXButton;
import io.github.palexdev.materialfx.controls.MFXPasswordField;
import io.github.palexdev.materialfx.controls.MFXScrollPane;
import io.github.palexdev.materialfx.controls.MFXTextField;
import io.github.palexdev.materialfx.controls.MFXToggleButton;
import io.github.palexdev.materialfx.enums.FloatMode;
import javafx.beans.property.Property;
import javafx.fxml.FXML;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Consumer;

/** Edits {@code server.properties}. */
public class PropertiesController {

    /** Main settings with the defaults the server uses when they are missing. */
    private static final Map<String, String> COMMON = new LinkedHashMap<>();

    static {
        COMMON.put("motd", "A Minecraft Server");
        COMMON.put("gamemode", "survival");
        COMMON.put("difficulty", "easy");
        COMMON.put("max-players", "20");
        COMMON.put("server-port", "25565");
        COMMON.put("view-distance", "10");
        COMMON.put("level-name", "world");
        COMMON.put("level-seed", "");
        COMMON.put("online-mode", "true");
        COMMON.put("white-list", "false");
    }

    private static final Map<String, List<String>> CHOICES = Map.of(
            "gamemode", List.of("survival", "creative", "adventure", "spectator"),
            "difficulty", List.of("peaceful", "easy", "normal", "hard"));

    private final UiContext context;
    private final Texts texts;
    private final Map<String, String> changes = new LinkedHashMap<>();
    /** The editor of each setting, followed by an explanation if its value is wrong. */
    private final Map<String, VBox> cells = new LinkedHashMap<>();
    /** The values the form was built from, or null if there is no form. */
    private Map<String, String> displayed;
    private Server server;
    private Consumer<Map<String, String>> onLoaded = values -> { };

    @FXML private MFXTextField filter;
    @FXML private Label status;
    @FXML private MFXButton saveButton;
    @FXML private Label newFileHint;
    @FXML private MFXScrollPane scroll;
    @FXML private VBox rows;

    public PropertiesController(UiContext context) {
        this.context = context;
        this.texts = context.texts();
    }

    @FXML
    void initialize() {
        newFileHint.managedProperty().bind(newFileHint.visibleProperty());
        filter.textProperty().addListener((property, old, text) -> applyFilter());
    }

    /** Sets the action that receives the values every time the file is read. */
    void onLoaded(Consumer<Map<String, String>> action) {
        onLoaded = action;
    }

    /** Shows another server. If the tab is not visible, {@link #refresh} builds the form when it opens. */
    void show(Server newServer, boolean visible) {
        server = newServer;
        filter.clear();
        clear();
        load(visible);
    }

    /** Reads the file again unless that would discard edits. */
    void refresh() {
        if (server != null && changes.isEmpty()) {
            load(true);
        }
    }

    @FXML
    void reload() {
        clear();
        load(true);
    }

    private void clear() {
        changes.clear();
        rows.getChildren().clear();
        cells.clear();
        displayed = null;
    }

    /** Reads the file, and builds the form if the tab is visible and the form does not show these values yet. */
    private void load(boolean visible) {
        Map<String, String> values;
        try {
            values = PropertiesFile.read(file());
        } catch (IOException e) {
            clear();
            newFileHint.setVisible(false);
            updateStatus(texts.describe(e));
            return;
        }
        newFileHint.setVisible(!Files.exists(file()));
        onLoaded.accept(values);
        updateStatus("");
        if (visible && !values.equals(displayed)) {
            build(values);
        }
    }

    private void build(Map<String, String> values) {
        clear();
        VBox common = section("properties.common");
        COMMON.forEach((key, fallback) -> common.getChildren().add(
                row(key, texts.get("property." + key), values.getOrDefault(key, fallback))));
        Map<String, String> other = new TreeMap<>(values);
        other.keySet().removeAll(COMMON.keySet());
        if (!other.isEmpty()) {
            VBox section = section("properties.other");
            other.forEach((key, value) -> section.getChildren().add(row(key, null, value)));
        }
        displayed = values;
        applyFilter();
    }

    boolean canSave() {
        return !saveButton.isDisabled();
    }

    @FXML
    void save() {
        check().ifPresent(this::write);
    }

    private void write(Map<String, String> checked) {
        try {
            PropertiesFile.update(file(), checked);
            boolean active = server.process().state().isActive();
            reload();
            status.setText(texts.get(active ? "properties.saved.restart" : "properties.saved"));
        } catch (IOException e) {
            context.dialogs().error(e);
        }
    }

    /**
     * Returns the values to save, or marks the wrong ones and returns nothing. Only changed settings are checked, so a
     * value that was already wrong in the file does not prevent saving the others.
     */
    private Optional<Map<String, String>> check() {
        Map<String, String> checked = new LinkedHashMap<>();
        VBox firstWrong = null;
        for (Map.Entry<String, VBox> cell : cells.entrySet()) {
            String key = cell.getKey();
            if (!changes.containsKey(key)) {
                continue;
            }
            clearError(key);
            try {
                checked.put(key, PropertyRules.check(key, changes.get(key)));
            } catch (UserException e) {
                showError(cell.getValue(), texts.describe(e));
                firstWrong = firstWrong == null ? cell.getValue() : firstWrong;
            }
        }
        if (firstWrong == null) {
            return Optional.of(checked);
        }
        status.setText(texts.get("properties.invalid"));
        // The filter could hide the wrong setting.
        filter.clear();
        scrollTo(firstWrong);
        firstWrong.getChildren().get(0).requestFocus();
        return Optional.empty();
    }

    private void showError(VBox cell, String text) {
        Label error = new Label(text);
        error.getStyleClass().add("field-error");
        error.setWrapText(true);
        cell.getChildren().get(0).getStyleClass().add("invalid");
        cell.getChildren().add(error);
    }

    private void clearError(String key) {
        VBox cell = cells.get(key);
        cell.getChildren().get(0).getStyleClass().remove("invalid");
        cell.getChildren().remove(1, cell.getChildren().size());
    }

    private void scrollTo(Node node) {
        scroll.applyCss();
        scroll.layout();
        Bounds target = rows.sceneToLocal(node.localToScene(node.getBoundsInLocal()));
        double visible = scroll.getViewportBounds().getHeight();
        double hidden = rows.getHeight() - visible;
        double top = scroll.getVvalue() * hidden;
        if (hidden > 0 && (target.getMinY() < top || target.getMaxY() > top + visible)) {
            scroll.setVvalue(Math.max(0, Math.min(1, (target.getCenterY() - visible / 2) / hidden)));
        }
    }

    private Path file() {
        return ServerLayout.properties(server.profile().directoryPath());
    }

    private VBox section(String key) {
        Label label = new Label(texts.get(key));
        label.getStyleClass().add("section");
        VBox section = new VBox(10, label);
        section.getStyleClass().add("card");
        section.managedProperty().bind(section.visibleProperty());
        rows.getChildren().add(section);
        return section;
    }

    private Node row(String key, String title, String value) {
        Label keyLabel = new Label(key);
        keyLabel.getStyleClass().add("property-key");
        VBox labels = title == null ? new VBox(keyLabel) : new VBox(new Label(title), keyLabel);
        labels.setPrefWidth(330);
        labels.setMinWidth(330);
        labels.setAlignment(Pos.CENTER_LEFT);
        Control editor = editor(key, value);
        VBox cell = new VBox(4, editor);
        cell.setAlignment(Pos.CENTER_LEFT);
        cells.put(key, cell);
        HBox.setHgrow(cell, Priority.ALWAYS);
        HBox row = new HBox(12, labels, cell);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setUserData((key + " " + (title == null ? "" : title)).toLowerCase(Locale.ROOT));
        row.managedProperty().bind(row.visibleProperty());
        return row;
    }

    private Control editor(String key, String value) {
        if (value.equals("true") || value.equals("false")) {
            MFXToggleButton box = new MFXToggleButton();
            box.setSelected(Boolean.parseBoolean(value));
            return track(box, box.selectedProperty(), key, value);
        }
        if (CHOICES.getOrDefault(key, List.of()).contains(value)) {
            ComboBox<String> box = new ComboBox<>();
            box.getItems().setAll(CHOICES.get(key));
            box.setValue(value);
            box.setMaxWidth(Double.MAX_VALUE);
            return track(box, box.valueProperty(), key, value);
        }
        TextField field = key.endsWith("password") ? passwordField() : textField();
        field.setMaxWidth(Double.MAX_VALUE);
        field.setText(value);
        return track(field, field.textProperty(), key, value);
    }

    /** Creating an {@link MFXTextField} takes over 10 ms, which is too slow for a form with dozens of fields. */
    private static TextField textField() {
        TextField field = new TextField();
        field.getStyleClass().add("mfx-text-field");
        return field;
    }

    /** There are only a few passwords, and the standard field has no button to show them. */
    private static TextField passwordField() {
        MFXPasswordField field = new MFXPasswordField();
        field.setFloatMode(FloatMode.DISABLED);
        return field;
    }

    private Control track(Control control, Property<?> property, String key, String original) {
        control.setAccessibleText(key);
        property.addListener((observable, old, value) -> {
            clearError(key);
            if (value == null || value.toString().equals(original)) {
                changes.remove(key);
            } else {
                changes.put(key, value.toString());
            }
            updateStatus(changes.isEmpty() ? "" : texts.get("unsaved"));
        });
        return control;
    }

    private void updateStatus(String text) {
        status.setText(text);
        saveButton.setDisable(changes.isEmpty());
    }

    private void applyFilter() {
        String query = filter.getText().trim().toLowerCase(Locale.ROOT);
        for (Node section : rows.getChildren()) {
            boolean anyVisible = false;
            for (Node row : ((VBox) section).getChildren()) {
                if (row.getUserData() instanceof String searchable) {
                    row.setVisible(searchable.contains(query));
                    anyVisible |= row.isVisible();
                }
            }
            section.setVisible(anyVisible);
        }
    }

}
