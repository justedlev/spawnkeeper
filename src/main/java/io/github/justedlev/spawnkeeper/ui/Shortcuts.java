package io.github.justedlev.spawnkeeper.ui;

import io.vavr.control.Try;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCombination;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * The keyboard shortcuts of the menu items that have an ID. The layout defines the default ones, and only the
 * differences from them are saved, as key combinations by item ID. An empty text means no shortcut.
 */
final class Shortcuts {

    /** Text fields handle these keys themselves, so other ones would only work in a part of the application. */
    private static final Set<String> FIXED = Set.of("undo", "redo", "cut", "copy", "paste", "selectAll");

    private final Map<String, MenuItem> items = new LinkedHashMap<>();
    private final Map<String, KeyCombination> defaults = new HashMap<>();
    private final Map<String, String> custom;

    Shortcuts(Collection<? extends MenuItem> menu, Map<String, String> saved) {
        custom = new TreeMap<>(saved);
        collect(menu);
        apply();
    }

    static boolean isFixed(String id) {
        return FIXED.contains(id);
    }

    /** The changed shortcuts, in the form in which they are saved. */
    Map<String, String> custom() {
        return Map.copyOf(custom);
    }

    /**
     * Changes a shortcut, or removes it if the combination is null.
     *
     * @return the item that already uses the combination, in which case nothing changes
     */
    Optional<MenuItem> assign(String id, KeyCombination combination) {
        if (combination != null) {
            Optional<MenuItem> user = items.values().stream()
                    .filter(item -> !item.getId().equals(id) && combination.equals(item.getAccelerator()))
                    .findFirst();
            if (user.isPresent()) {
                return user;
            }
        }
        KeyCombination standard = defaults.get(id);
        if (combination == null ? standard == null : combination.equals(standard)) {
            custom.remove(id);
        } else {
            custom.put(id, combination == null ? "" : combination.getName());
        }
        apply();
        return Optional.empty();
    }

    void reset() {
        custom.clear();
        apply();
    }

    private void collect(Collection<? extends MenuItem> menu) {
        for (MenuItem item : menu) {
            if (item instanceof Menu submenu) {
                collect(submenu.getItems());
            } else if (item.getId() != null) {
                items.put(item.getId(), item);
                defaults.put(item.getId(), item.getAccelerator());
            }
        }
    }

    /** Fixed shortcuts come first, then changed ones, so a new default never takes over a key the user chose. */
    private void apply() {
        Map<String, KeyCombination> result = new HashMap<>();
        Set<KeyCombination> taken = new HashSet<>();
        for (String id : items.keySet()) {
            if (isFixed(id)) {
                put(result, taken, id, defaults.get(id));
            }
        }
        custom.forEach((id, name) -> {
            if (items.containsKey(id) && !isFixed(id)) {
                if (name.isEmpty()) {
                    result.put(id, null);
                } else {
                    parse(name).ifPresent(combination -> put(result, taken, id, combination));
                }
            }
        });
        for (String id : items.keySet()) {
            if (!result.containsKey(id)) {
                put(result, taken, id, defaults.get(id));
            }
        }
        items.forEach((id, item) -> item.setAccelerator(result.get(id)));
    }

    private static void put(Map<String, KeyCombination> result, Set<KeyCombination> taken, String id,
                            KeyCombination combination) {
        if (combination != null && taken.add(combination)) {
            result.put(id, combination);
        }
    }

    /** The saved file can be edited by hand, so a combination may be wrong. */
    private static Optional<KeyCombination> parse(String name) {
        return Try.of(() -> KeyCombination.valueOf(name))
                .map(Optional::of)
                .recover(IllegalArgumentException.class, e -> Optional.empty())
                .get();
    }

}
