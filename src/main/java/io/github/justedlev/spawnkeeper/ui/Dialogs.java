package io.github.justedlev.spawnkeeper.ui;

import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public final class Dialogs {

    @Getter
    private final Window owner;
    private final Texts texts;
    private final Themes themes;
    private boolean showingError;

    public void error(String message) {
        showingError = true;
        try {
            alert(Alert.AlertType.ERROR, texts.get("error.title"), message, close()).showAndWait();
        } finally {
            showingError = false;
        }
    }

    public boolean isShowingError() {
        return showingError;
    }

    public void error(Throwable error) {
        error(texts.describe(error));
    }

    public void info(String message) {
        alert(Alert.AlertType.INFORMATION, "Spawnkeeper", message, close()).showAndWait();
    }

    /** Asks what to do with unsaved changes. Closing the dialog keeps them. */
    UnsavedChanges.Choice askToSave(String message) {
        ButtonType save = new ButtonType(texts.get("action.save"), ButtonBar.ButtonData.OK_DONE);
        ButtonType discard = new ButtonType(texts.get("unsaved.discard"), ButtonBar.ButtonData.NO);
        ButtonType stay = new ButtonType(texts.get("unsaved.stay"), ButtonBar.ButtonData.CANCEL_CLOSE);
        ButtonType answer = alert(Alert.AlertType.CONFIRMATION, "Spawnkeeper", message, save, discard, stay)
                .showAndWait()
                .orElse(stay);
        if (answer == save) {
            return UnsavedChanges.Choice.SAVE;
        }
        return answer == discard ? UnsavedChanges.Choice.DISCARD : UnsavedChanges.Choice.STAY;
    }

    /** Shows a dialog with a button to close it. */
    void show(String title, Node content) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.setHeaderText(null);
        dialog.setResizable(true);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().setAll(close());
        style(dialog);
        dialog.showAndWait();
    }

    /** Asks before an action. Closing the dialog cancels it. */
    public boolean confirm(String message, String action) {
        return confirm(message, action, texts.get("action.cancel"));
    }

    public boolean confirm(String message, String action, String cancel) {
        ButtonType accept = new ButtonType(action, ButtonBar.ButtonData.OK_DONE);
        ButtonType reject = new ButtonType(cancel, ButtonBar.ButtonData.CANCEL_CLOSE);
        return alert(Alert.AlertType.CONFIRMATION, "Spawnkeeper", message, accept, reject)
                .showAndWait()
                .filter(accept::equals)
                .isPresent();
    }

    /** Asks before an action that cannot be undone. Pressing Enter cancels it. */
    public boolean confirmIrreversible(String message, String action) {
        ButtonType accept = new ButtonType(action, ButtonBar.ButtonData.OK_DONE);
        ButtonType reject = new ButtonType(texts.get("action.cancel"), ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = alert(Alert.AlertType.WARNING, "Spawnkeeper", message, accept, reject);
        Button acceptButton = (Button) alert.getDialogPane().lookupButton(accept);
        acceptButton.setDefaultButton(false);
        acceptButton.getStyleClass().add("danger");
        ((Button) alert.getDialogPane().lookupButton(reject)).setDefaultButton(true);
        return alert.showAndWait().filter(accept::equals).isPresent();
    }

    public boolean acceptEula(Runnable openAgreement) {
        ButtonType accept = new ButtonType(texts.get("eula.accept"), ButtonBar.ButtonData.OK_DONE);
        ButtonType reject = new ButtonType(texts.get("action.cancel"), ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = alert(Alert.AlertType.CONFIRMATION, texts.get("eula.title"), "", accept, reject);
        Label text = new Label(texts.get("eula.text"));
        text.setWrapText(true);
        text.setPrefWidth(400);
        Hyperlink link = new Hyperlink(texts.get("eula.link"));
        link.setOnAction(event -> openAgreement.run());
        alert.getDialogPane().setContent(new VBox(8, text, link));
        return alert.showAndWait().filter(accept::equals).isPresent();
    }

    /**
     * Shows details before an action. Closing the dialog cancels it.
     *
     * @param disabled when the action is not possible
     */
    boolean confirm(String title, Node content, String action, ObservableValue<Boolean> disabled) {
        ButtonType accept = new ButtonType(action, ButtonBar.ButtonData.OK_DONE);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.setHeaderText(null);
        dialog.setResizable(true);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().setAll(accept,
                new ButtonType(texts.get("action.cancel"), ButtonBar.ButtonData.CANCEL_CLOSE));
        style(dialog);
        Node button = dialog.getDialogPane().lookupButton(accept);
        button.getStyleClass().add("primary");
        button.disableProperty().bind(disabled);
        return dialog.showAndWait().filter(accept::equals).isPresent();
    }

    void style(Dialog<?> dialog) {
        dialog.initOwner(owner);
        TitleBars.extend(dialog);
        dialog.getDialogPane().getStylesheets().add(
                Dialogs.class.getResource("/gui/style.css").toExternalForm());
        themes.apply((Stage) dialog.getDialogPane().getScene().getWindow());
        dialog.getDialogPane().setMinHeight(Region.USE_PREF_SIZE);
    }

    private ButtonType close() {
        return new ButtonType(texts.get("action.close"), ButtonBar.ButtonData.CANCEL_CLOSE);
    }

    private Alert alert(Alert.AlertType type, String title, String message, ButtonType... buttons) {
        Alert alert = new Alert(type, message, buttons);
        alert.setTitle(title);
        alert.setHeaderText(null);
        style(alert);
        return alert;
    }

}
