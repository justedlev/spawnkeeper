package io.github.justedlev.spawnkeeper.ui;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.MouseEvent;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * Lets menu items edit the text field that was in use before the menu opened. Opening the menu moves the focus to its
 * button, and a text field forgets its selection when it loses the focus.
 */
final class TextEditing {

    private final MenuButton menu;
    private Node previous;
    private int anchor;
    private int caret;
    private boolean pressed;

    TextEditing(MenuButton menu) {
        this.menu = menu;
        // The mouse press arrives before the focus moves, so the selection still exists here.
        menu.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            Node owner = menu.getScene().getFocusOwner();
            if (owner != menu) {
                remember(owner);
                pressed = true;
            }
        });
        menu.sceneProperty().addListener((property, old, scene) -> {
            if (scene != null) {
                follow(scene);
            }
        });
    }

    /** The text field that the menu edits, if there is one. */
    Optional<TextInputControl> field() {
        Scene scene = menu.getScene();
        Node owner = scene.getFocusOwner();
        Node node = owner == menu ? previous : owner;
        return node instanceof TextInputControl field && field.getScene() == scene && !field.isDisabled()
                ? Optional.of(field) : Optional.empty();
    }

    boolean hasSelection() {
        return field()
                .filter(field -> field.isFocused() ? field.getSelection().getLength() > 0 : anchor != caret)
                .isPresent();
    }

    /** Returns to the text field and edits it. Does nothing if no text field was in use. */
    void edit(Consumer<TextInputControl> action) {
        field().ifPresent(field -> {
            if (menu.getScene().getFocusOwner() == menu) {
                field.requestFocus();
                field.selectRange(anchor, caret);
            }
            action.accept(field);
        });
    }

    private void follow(Scene scene) {
        scene.focusOwnerProperty().addListener((property, old, owner) -> {
            if (owner == menu) {
                if (!pressed) {
                    remember(old);
                }
                pressed = false;
            }
        });
    }

    private void remember(Node node) {
        previous = node;
        if (node instanceof TextInputControl field) {
            anchor = field.getAnchor();
            caret = field.getCaretPosition();
        }
    }

}
