package io.github.justedlev.spawnkeeper.ui;

import io.github.justedlev.spawnkeeper.mods.catalog.ModProject;
import io.github.justedlev.spawnkeeper.mods.catalog.ModTarget;
import io.github.justedlev.spawnkeeper.mods.catalog.ServerMods.Overview;
import io.github.justedlev.spawnkeeper.mods.local.Loader;
import io.github.palexdev.materialfx.controls.MFXButton;
import io.github.palexdev.materialfx.controls.MFXTextField;
import io.github.palexdev.materialfx.enums.FloatMode;
import javafx.event.ActionEvent;
import javafx.event.Event;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SelectionMode;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

/** Finds mods for a server. The result is what the user wants to install. */
final class ModSearchDialog extends Dialog<List<ModProject>> {

    private final UiContext context;
    private final Texts texts;
    private final Overview overview;
    private final Set<String> installed;
    private final MFXTextField query = new MFXTextField();
    private final MFXButton search = new MFXButton();
    private final ListView<ModProject> results = new ListView<>();
    private final Label status = new Label();
    private Future<?> work;

    ModSearchDialog(UiContext context, Overview overview) {
        this.context = context;
        this.texts = context.texts();
        this.overview = overview;
        installed = overview.mods().stream()
                .filter(mod -> mod.isKnown())
                .map(mod -> mod.version().projectId())
                .collect(Collectors.toSet());
        ButtonType install = new ButtonType(texts.get("catalog.search.choose"), ButtonBar.ButtonData.OK_DONE);
        setTitle(texts.get("catalog.add"));
        setHeaderText(null);
        setResizable(true);
        getDialogPane().setContent(content());
        getDialogPane().getButtonTypes().setAll(install,
                new ButtonType(texts.get("action.cancel"), ButtonBar.ButtonData.CANCEL_CLOSE));
        context.dialogs().style(this);
        Node button = getDialogPane().lookupButton(install);
        button.getStyleClass().add("primary");
        button.setDisable(true);
        results.getSelectionModel().getSelectedItems().addListener(
                (javafx.collections.ListChangeListener<ModProject>) change -> button.setDisable(selected().isEmpty()));
        setResultConverter(type -> type == install ? selected() : null);
        setOnHidden(event -> work.cancel(true));
        setOnShown(event -> query.requestFocus());
        search();
    }

    private List<ModProject> selected() {
        return results.getSelectionModel().getSelectedItems().stream()
                .filter(project -> project != null && !installed.contains(project.id()))
                .toList();
    }

    private Node content() {
        query.setFloatMode(FloatMode.DISABLED);
        query.setPromptText(texts.get("catalog.search.prompt"));
        query.setMaxWidth(Double.MAX_VALUE);
        // Enter searches here. Without the filter, it would also press the default button of the dialog.
        query.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                search();
                event.consume();
            }
        });
        search.setText(texts.get("catalog.search"));
        search.setMinWidth(MFXButton.USE_PREF_SIZE);
        search.addEventHandler(ActionEvent.ACTION, event -> search());
        search.addEventHandler(KeyEvent.KEY_PRESSED, Event::consume);
        HBox.setHgrow(query, Priority.ALWAYS);
        results.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        results.setPlaceholder(new Label());
        results.setCellFactory(list -> new ProjectCell());
        results.setPrefSize(620, 380);
        VBox.setVgrow(results, Priority.ALWAYS);
        status.setWrapText(true);
        status.setMinHeight(Label.USE_PREF_SIZE);
        status.getStyleClass().add("muted");
        Label hint = new Label(hint(overview.target()));
        hint.setWrapText(true);
        hint.setMinHeight(Label.USE_PREF_SIZE);
        hint.setPrefWidth(620);
        hint.getStyleClass().add("muted");
        return new VBox(10, new HBox(8, query, search), hint, results, status);
    }

    private String hint(ModTarget target) {
        return target.loader() == Loader.QUILT ? texts.get("catalog.search.hint.quilt", target.gameVersion())
                : texts.get("catalog.search.hint", target.loader().title(), target.gameVersion());
    }

    private void search() {
        if (work != null) {
            work.cancel(true);
        }
        status.setText(texts.get("catalog.search.running"));
        String text = query.getText();
        Future<?>[] started = new Future<?>[1];
        started[0] = context.background().run(() -> context.mods().catalog().search(overview.target(), text), found -> {
            // An earlier search may end later.
            if (work == started[0]) {
                results.getItems().setAll(found);
                results.scrollTo(0);
                status.setText(found.isEmpty() ? texts.get("catalog.search.none") : "");
            }
        }, error -> {
            if (work == started[0]) {
                status.setText(texts.describe(error));
            }
        });
        work = started[0];
    }

    private final class ProjectCell extends ListCell<ModProject> {

        private final Label title = new Label();
        private final Label mark = new Label(texts.get("catalog.search.installed"));
        private final Label author = new Label();
        private final Label description = new Label();
        private final VBox content = new VBox(2, new HBox(8, title, author, mark), description);

        private ProjectCell() {
            title.getStyleClass().add("section");
            author.getStyleClass().add("caption");
            mark.getStyleClass().addAll("caption", "running");
            description.getStyleClass().add("muted");
            ((HBox) content.getChildren().get(0)).setAlignment(Pos.BASELINE_LEFT);
            setPrefWidth(0);
        }

        @Override
        protected void updateItem(ModProject project, boolean empty) {
            super.updateItem(project, empty);
            setGraphic(empty ? null : content);
            if (!empty) {
                title.setText(project.title());
                author.setText(texts.get("catalog.search.by", project.author(), project.downloads()));
                description.setText(project.description());
                mark.setVisible(installed.contains(project.id()));
            }
        }

    }

}
