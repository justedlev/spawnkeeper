package io.github.justedlev.spawnkeeper.ui;

import javafx.event.Event;
import javafx.event.EventType;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(JavaFxExtension.class)
@Timeout(60)
class RangeSliderTest {

    /** The slider goes from 512 to 8192 in 15 steps of 40 pixels, between two handles of 12 pixels. */
    private static final int STEP_WIDTH = 40;
    private static final int START = 12;

    private final List<String> moves = new ArrayList<>();
    private RangeSlider slider;

    @Test
    void showsValuesWithoutChangingThem() throws Exception {
        test(3000, 99_999, () -> {
            assertValues(3000, 99_999);
            slider.show(100, 200);
            assertValues(100, 200);
            slider.layout();
            assertEquals(START, handle("low").getBoundsInParent().getMaxX());
            assertEquals(START, handle("high").getBoundsInParent().getMinX());
            slider.show(50_000, 99_999);
            slider.layout();
            assertEquals(START + 15 * STEP_WIDTH, handle("low").getBoundsInParent().getMaxX());
            assertEquals(START + 15 * STEP_WIDTH, handle("high").getBoundsInParent().getMinX());
            assertEquals(List.of(), moves);
            return null;
        });
    }

    @Test
    void movesWithKeyboard() throws Exception {
        test(1024, 4096, () -> {
            press("low", KeyCode.RIGHT);
            press("low", KeyCode.UP);
            press("low", KeyCode.LEFT);
            press("high", KeyCode.DOWN);
            press("high", KeyCode.PAGE_UP);
            assertEquals(List.of("low 1536", "low 2048", "low 1536", "high 3584", "high 5632"), moves);
            press("high", KeyCode.END);
            press("low", KeyCode.HOME);
            assertValues(512, 8192);
            press("high", KeyCode.PAGE_DOWN);
            assertValues(512, 6144);
            press("low", KeyCode.TAB);
            assertValues(512, 6144);
            return null;
        });
    }

    @Test
    void movesValuesBetweenStepsToClosestStep() throws Exception {
        test(3000, 3100, () -> {
            press("low", KeyCode.LEFT);
            press("high", KeyCode.RIGHT);
            assertValues(2560, 3584);
            slider.show(3000, 5000);
            press("low", KeyCode.RIGHT);
            press("high", KeyCode.LEFT);
            assertValues(3072, 4608);
            return null;
        });
    }

    @Test
    void bringsBackTooHighValues() throws Exception {
        test(1024, 99_999, () -> {
            // There is nothing above the end, so this must not lower the value.
            press("high", KeyCode.RIGHT);
            press("high", KeyCode.END);
            assertValues(1024, 99_999);
            press("high", KeyCode.LEFT);
            assertValues(1024, 8192);
            press("high", KeyCode.LEFT);
            assertValues(1024, 7680);
            return null;
        });
    }

    @Test
    void handlesStopAtEachOther() throws Exception {
        test(2560, 3000, () -> {
            press("low", KeyCode.RIGHT);
            assertValues(3000, 3000);
            press("low", KeyCode.END);
            press("high", KeyCode.HOME);
            assertValues(3000, 3000);
            slider.layout();
            // Both can still be seen and dragged.
            assertEquals(handle("low").getBoundsInParent().getMaxX(), handle("high").getBoundsInParent().getMinX());
            slider.show(2560, 2560);
            slider.layout();
            drag(x(2560) - 5, x(2560) - 5 - STEP_WIDTH);
            assertValues(2048, 2560);
            slider.show(2560, 2560);
            drag(x(2560) + 5, x(2560) + 5 + 2 * STEP_WIDTH);
            assertValues(2560, 3584);
            drag(x(3584) + 5, 0);
            assertValues(2560, 2560);
            return null;
        });
    }

    @Test
    void movesWithMouse() throws Exception {
        test(1024, 6144, () -> {
            click(x(2048) + 3);
            assertValues(2048, 6144);
            click(x(7168) + 15);
            assertValues(2048, 7168);
            drag(x(7168) + 5, 10_000);
            assertValues(2048, 8192);
            return null;
        });
    }

    @Test
    void clickOnHandleKeepsExactValue() throws Exception {
        test(3000, 99_999, () -> {
            double low = handle("low").getBoundsInParent().getCenterX();
            click(low);
            click(handle("high").getBoundsInParent().getCenterX());
            // The mouse moves a little during most clicks.
            mouse(MouseEvent.MOUSE_PRESSED, low, true);
            mouse(MouseEvent.MOUSE_DRAGGED, low + 1, true);
            mouse(MouseEvent.MOUSE_RELEASED, low + 1, true);
            assertValues(3000, 99_999);
            assertEquals(List.of(), moves);
            return null;
        });
    }

    @Test
    void isAccessible() throws Exception {
        test(1024, 3000, () -> {
            assertEquals("Start", handle("low").getAccessibleText());
            assertEquals("Maximum", handle("high").getAccessibleText());
            assertTrue(handle("low").isFocusTraversable() && handle("high").isFocusTraversable());
            assertEquals(3000.0, handle("high").queryAccessibleAttribute(AccessibleAttribute.VALUE));
            assertEquals("3000 units", handle("high").queryAccessibleAttribute(AccessibleAttribute.VALUE_STRING));
            handle("high").executeAccessibleAction(AccessibleAction.INCREMENT);
            handle("low").executeAccessibleAction(AccessibleAction.SET_VALUE, 2000.0);
            assertValues(2048, 3072);
            return null;
        });
    }

    private void test(int low, int high, Callable<Void> work) throws Exception {
        TestWindow.onInterface(() -> {
            slider = new RangeSlider();
            slider.setLimits(512, 8192, 512, 6144, value -> value + " units");
            slider.setHandles("Start", value -> moves.add("low " + value),
                    "Maximum", value -> moves.add("high " + value));
            slider.show(low, high);
            new Scene(new Pane(slider));
            slider.resize(2 * START + 15 * STEP_WIDTH, 22);
            slider.layout();
            return work.call();
        });
    }

    private void assertValues(int low, int high) {
        assertEquals(List.of(low, high), List.of(slider.low(), slider.high()));
    }

    private Node handle(String name) {
        return slider.lookup("#" + name + "Handle");
    }

    private static double x(int value) {
        return START + (value - 512) / 512.0 * STEP_WIDTH;
    }

    private void press(String handle, KeyCode key) {
        Event.fireEvent(handle(handle),
                new KeyEvent(KeyEvent.KEY_PRESSED, "", key.getName(), key, false, false, false, false));
    }

    private void click(double x) {
        mouse(MouseEvent.MOUSE_PRESSED, x, true);
        mouse(MouseEvent.MOUSE_RELEASED, x, true);
    }

    private void drag(double from, double to) {
        mouse(MouseEvent.MOUSE_PRESSED, from, true);
        mouse(MouseEvent.MOUSE_DRAGGED, to, false);
        mouse(MouseEvent.MOUSE_RELEASED, to, false);
    }

    private void mouse(EventType<MouseEvent> type, double x, boolean still) {
        Event.fireEvent(slider, new MouseEvent(type, x, 11, x, 11, MouseButton.PRIMARY, 1, false, false, false, false,
                true, false, false, false, false, still, null));
    }

}
