package io.github.justedlev.spawnkeeper.ui;

import io.github.palexdev.materialfx.controls.MFXButton;
import io.github.palexdev.mfxresources.fonts.MFXFontIcon;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** The positions are from the original button: https://uiverse.io/Voxybuns/lucky-fireant-71 */
@ExtendWith(JavaFxExtension.class)
@Timeout(60)
class ButtonFaceTest {

    private static final double FONT_SIZE = 13;
    private static final double NORMAL = -0.2 * FONT_SIZE;
    private static final double BELOW_MOUSE = -0.33 * FONT_SIZE;
    private static final double PRESSED = 0;

    private Stage stage;

    private void show(Node... nodes) throws Exception {
        TestWindow.onInterface(() -> {
            VBox root = new VBox(nodes);
            root.getStylesheets().addAll(Stream.of("style.css", "theme-dark.css")
                    .map(name -> Themes.class.getResource("/gui/" + name).toExternalForm())
                    .toList());
            stage = new Stage();
            stage.setScene(new Scene(root, 500, 400));
            stage.show();
            root.applyCss();
            root.layout();
            return null;
        });
    }

    @AfterEach
    void close() throws Exception {
        TestWindow.onInterface(() -> {
            if (stage != null) {
                stage.hide();
            }
            return null;
        });
        assertEquals(List.of(), JavaFxExtension.takeUncaught());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "primary", "danger"})
    void movesFaceWithTextAndIcon(String kind) throws Exception {
        MFXButton button = button("Start", kind);
        show(button);
        awaitPosition(button, NORMAL);
        set(button, "hover", true);
        awaitPosition(button, BELOW_MOUSE);
        // The real state and not only its style, so the parts of MaterialFX notice it too.
        TestWindow.onInterface(() -> {
            button.arm();
            return null;
        });
        awaitPosition(button, PRESSED);
        TestWindow.onInterface(() -> {
            button.disarm();
            return null;
        });
        awaitPosition(button, BELOW_MOUSE);
        set(button, "hover", false);
        awaitPosition(button, NORMAL);
    }

    @Test
    void takesTimeToMove() throws Exception {
        MFXButton button = button("Start", "");
        show(button);
        awaitPosition(button, NORMAL);
        double start = TestWindow.onInterface(() -> {
            button.pseudoClassStateChanged(PseudoClass.getPseudoClass("hover"), true);
            button.applyCss();
            return face(button).getTranslateY();
        });
        assertEquals(NORMAL, start, 0.01);
        awaitPosition(button, BELOW_MOUSE);
    }

    @Test
    void keepsPlaceInLayout() throws Exception {
        MFXButton text = button("Start", "primary");
        MFXButton icon = button("", "danger");
        MFXButton inStrip = button("", "");
        ToggleButton toggle = new ToggleButton("", new MFXFontIcon("fas-stop", 14));
        VBox strip = new VBox(inStrip, toggle);
        strip.getStyleClass().add("console-options");
        Label neighbor = new Label("Neighbor");
        HBox row = new HBox(8, text, icon, strip, neighbor);
        Label below = new Label("Below");
        show(row, below);

        List<Region> all = List.of(text, icon, inStrip, toggle, strip, neighbor, row, below);
        List<Bounds> before = TestWindow.onInterface(() -> all.stream().map(ButtonFaceTest::place).toList());
        for (ButtonBase button : List.of(text, icon, inStrip, toggle)) {
            for (String state : List.of("hover", "armed", "focused", "disabled")) {
                set(button, state, true);
                awaitPosition(button, switch (state) {
                    case "hover" -> BELOW_MOUSE;
                    case "armed" -> PRESSED;
                    default -> NORMAL;
                });
                assertEquals(before, TestWindow.onInterface(() -> {
                    stage.getScene().getRoot().layout();
                    return all.stream().map(ButtonFaceTest::place).toList();
                }), state);
                set(button, state, false);
                awaitPosition(button, NORMAL);
            }
        }
    }

    /** A container that cuts off its content must not cut off the raised face. */
    @ParameterizedTest
    @ValueSource(strings = {"hover", "armed", "focused"})
    void drawsFaceInsideButton(String state) throws Exception {
        MFXButton button = button("Start", "");
        show(button);
        set(button, state, true);
        awaitPosition(button, switch (state) {
            case "hover" -> BELOW_MOUSE;
            case "armed" -> PRESSED;
            default -> NORMAL;
        });
        Bounds drawn = TestWindow.onInterface(() -> {
            Region face = face(button);
            double top = face.getBackground().getFills().getFirst().getInsets().getTop();
            return new BoundingBox(0, top + face.getTranslateY(), face.getWidth(), face.getHeight() - top);
        });
        assertTrue(drawn.getMinY() >= 0, "The face starts at " + drawn.getMinY());
        assertTrue(drawn.getMaxY() <= button.getHeight() + 0.01, "The face ends at " + drawn.getMaxY());
        assertEquals(button.getWidth(), drawn.getWidth());
    }

    @Test
    void disabledButtonDoesNotMove() throws Exception {
        MFXButton button = button("Start", "");
        show(button);
        set(button, "hover", true);
        awaitPosition(button, BELOW_MOUSE);
        TestWindow.onInterface(() -> {
            button.setDisable(true);
            return null;
        });
        awaitPosition(button, NORMAL);
        assertTrue(button.getOpacity() < 1);
        set(button, "armed", true);
        awaitPosition(button, NORMAL);
    }

    @Test
    void showsKindAndFocus() throws Exception {
        MFXButton normal = button("Stop", "");
        MFXButton primary = button("Start", "primary");
        MFXButton danger = button("Delete", "danger");
        // Takes the focus of the window.
        Label other = new Label();
        other.setFocusTraversable(true);
        show(other, normal, primary, danger);
        TestWindow.onInterface(() -> {
            other.requestFocus();
            stage.getScene().getRoot().applyCss();
            assertEquals(List.of(Color.web("#e8e8e8"), Color.web("#86c84f"), Color.web("#f0897b")),
                    Stream.of(normal, primary, danger).map(ButtonFaceTest::color).toList());
            assertEquals(2, face(primary).getBackground().getFills().size());
            assertEquals(Cursor.HAND, primary.getCursor());
            return null;
        });
        set(primary, "focused", true);
        assertEquals(4, face(primary).getBackground().getFills().size());
        assertEquals(Color.web("#86c84f"), color(primary));
    }

    @Test
    void selectedButtonStaysPressed() throws Exception {
        ToggleButton button = new ToggleButton("", new MFXFontIcon("fas-stop", 14));
        VBox strip = new VBox(button);
        strip.getStyleClass().add("console-options");
        show(strip);
        awaitPosition(button, NORMAL);
        click(button);
        awaitPosition(button, PRESSED);
        set(button, "hover", true);
        awaitPosition(button, PRESSED);
        click(button);
        awaitPosition(button, BELOW_MOUSE);
    }

    /** The skin replaces its parts when the text or the icon changes. */
    @Test
    void movesNewIcon() throws Exception {
        MFXButton button = button("", "");
        show(button);
        Node old = button.getGraphic();
        TestWindow.onInterface(() -> {
            button.setGraphic(new MFXFontIcon("fas-play", 14));
            button.setText("Start");
            return null;
        });
        set(button, "hover", true);
        awaitPosition(button, BELOW_MOUSE);
        assertFalse(old.translateYProperty().isBound());
        assertEquals(0, old.getTranslateY());
        assertEquals(1, button.getChildrenUnmodifiable().stream().filter(ButtonFace.class::isInstance).count());
        assertInstanceOf(ButtonFace.class, button.getChildrenUnmodifiable().getFirst());
    }

    @Test
    void changesButtonsOfDialogsButNotOtherControls() throws Exception {
        DialogPane dialog = new DialogPane();
        dialog.getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
        ComboBox<String> comboBox = new ComboBox<>();
        Spinner<Integer> spinner = new Spinner<>(1, 5, 1);
        show(dialog, comboBox, spinner);
        for (ButtonType type : dialog.getButtonTypes()) {
            Button button = (Button) dialog.lookupButton(type);
            // The default button has the focus.
            awaitPosition(button, NORMAL);
            set(button, "hover", true);
            awaitPosition(button, BELOW_MOUSE);
        }
        TestWindow.onInterface(() -> {
            assertEquals(List.of(), Stream.of(comboBox, spinner)
                    .flatMap(control -> control.lookupAll(".button-face").stream())
                    .toList());
            return null;
        });
    }

    private static MFXButton button(String text, String kind) {
        MFXButton button = new MFXButton(text, new MFXFontIcon("fas-stop", 14));
        if (!kind.isEmpty()) {
            button.getStyleClass().add(kind);
        }
        return button;
    }

    private static void set(Node node, String state, boolean active) throws Exception {
        TestWindow.onInterface(() -> {
            node.pseudoClassStateChanged(PseudoClass.getPseudoClass(state), active);
            node.applyCss();
            return null;
        });
    }

    private static void click(ButtonBase button) throws Exception {
        TestWindow.onInterface(() -> {
            button.fire();
            return null;
        });
    }

    /** Without the drawing, which moves. */
    private static Bounds place(Region region) {
        return new BoundingBox(region.getLayoutX(), region.getLayoutY(), region.getWidth(), region.getHeight());
    }

    private static Color color(ButtonBase button) {
        return (Color) face(button).getBackground().getFills().getLast().getFill();
    }

    private static Region face(ButtonBase button) {
        return (Region) button.lookup(".button-face");
    }

    /** Waits for the end of the animation. The text and the icon must be at the same place as the face. */
    private static void awaitPosition(ButtonBase button, double expected) throws Exception {
        TestWindow.awaitTrue("The face is not at " + expected, () -> {
            ObservableList<Node> parts = button.getChildrenUnmodifiable();
            return parts.size() > 1 && parts.stream().allMatch(part -> Math.abs(part.getTranslateY() - expected) < 0.01);
        });
    }

}
