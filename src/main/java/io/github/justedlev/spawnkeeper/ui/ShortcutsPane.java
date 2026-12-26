package io.github.justedlev.spawnkeeper.ui;

import io.github.palexdev.materialfx.controls.MFXButton;
import io.github.palexdev.materialfx.controls.MFXScrollPane;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyCombination.ModifierValue;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Lists the actions of the application menu with their shortcuts, and lets the user change them. */
final class ShortcutsPane extends VBox {

    private final UiContext context;
    private final Texts texts;
    private final Shortcuts shortcuts;
    private final Map<MenuItem, MFXButton> buttons = new HashMap<>();
    private final Label status = new Label();
    /** The item that waits for its new keys, or null. */
    private MenuItem waiting;

    ShortcutsPane(UiContext context, List<MenuItem> menu, Shortcuts shortcuts) {
        super(12);
        this.context = context;
        this.texts = context.texts();
        this.shortcuts = shortcuts;
        VBox rows = new VBox();
        rows.getStyleClass().add("rows");
        for (MenuItem item : menu) {
            if (item instanceof Menu submenu && submenu.getItems().stream().anyMatch(entry -> entry.getId() != null)) {
                Label title = new Label(submenu.getText());
                title.getStyleClass().add("section");
                rows.getChildren().add(title);
                submenu.getItems().stream()
                        .filter(entry -> entry.getId() != null)
                        .forEach(entry -> rows.getChildren().add(row(entry)));
            }
        }
        MFXScrollPane scroll = new MFXScrollPane(rows);
        scroll.setFitToWidth(true);
        scroll.setPrefSize(620, 440);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        Label hint = new Label(texts.get("shortcuts.hint"));
        hint.setWrapText(true);
        hint.setMaxWidth(620);
        hint.getStyleClass().add("muted");
        status.setWrapText(true);
        status.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(status, Priority.ALWAYS);
        MFXButton reset = new MFXButton(texts.get("shortcuts.reset"));
        reset.setMinWidth(USE_PREF_SIZE);
        reset.setOnAction(event -> {
            waiting = null;
            shortcuts.reset();
            saved();
        });
        HBox footer = new HBox(12, status, reset);
        footer.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(hint, scroll, footer);
        // As a filter, so the pressed keys do not click buttons or close the dialog.
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (waiting != null) {
                event.consume();
                receive(event);
            }
        });
        update();
    }

    private Node row(MenuItem item) {
        Label name = new Label(item.getText());
        Label description = new Label(texts.get("shortcut." + item.getId()));
        description.setWrapText(true);
        description.getStyleClass().add("caption");
        VBox labels = new VBox(name, description);
        HBox.setHgrow(labels, Priority.ALWAYS);
        MFXButton button = new MFXButton();
        button.setPrefWidth(170);
        button.setMinWidth(170);
        button.setDisable(Shortcuts.isFixed(item.getId()));
        button.setOnAction(event -> {
            waiting = item;
            status.setText("");
            update();
        });
        button.focusedProperty().addListener((property, old, focused) -> {
            if (!focused && waiting == item) {
                waiting = null;
                update();
            }
        });
        buttons.put(item, button);
        HBox row = new HBox(12, labels, button);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private void receive(KeyEvent event) {
        KeyCode code = event.getCode();
        boolean modified = event.isShortcutDown() || event.isAltDown();
        if (code.isModifierKey()) {
            return;
        }
        if (code == KeyCode.ESCAPE && !modified) {
            waiting = null;
            update();
        } else if ((code == KeyCode.BACK_SPACE || code == KeyCode.DELETE) && !modified) {
            assign(null);
        } else if (code == KeyCode.UNDEFINED || !modified && !code.isFunctionKey()) {
            // A plain letter would run the action while the user types.
            status.setText(texts.get("shortcuts.invalid"));
        } else {
            assign(new KeyCodeCombination(code, modifier(event.isShiftDown()), ModifierValue.UP,
                    modifier(event.isAltDown()), ModifierValue.UP, modifier(event.isShortcutDown())));
        }
    }

    private void assign(KeyCombination combination) {
        shortcuts.assign(waiting.getId(), combination).ifPresentOrElse(
                user -> status.setText(texts.get("shortcuts.used", combination.getDisplayText(), user.getText())),
                () -> {
                    waiting = null;
                    saved();
                });
    }

    private void saved() {
        status.setText("");
        update();
        context.saveShortcuts().accept(shortcuts.custom());
    }

    private void update() {
        buttons.forEach((item, button) -> {
            KeyCombination combination = item.getAccelerator();
            button.setText(item == waiting ? texts.get("shortcuts.press")
                    : combination == null ? texts.get("shortcuts.none") : combination.getDisplayText());
            button.setAccessibleText(item.getText() + ": " + Objects.requireNonNullElse(button.getText(), ""));
        });
    }

    private static ModifierValue modifier(boolean down) {
        return down ? ModifierValue.DOWN : ModifierValue.UP;
    }

}
