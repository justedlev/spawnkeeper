package io.github.justedlev.spawnkeeper.ui;

import io.github.justedlev.spawnkeeper.server.UsageHistory;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.function.DoubleFunction;
import java.util.function.DoubleUnaryOperator;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * A line chart of the last minutes. JavaFX has charts of its own, but they create several objects for each value and
 * are too slow for an hour of measurements every second.
 */
public class UsageChart extends Region {

    /** Space for the labels of the times. */
    private static final double BOTTOM = 18;
    /** Pixels between two positions of a line. */
    private static final int STEP = 2;
    private static final double GAP = 6;

    private final List<Line> grid = List.of(line("chart-grid"), line("chart-grid"), line("chart-grid"));
    private final List<Label> values = List.of(caption(), caption(), caption());
    private final Label start = caption();
    private final Label end = caption();
    private final Label none = caption();
    private final Line limitLine = line("chart-limit");
    private final Label limitLabel = caption();
    private final Line cursor = line("chart-cursor");
    private final Label tip = new Label();
    private final List<Path> paths = new ArrayList<>();

    private Texts texts;
    private List<Series> series = List.of();
    private DoubleFunction<String> format;
    private DoubleFunction<String> tick;
    private DoubleUnaryOperator round;
    private double smallestTop;

    private List<UsageHistory.Point> points = List.of();
    private OptionalDouble limit = OptionalDouble.empty();
    private long now;
    /** The drawn positions of every series. */
    private List<List<ChartLines.Position>> drawn = List.of();
    private double left;
    private double mouse = Double.NaN;

    /**
     * One line of the chart.
     *
     * @param prefix stands before the value below the mouse, to tell several lines apart
     * @param value  returns the value of a measurement, or empty if it is unknown
     */
    record Series(String prefix, Function<UsageHistory.Point, OptionalDouble> value) {
    }

    public UsageChart() {
        getStyleClass().add("usage-chart");
        tip.getStyleClass().add("chart-tip");
        none.setWrapText(true);
        getChildren().addAll(grid);
        getChildren().addAll(values);
        getChildren().addAll(start, end, limitLine, limitLabel, none, cursor, tip);
        getChildren().forEach(node -> node.setManaged(false));
        // Otherwise the spaces between the lines would not react to the mouse.
        setPickOnBounds(true);
        setOnMouseMoved(event -> {
            mouse = event.getX();
            layoutCursor();
        });
        setOnMouseExited(event -> {
            mouse = Double.NaN;
            layoutCursor();
        });
    }

    /**
     * Sets what the chart shows. Called once.
     *
     * @param format      formats a value below the mouse
     * @param tick        formats a value of the axis
     * @param round       rounds up the highest value to the end of the axis
     * @param smallestTop the end of the axis while all values are small, so that noise does not look important
     */
    void configure(Texts texts, DoubleFunction<String> format, DoubleFunction<String> tick, DoubleUnaryOperator round,
                   double smallestTop, Series... series) {
        this.texts = texts;
        this.format = format;
        this.tick = tick;
        this.round = round;
        this.smallestTop = smallestTop;
        this.series = List.of(series);
        end.setText(texts.get("chart.now"));
        none.setText(texts.get("chart.none"));
        for (int i = 0; i < series.length; i++) {
            Path path = new Path();
            path.getStyleClass().addAll("chart-line", "series-" + i);
            path.setManaged(false);
            path.setMouseTransparent(true);
            paths.add(path);
        }
        getChildren().addAll(getChildren().indexOf(cursor), paths);
    }

    /** @param limit a value to mark with a line, such as the maximum memory */
    void show(List<UsageHistory.Point> newPoints, long newNow, OptionalDouble newLimit) {
        points = newPoints;
        now = newNow;
        limit = newLimit;
        requestLayout();
    }

    /** The number of separate lines, for tests. */
    int lineCount() {
        return (int) paths.stream()
                .flatMap(path -> path.getElements().stream())
                .filter(MoveTo.class::isInstance)
                .count();
    }

    @Override
    protected void layoutChildren() {
        if (texts == null || getWidth() <= 0) {
            return;
        }
        double height = getHeight() - BOTTOM;
        int minutes = ChartLines.minutes(points, now);
        long range = Duration.ofMinutes(minutes).toNanos();
        long step = Math.max(1, (long) (range / Math.max(1, getWidth()) * STEP));
        List<List<List<ChartLines.Position>>> lines = series.stream()
                .map(one -> ChartLines.of(points, one.value(), now - range, step))
                .toList();
        drawn = lines.stream().map(line -> line.stream().flatMap(List::stream).toList()).toList();
        boolean empty = drawn.stream().allMatch(List::isEmpty);

        double highest = Math.max(limit.orElse(0),
                drawn.stream().flatMap(List::stream).mapToDouble(ChartLines.Position::value).max().orElse(0));
        double top = round.applyAsDouble(Math.max(smallestTop, highest));

        for (int i = 0; i < values.size(); i++) {
            values.get(i).setText(tick.apply(top * i / 2));
            values.get(i).autosize();
        }
        left = values.stream().mapToDouble(Label::getWidth).max().orElse(0) + GAP;
        // The labels are centered on their lines, so the highest one needs half of its height above.
        double margin = values.getFirst().getHeight() / 2;
        for (int i = 0; i < values.size(); i++) {
            double y = y(top * i / 2, top, margin, height);
            values.get(i).relocate(left - GAP - values.get(i).getWidth(), y - margin);
            place(grid.get(i), left, y, getWidth(), y);
        }
        start.setText(texts.get("chart.minutes-ago", minutes));
        start.autosize();
        start.relocate(left, getHeight() - start.getHeight());
        end.autosize();
        end.relocate(getWidth() - end.getWidth(), getHeight() - end.getHeight());

        limitLine.setVisible(limit.isPresent());
        limitLabel.setVisible(limit.isPresent());
        limit.ifPresent(value -> {
            double y = y(value, top, margin, height);
            place(limitLine, left, y, getWidth(), y);
            limitLabel.setText(texts.get("chart.limit", format.apply(value)));
            limitLabel.autosize();
            limitLabel.relocate(getWidth() - limitLabel.getWidth(), y + 2);
        });

        for (int i = 0; i < paths.size(); i++) {
            Path path = paths.get(i);
            path.getElements().clear();
            for (List<ChartLines.Position> line : lines.get(i)) {
                ChartLines.Position first = line.getFirst();
                path.getElements().add(new MoveTo(x(first, range), y(first.value(), top, margin, height)));
                // The first one is repeated, so a single value is visible as a dot.
                line.forEach(position -> path.getElements().add(
                        new LineTo(x(position, range), y(position.value(), top, margin, height))));
            }
        }

        none.setVisible(empty);
        double noneWidth = Math.min(none.prefWidth(-1), getWidth() - left - 2 * GAP);
        double noneHeight = none.prefHeight(noneWidth);
        none.resizeRelocate(left + (getWidth() - left - noneWidth) / 2, margin + (height - margin) / 4 - noneHeight / 2,
                noneWidth, noneHeight);
        layoutCursor();
    }

    private void layoutCursor() {
        long range = Duration.ofMinutes(ChartLines.minutes(points, now)).toNanos();
        ChartLines.Position nearest = Double.isNaN(mouse) ? null : drawn.stream()
                .flatMap(List::stream)
                .min((a, b) -> Double.compare(Math.abs(x(a, range) - mouse), Math.abs(x(b, range) - mouse)))
                .orElse(null);
        cursor.setVisible(nearest != null);
        tip.setVisible(nearest != null);
        if (nearest == null) {
            return;
        }
        double x = x(nearest, range);
        place(cursor, x, 0, x, getHeight() - BOTTOM);
        long seconds = Math.max(0, (now - nearest.nanos()) / 1_000_000_000);
        String shown = IntStream.range(0, series.size())
                .mapToObj(i -> series.get(i).prefix() + drawn.get(i).stream()
                        .filter(position -> position.nanos() == nearest.nanos())
                        .findFirst()
                        .map(position -> format.apply(position.value()))
                        .orElse("\u2013"))
                .collect(Collectors.joining("   "));
        tip.setText(shown + "\n" + texts.get("chart.ago", String.format("%d:%02d", seconds / 60, seconds % 60)));
        tip.autosize();
        // On the other side of the line where there is more space.
        tip.relocate(x + GAP + tip.getWidth() <= getWidth() ? x + GAP : Math.max(0, x - GAP - tip.getWidth()), 0);
    }

    private double x(ChartLines.Position position, long range) {
        return getWidth() - (double) (now - position.nanos()) / range * (getWidth() - left);
    }

    private static double y(double value, double top, double margin, double height) {
        return height - value / top * (height - margin);
    }

    /** Lines of one pixel are only sharp in the middle of a pixel. */
    private static void place(Line line, double startX, double startY, double endX, double endY) {
        line.setStartX(Math.floor(startX) + 0.5);
        line.setStartY(Math.floor(startY) + 0.5);
        line.setEndX(Math.floor(endX) + 0.5);
        line.setEndY(Math.floor(endY) + 0.5);
    }

    private static Line line(String style) {
        Line line = new Line();
        line.getStyleClass().add(style);
        return mouseTransparent(line);
    }

    private static Label caption() {
        Label label = new Label();
        label.getStyleClass().add("caption");
        return mouseTransparent(label);
    }

    private static <T extends Node> T mouseTransparent(T node) {
        node.setMouseTransparent(true);
        return node;
    }

}
