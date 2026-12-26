package io.github.justedlev.spawnkeeper.ui;

import javafx.css.PseudoClass;
import javafx.geometry.Orientation;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/**
 * A slider with two handles for the ends of a range. Neither JavaFX nor MaterialFX has one.
 *
 * <p>Only the user moves a value to a step. {@link #show} keeps values between two steps or outside the slider as they
 * are, and only draws the latter at its end.
 */
public class RangeSlider extends Region {

    private static final double HANDLE_WIDTH = 12;
    private static final double HANDLE_HEIGHT = 22;
    private static final double TRACK_HEIGHT = 6;
    /** Different from the other part, so that not only the color shows it. */
    private static final double MARKED_HEIGHT = 12;
    private static final int PAGE_STEPS = 4;
    private static final PseudoClass MARKED = PseudoClass.getPseudoClass("marked");

    private final Region track = part("range-track");
    private final Region markedTrack = part("range-track");
    private final Region bar = part("range-bar");
    private final Region markedBar = part("range-bar");
    // They stand on the outer sides of their values, so both can be seen and used when the values are equal.
    private final Handle low = new Handle("lowHandle", "low");
    private final Handle high = new Handle("highHandle", "high");

    private int min;
    private int max = 1;
    private int step = 1;
    private int markedFrom = 1;
    private IntFunction<String> format = Integer::toString;

    private Handle dragged;
    /** From the value of the dragged handle to the mouse. */
    private double dragOffset;

    public RangeSlider() {
        getStyleClass().add("range-slider");
        markedTrack.pseudoClassStateChanged(MARKED, true);
        markedBar.pseudoClassStateChanged(MARKED, true);
        getChildren().addAll(track, markedTrack, bar, markedBar, low, high);
        getChildren().forEach(node -> node.setManaged(false));
        setPickOnBounds(true);
        setOnMousePressed(this::press);
        setOnMouseDragged(this::drag);
        setOnMouseReleased(event -> dragged = null);
    }

    /**
     * Sets what can be chosen. Called once.
     *
     * @param newMax        a whole number of steps above the minimum
     * @param newMarkedFrom where the part that is not recommended begins
     */
    void setLimits(int newMin, int newMax, int newStep, int newMarkedFrom, IntFunction<String> newFormat) {
        min = newMin;
        max = newMax;
        step = newStep;
        markedFrom = newMarkedFrom;
        format = newFormat;
        requestLayout();
    }

    /** Sets the names of the handles, and what happens when the user moves one of them. */
    void setHandles(String lowName, IntConsumer onLow, String highName, IntConsumer onHigh) {
        low.setUp(lowName, onLow);
        high.setUp(highName, onHigh);
    }

    /** Shows exactly these values, without calling the actions for moved handles. */
    void show(int newLow, int newHigh) {
        low.setValue(newLow);
        high.setValue(newHigh);
    }

    int low() {
        return low.value;
    }

    int high() {
        return high.value;
    }

    private void press(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY) {
            return;
        }
        double x = event.getX();
        double lowX = position(low.value);
        double highX = position(high.value);
        dragged = x <= lowX || x < highX && x - lowX < highX - x ? low : high;
        double value = dragged == low ? lowX : highX;
        boolean onHandle = dragged == low ? x >= lowX - HANDLE_WIDTH && x <= lowX
                : x >= highX && x <= highX + HANDLE_WIDTH;
        dragOffset = onHandle ? x - value : 0;
        dragged.requestFocus();
        if (!onHandle) {
            dragged.move(valueAt(x));
        }
        event.consume();
    }

    private void drag(MouseEvent event) {
        // A click with a slightly moving mouse must not change a value between two steps.
        if (dragged != null && !event.isStillSincePress()) {
            dragged.move(valueAt(event.getX() - dragOffset));
        }
        event.consume();
    }

    private int valueAt(double x) {
        double share = Math.clamp((x - HANDLE_WIDTH) / trackLength(), 0, 1);
        return min + (int) Math.round(share * (max - min) / step) * step;
    }

    private double position(int value) {
        double share = Math.clamp(((double) value - min) / (max - min), 0, 1);
        return snapPositionX(HANDLE_WIDTH + share * trackLength());
    }

    private double trackLength() {
        return Math.max(1, getWidth() - 2 * HANDLE_WIDTH);
    }

    @Override
    protected double computeMinWidth(double height) {
        return 120;
    }

    @Override
    protected double computePrefWidth(double height) {
        return 260;
    }

    @Override
    protected double computeMinHeight(double width) {
        return HANDLE_HEIGHT;
    }

    @Override
    protected double computePrefHeight(double width) {
        return HANDLE_HEIGHT;
    }

    @Override
    protected void layoutChildren() {
        double start = HANDLE_WIDTH;
        double end = start + trackLength();
        double marked = position(markedFrom);
        double lowX = position(low.value);
        double highX = position(high.value);
        layoutPart(track, start, marked, TRACK_HEIGHT);
        layoutPart(markedTrack, marked, end, MARKED_HEIGHT);
        layoutPart(bar, lowX, Math.min(highX, marked), TRACK_HEIGHT);
        layoutPart(markedBar, Math.max(lowX, marked), highX, MARKED_HEIGHT);
        double y = snapPositionY((getHeight() - HANDLE_HEIGHT) / 2);
        low.resizeRelocate(lowX - HANDLE_WIDTH, y, HANDLE_WIDTH, HANDLE_HEIGHT);
        high.resizeRelocate(highX, y, HANDLE_WIDTH, HANDLE_HEIGHT);
    }

    private void layoutPart(Region part, double from, double to, double height) {
        part.setVisible(to > from);
        part.resizeRelocate(from, snapPositionY((getHeight() - height) / 2), Math.max(0, to - from), height);
    }

    private static Region part(String style) {
        Region part = new Region();
        part.getStyleClass().add(style);
        part.setMouseTransparent(true);
        return part;
    }

    /** Can be moved with the keyboard, and is a slider of its own for screen readers. */
    private final class Handle extends Region {

        private int value;
        private IntConsumer onMoved = moved -> { };

        private Handle(String id, String style) {
            setId(id);
            getStyleClass().addAll("range-handle", style);
            setFocusTraversable(true);
            setAccessibleRole(AccessibleRole.SLIDER);
            setOnKeyPressed(this::press);
        }

        private void setUp(String name, IntConsumer action) {
            setAccessibleText(name);
            Tooltip.install(this, new Tooltip(name));
            onMoved = action;
        }

        private void setValue(int newValue) {
            if (value != newValue) {
                value = newValue;
                notifyAccessibleAttributeChanged(AccessibleAttribute.VALUE);
                notifyAccessibleAttributeChanged(AccessibleAttribute.VALUE_STRING);
                RangeSlider.this.requestLayout();
            }
        }

        /** Stops at the other handle. */
        private void move(int target) {
            int allowed = this == low ? Math.min(target, high.value) : Math.max(target, low.value);
            if (allowed != value) {
                setValue(allowed);
                onMoved.accept(allowed);
            }
        }

        /** Moves to the closest step in this direction first if the value is between two steps. */
        private void increase(int steps) {
            if (value < max) {
                move(Math.clamp(min + (long) (Math.floorDiv(value - min, step) + steps) * step, min, max));
            }
        }

        private void decrease(int steps) {
            if (value > min) {
                move(Math.clamp(min + (long) (Math.ceilDiv(value - min, step) - steps) * step, min, max));
            }
        }

        private void press(KeyEvent event) {
            if (event.isShortcutDown() || event.isAltDown()) {
                return;
            }
            switch (event.getCode()) {
                case LEFT, KP_LEFT, DOWN, KP_DOWN -> decrease(1);
                case RIGHT, KP_RIGHT, UP, KP_UP -> increase(1);
                case PAGE_DOWN -> decrease(PAGE_STEPS);
                case PAGE_UP -> increase(PAGE_STEPS);
                case HOME -> decrease((max - min) / step + 1);
                case END -> increase((max - min) / step + 1);
                default -> {
                    return;
                }
            }
            // Otherwise the page would scroll, or the focus would move.
            event.consume();
        }

        @Override
        public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
            return switch (attribute) {
                case VALUE -> (double) value;
                case VALUE_STRING -> format.apply(value);
                case MIN_VALUE -> (double) min;
                case MAX_VALUE -> (double) max;
                case ORIENTATION -> Orientation.HORIZONTAL;
                default -> super.queryAccessibleAttribute(attribute, parameters);
            };
        }

        @Override
        public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
            switch (action) {
                case INCREMENT -> increase(1);
                case DECREMENT -> decrease(1);
                case BLOCK_INCREMENT -> increase(PAGE_STEPS);
                case BLOCK_DECREMENT -> decrease(PAGE_STEPS);
                case SET_VALUE -> {
                    if (parameters.length > 0 && parameters[0] instanceof Number number) {
                        double steps = (Math.clamp(number.doubleValue(), min, max) - min) / step;
                        move(min + (int) Math.round(steps) * step);
                    }
                }
                default -> super.executeAccessibleAction(action, parameters);
            }
        }

    }

}
