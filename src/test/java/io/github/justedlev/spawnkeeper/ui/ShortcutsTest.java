package io.github.justedlev.spawnkeeper.ui;

import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCombination;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class ShortcutsTest {

    private final MenuItem create = item("create", "Shortcut+N");
    private final MenuItem start = item("start", null);
    private final MenuItem copy = item("copy", "Shortcut+C");
    private final List<MenuItem> menu = List.of(new Menu("File", null, create, start), new Menu("Edit", null, copy));

    @Test
    void changesAndRestoresShortcuts() {
        Shortcuts shortcuts = new Shortcuts(menu, Map.of());
        assertTrue(shortcuts.assign("start", keys("Shortcut+Shift+R")).isEmpty());
        assertTrue(shortcuts.assign("create", null).isEmpty());
        assertEquals(keys("Shortcut+Shift+R"), start.getAccelerator());
        assertNull(create.getAccelerator());

        MenuItem reloaded = item("start", null);
        MenuItem removed = item("create", "Shortcut+N");
        new Shortcuts(List.of(reloaded, removed), shortcuts.custom());
        assertEquals(keys("Shortcut+Shift+R"), reloaded.getAccelerator());
        assertNull(removed.getAccelerator());

        shortcuts.reset();
        assertEquals(Map.of(), shortcuts.custom());
        assertEquals(keys("Shortcut+N"), create.getAccelerator());
        assertNull(start.getAccelerator());
    }

    @Test
    void savesOnlyDifferencesFromDefaults() {
        Shortcuts shortcuts = new Shortcuts(menu, Map.of());
        shortcuts.assign("create", keys("F5"));
        assertEquals(Map.of("create", "F5"), shortcuts.custom());
        shortcuts.assign("create", keys("Shortcut+N"));
        assertEquals(Map.of(), shortcuts.custom());
    }

    @Test
    void refusesUsedCombination() {
        Shortcuts shortcuts = new Shortcuts(menu, Map.of());
        assertSame(create, shortcuts.assign("start", keys("Shortcut+N")).orElseThrow());
        assertSame(copy, shortcuts.assign("start", keys("Shortcut+C")).orElseThrow());
        assertNull(start.getAccelerator());
        assertEquals(Map.of(), shortcuts.custom());
    }

    @Test
    void survivesUnusableSavedShortcuts() {
        new Shortcuts(menu, Map.of("create", "Nonsense+Nonsense", "copy", "F5", "start", "Shortcut+C", "gone", "F6"));
        assertEquals(keys("Shortcut+N"), create.getAccelerator());
        assertEquals(keys("Shortcut+C"), copy.getAccelerator());
        assertNull(start.getAccelerator());
    }

    @Test
    void savedShortcutWinsOverDefault() {
        new Shortcuts(menu, Map.of("start", "Shortcut+N"));
        assertEquals(keys("Shortcut+N"), start.getAccelerator());
        assertNull(create.getAccelerator());
    }

    @Test
    void everyActionHasDescription() throws IOException {
        String layout;
        try (var input = getClass().getResourceAsStream("/gui/main.fxml")) {
            layout = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        List<String> ids = Pattern.compile("<MenuItem [^>]*?\\bid=\"(\\w+)\" text|<Tab fx:id=\"(\\w+)\"").matcher(layout)
                .results()
                .map(match -> match.group(1) == null ? match.group(2) : match.group(1))
                .toList();
        assertEquals(Pattern.compile("<(MenuItem|Tab) ").matcher(layout).results().count(), ids.size());
        var texts = new Texts("en").bundle();
        ids.forEach(id -> assertTrue(texts.containsKey("shortcut." + id), id));
    }

    private static MenuItem item(String id, String shortcut) {
        MenuItem item = new MenuItem(id);
        item.setId(id);
        item.setAccelerator(shortcut == null ? null : keys(shortcut));
        return item;
    }

    private static KeyCombination keys(String name) {
        return KeyCombination.valueOf(name);
    }

}
