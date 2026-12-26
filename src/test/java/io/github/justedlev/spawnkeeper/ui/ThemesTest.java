package io.github.justedlev.spawnkeeper.ui;

import io.github.justedlev.spawnkeeper.model.Theme;
import javafx.application.ColorScheme;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.HeaderBar;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(JavaFxExtension.class)
@Timeout(60)
class ThemesTest {

    private static final Pattern VARIABLE = Pattern.compile("(-(?:sk|fx)-[a-z-]+):\\s*([^;]+);");
    /** A color as a number, a function, or a common name. Names of variables contain a hyphen before the word. */
    private static final Pattern FIXED_COLOR = Pattern.compile(
            "#[0-9a-fA-F]{3,8}\\b|\\b(?:rgba?|hsba?)\\(|(?<![-\\w])(?:white|black|gr[ae]y|red|green|blue|yellow)\\b");

    /** What is written on what. Buttons use the same text on each of their colors. */
    private static final Map<String, List<String>> TEXTS = Map.ofEntries(
            Map.entry("-sk-text", List.of("-fx-background", "-sk-sidebar", "-sk-surface", "-sk-raised", "-sk-hover",
                    "-sk-field", "-sk-console", "-sk-match", "-fx-accent")),
            Map.entry("-sk-muted", List.of("-fx-background", "-sk-sidebar", "-sk-surface", "-sk-raised", "-sk-hover",
                    "-sk-field", "-sk-console", "-sk-match")),
            // A line of the console is on -sk-raised while it is selected, and on -sk-surface under the mouse.
            Map.entry("-sk-info", List.of("-sk-surface", "-sk-raised", "-sk-console", "-sk-match")),
            Map.entry("-sk-debug", List.of("-sk-surface", "-sk-raised", "-sk-console", "-sk-match")),
            Map.entry("-sk-prompt", List.of("-sk-field")),
            Map.entry("-sk-grass", List.of("-fx-background", "-sk-sidebar", "-sk-surface", "-sk-raised", "-sk-console",
                    "-sk-match", "-sk-running-back")),
            Map.entry("-sk-warning", List.of("-fx-background", "-sk-surface", "-sk-raised", "-sk-console",
                    "-sk-match", "-sk-warning-back")),
            // The option that deletes a server is on -sk-hover while it is selected in a menu.
            Map.entry("-sk-danger", List.of("-fx-background", "-sk-surface", "-sk-raised", "-sk-hover",
                    "-sk-console", "-sk-match", "-sk-danger-back")),
            Map.entry("-sk-notice-text", List.of("-sk-warning-back")),
            Map.entry("-sk-button-text", List.of("-sk-button", "-sk-primary", "-sk-danger-button")));

    @Test
    void followsSystemOnlyIfChosen() throws Exception {
        TestWindow.onInterface(() -> {
            ObjectProperty<ColorScheme> system = new SimpleObjectProperty<>(ColorScheme.LIGHT);
            List<Theme> saved = new ArrayList<>();
            Stage stage = new Stage();
            // JavaFX loads its standard stylesheet, which paints the background, together with the first control.
            stage.setScene(new Scene(new StackPane(new Label()), 100, 100));
            try (Themes themes = new Themes(Theme.DARK, system, saved::add)) {
                themes.apply(stage);
                assertScheme(ColorScheme.DARK, stage);
                stage.show();

                themes.choose(Theme.SYSTEM);
                assertScheme(ColorScheme.LIGHT, stage);
                system.set(ColorScheme.DARK);
                assertScheme(ColorScheme.DARK, stage);

                themes.choose(Theme.LIGHT);
                assertScheme(ColorScheme.LIGHT, stage);
                system.set(ColorScheme.LIGHT);
                system.set(ColorScheme.DARK);
                assertScheme(ColorScheme.LIGHT, stage);

                assertEquals(List.of(Theme.SYSTEM, Theme.LIGHT), saved);
                themes.choose(Theme.SYSTEM);
                themes.close();
                system.set(ColorScheme.LIGHT);
                assertScheme(ColorScheme.DARK, stage);
            } finally {
                stage.hide();
            }
            return null;
        });
    }

    private static void assertScheme(ColorScheme expected, Stage stage) {
        Region content = (Region) stage.getScene().getRoot();
        assertEquals(1, content.getStylesheets().size());
        assertEquals(expected, HeaderBar.getSystemColorScheme(stage));
        content.applyCss();
        Color background = (Color) content.getBackground().getFills().getLast().getFill();
        assertEquals(expected == ColorScheme.DARK, background.getBrightness() < 0.5, "The background is " + background);
    }

    @Test
    void colorsAreOnlyInThemes() throws Exception {
        String style = read("style.css");
        assertEquals(List.of(), FIXED_COLOR.matcher(style).results().map(MatchResult::group).toList());

        Map<String, String> dark = variables("theme-dark.css");
        assertEquals(dark.keySet(), variables("theme-light.css").keySet());
        List<String> unknown = Pattern.compile("-sk-[a-z-]+").matcher(style).results().map(MatchResult::group)
                .distinct().filter(name -> !dark.containsKey(name)).toList();
        assertEquals(List.of(), unknown);
    }

    /**
     * The limits are from WCAG 2.2, level AA: 4.5 for text, and 3 for graphics. It has none for disabled controls.
     *
     * <p>The dark theme is slightly below for selected text. It keeps the look of the versions without themes.
     */
    @ParameterizedTest
    @CsvSource({"theme-dark.css, 3.7", "theme-light.css, 4.5"})
    void textsAndLinesHaveEnoughContrast(String theme, double textLimit) throws Exception {
        Map<String, String> variables = variables(theme);
        List<String> weak = Stream.concat(
                TEXTS.entrySet().stream().flatMap(text -> text.getValue().stream()
                        .flatMap(back -> check(variables, text.getKey(), back, textLimit))),
                Stream.of("-sk-first-line", "-sk-second-line", "-sk-muted")
                        .flatMap(line -> check(variables, line, "-sk-surface", 3))).toList();
        assertEquals(List.of(), weak);
    }

    /** Otherwise nobody sees that a button stands above its base. */
    @ParameterizedTest
    @ValueSource(strings = {"theme-dark.css", "theme-light.css"})
    void baseOfButtonsIsVisible(String theme) throws Exception {
        Map<String, String> variables = variables(theme);
        assertEquals(List.of(), Stream.of("-fx-background", "-sk-sidebar", "-sk-surface", "-sk-console")
                .flatMap(area -> check(variables, "-sk-button-base", area, 3)).toList());
    }

    private static Stream<String> check(Map<String, String> variables, String front, String back, double limit) {
        double contrast = contrast(Color.web(variables.get(front)), Color.web(variables.get(back)));
        return contrast >= limit ? Stream.empty() : Stream.of("%s on %s: %.2f".formatted(front, back, contrast));
    }

    private static double contrast(Color first, Color second) {
        double a = luminance(first) + 0.05;
        double b = luminance(second) + 0.05;
        return Math.max(a, b) / Math.min(a, b);
    }

    private static double luminance(Color color) {
        return 0.2126 * linear(color.getRed()) + 0.7152 * linear(color.getGreen()) + 0.0722 * linear(color.getBlue());
    }

    private static double linear(double value) {
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    /** The value of a variable, as {@link Color#toString} writes it. */
    static String color(Theme theme, String variable) {
        try {
            String file = theme == Theme.DARK ? "theme-dark.css" : "theme-light.css";
            return Color.web(variables(file).get(variable)).toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, String> variables(String theme) throws IOException {
        return VARIABLE.matcher(read(theme)).results()
                .collect(Collectors.toMap(match -> match.group(1), match -> match.group(2)));
    }

    /** Without the comments. */
    private static String read(String name) throws IOException {
        try (InputStream file = Themes.class.getResourceAsStream("/gui/" + name)) {
            return new String(file.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", "");
        }
    }

}
