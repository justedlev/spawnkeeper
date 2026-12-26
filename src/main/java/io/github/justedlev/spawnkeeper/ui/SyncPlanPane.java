package io.github.justedlev.spawnkeeper.ui;

import io.github.justedlev.spawnkeeper.mods.catalog.ClientSync.Item;
import io.github.justedlev.spawnkeeper.mods.catalog.ClientSync.Plan;
import io.github.justedlev.spawnkeeper.mods.catalog.ClientSync.State;
import io.github.justedlev.spawnkeeper.mods.catalog.InstallPlan;
import io.github.justedlev.spawnkeeper.mods.catalog.InstalledMod;
import io.github.justedlev.spawnkeeper.mods.catalog.ModSide.ClientNeed;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Shows what a client needs, and lets the user choose what to add and what to replace. */
final class SyncPlanPane extends VBox {

    private final Texts texts;
    private final Plan plan;
    private final Map<Item, CheckBox> boxes = new LinkedHashMap<>();
    private final BooleanProperty empty = new SimpleBooleanProperty(true);

    SyncPlanPane(Texts texts, Plan plan) {
        super(12);
        this.texts = texts;
        this.plan = plan;
        VBox rows = new VBox(8);
        rows.getStyleClass().add("rows");
        for (ClientNeed need : List.of(ClientNeed.REQUIRED, ClientNeed.OPTIONAL, ClientNeed.UNKNOWN)) {
            List<Item> items = plan.items().stream()
                    .filter(item -> item.need() == need && item.state() != State.PRESENT)
                    .toList();
            if (!items.isEmpty()) {
                rows.getChildren().add(InstallPlanPane.wrapped(texts.get("catalog.sync." + need), "section"));
                items.forEach(item -> rows.getChildren().add(row(item)));
            }
        }
        addNames(rows, "catalog.sync.present", plan.items().stream()
                .filter(item -> item.state() == State.PRESENT)
                .map(Item::title)
                .toList());
        addNames(rows, "catalog.sync.server-only", plan.serverOnly());
        update();

        ScrollPane scroll = new ScrollPane(rows);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportWidth(540);
        scroll.setPrefViewportHeight(Math.min(340, 60 + 48 * boxes.size()));
        scroll.getStyleClass().add("plain-scroll");
        getChildren().addAll(InstallPlanPane.wrapped(texts.get("catalog.sync.folder", plan.folder()), "muted"), scroll);
        for (InstallPlan.Notice notice : plan.notices()) {
            getChildren().add(InstallPlanPane.wrapped(texts.get(notice.key(), notice.arguments().toArray()), "notice"));
        }
        getChildren().add(InstallPlanPane.wrapped(texts.get("catalog.sync.hint", plan.target().loader().title(),
                plan.target().gameVersion()), "muted"));
    }

    /** Whether nothing is chosen. */
    BooleanProperty emptyProperty() {
        return empty;
    }

    List<Item> chosen() {
        return boxes.entrySet().stream().filter(entry -> entry.getValue().isSelected()).map(Map.Entry::getKey).toList();
    }

    private VBox row(Item item) {
        String version = item.version() == null ? "" : "  " + item.version().number();
        CheckBox box = new CheckBox(item.title() + version);
        box.setMnemonicParsing(false);
        // The files of the user are only replaced if they choose it themselves.
        box.setSelected(item.need() == ClientNeed.REQUIRED && item.state() == State.NEW);
        box.setOnAction(event -> {
            if (box.isSelected()) {
                chooseRequired(item);
            }
            update();
        });
        boxes.put(item, box);
        Label details = InstallPlanPane.wrapped(item.state() == State.CONFLICT ? texts.get("catalog.sync.conflict",
                item.replaced().stream().map(SyncPlanPane::describe).collect(Collectors.joining(", ")))
                : texts.get(item.source() == null ? "catalog.sync.download" : "catalog.sync.copy"), "caption");
        if (item.state() == State.CONFLICT) {
            details.getStyleClass().add("starting");
        }
        return new VBox(2, box, details);
    }

    private static String describe(InstalledMod mod) {
        return mod.entry().fileName();
    }

    private void chooseRequired(Item item) {
        for (Item other : plan.items()) {
            CheckBox box = boxes.get(other);
            if (item.requires().contains(other.key()) && other.state() == State.NEW && !box.isSelected()) {
                box.setSelected(true);
                chooseRequired(other);
            }
        }
    }

    private void update() {
        empty.set(chosen().isEmpty());
    }

    private void addNames(VBox rows, String key, List<String> names) {
        if (!names.isEmpty()) {
            rows.getChildren().addAll(InstallPlanPane.wrapped(texts.get(key), "section"),
                    InstallPlanPane.wrapped(String.join(", ", names), "muted"));
        }
    }

}
