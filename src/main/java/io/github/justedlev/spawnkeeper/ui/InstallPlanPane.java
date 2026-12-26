package io.github.justedlev.spawnkeeper.ui;

import io.github.justedlev.spawnkeeper.mods.catalog.InstallPlan;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;

import java.util.stream.Collectors;

/** Shows what an installation will change, so the user can check it first. */
final class InstallPlanPane extends VBox {

    InstallPlanPane(Texts texts, InstallPlan plan) {
        super(12);
        VBox rows = new VBox(10);
        for (InstallPlan.Change change : plan.changes()) {
            String replaced = change.replaced().stream()
                    .map(mod -> mod.entry().fileName())
                    .collect(Collectors.joining(", "));
            Label title = new Label(change.title() + "  " + change.version().number());
            title.getStyleClass().add("section");
            Label details = new Label(!replaced.isEmpty() ? texts.get("catalog.confirm.replaces", replaced)
                    : texts.get(change.dependency() ? "catalog.confirm.dependency" : "catalog.confirm.new"));
            details.getStyleClass().add("caption");
            rows.getChildren().add(new VBox(title, details));
        }
        ScrollPane scroll = new ScrollPane(rows);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportWidth(520);
        scroll.setPrefViewportHeight(Math.min(340, 48 * plan.changes().size()));
        scroll.getStyleClass().add("plain-scroll");
        getChildren().add(scroll);
        for (InstallPlan.Notice notice : plan.notices()) {
            getChildren().add(wrapped(texts.get(notice.key(), notice.arguments().toArray()), "notice"));
        }
        getChildren().add(wrapped(texts.get("catalog.confirm.hint",
                String.format("%.1f", plan.size() / (1024.0 * 1024.0))), "muted"));
    }

    static Label wrapped(String text, String style) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setPrefWidth(520);
        label.setMinHeight(USE_PREF_SIZE);
        label.getStyleClass().add(style);
        return label;
    }

}
