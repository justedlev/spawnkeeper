package io.github.justedlev.spawnkeeper.ui;

import com.sun.management.OperatingSystemMXBean;
import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.ServerFiles;
import io.github.justedlev.spawnkeeper.files.StartScript;
import io.github.justedlev.spawnkeeper.model.ServerProfile;
import io.github.justedlev.spawnkeeper.server.LaunchCommand;
import io.github.justedlev.spawnkeeper.server.Server;
import io.github.palexdev.materialfx.controls.MFXButton;
import io.github.palexdev.materialfx.controls.MFXTextField;
import io.github.palexdev.materialfx.controls.MFXToggleButton;
import javafx.beans.value.ObservableValue;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.FileChooser;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalLong;
import java.util.stream.Collectors;

/** Edits how a server is launched. */
public class SettingsController {

    private static final long SYSTEM_RAM_MB = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class)
            .getTotalMemorySize() / (1024 * 1024);
    private static final int RAM_STEP_MB = 512;
    /** What the system needs for itself. The slider marks the values that leave less. */
    private static final int SYSTEM_RESERVE_MB = 2048;

    private static final int LISTED_FILES = 10;

    private final UiContext context;
    private final Texts texts;
    private final MemorySize memorySize;
    private Runnable onSaved;
    private UnsavedChanges unsavedChanges;
    private Runnable onRemoved;
    private Server server;
    private boolean loading;
    private boolean deleting;

    @FXML private MFXTextField name;
    @FXML private RangeSlider ram;
    @FXML private TextField minRam;
    @FXML private TextField maxRam;
    @FXML private Label ramHint;
    @FXML private MFXTextField jar;
    @FXML private MFXTextField java;
    @FXML private MFXTextField javaArguments;
    @FXML private MFXTextField serverArguments;
    @FXML private MFXToggleButton autoRestart;
    @FXML private MFXToggleButton skipOutdated;
    @FXML private MFXToggleButton serverWindow;
    @FXML private Label status;
    @FXML private MFXButton saveButton;
    @FXML private MFXButton removeButton;

    public SettingsController(UiContext context) {
        this.context = context;
        this.texts = context.texts();
        memorySize = new MemorySize(texts);
    }

    @FXML
    void initialize() {
        initializeMemory();
        java.setPromptText(texts.get("settings.java.prompt", LaunchCommand.defaultJava()));
        List<ObservableValue<?>> inputs = List.of(name.textProperty(), minRam.textProperty(), maxRam.textProperty(),
                jar.textProperty(), java.textProperty(), javaArguments.textProperty(),
                serverArguments.textProperty(), autoRestart.selectedProperty(), skipOutdated.selectedProperty(),
                serverWindow.selectedProperty());
        inputs.forEach(input -> input.addListener((observable, old, value) -> {
            if (!loading) {
                setChanged(true);
            }
        }));
    }

    /** The fields contain the values of the form. The slider follows them, and only changes them if the user moves it. */
    private void initializeMemory() {
        // Up to the last whole step that this computer has, but never without any space to move.
        int steps = Math.max(1, (int) Math.min(Integer.MAX_VALUE, SYSTEM_RAM_MB - ServerProfile.LOWEST_RAM_MB)
                / RAM_STEP_MB);
        ram.setLimits(ServerProfile.LOWEST_RAM_MB, ServerProfile.LOWEST_RAM_MB + steps * RAM_STEP_MB, RAM_STEP_MB,
                (int) Math.min(Integer.MAX_VALUE, SYSTEM_RAM_MB - SYSTEM_RESERVE_MB), memorySize::format);
        ram.setHandles(texts.get("settings.ram.min"), value -> minRam.setText(memorySize.format(value)),
                texts.get("settings.ram.max"), value -> maxRam.setText(memorySize.format(value)));
        minRam.textProperty().addListener((observable, old, value) -> showMemory());
        maxRam.textProperty().addListener((observable, old, value) -> showMemory());
    }

    private void showMemory() {
        int min = memorySize.parse(minRam.getText()).orElse(ram.low());
        int max = memorySize.parse(maxRam.getText()).orElse(ram.high());
        ram.show(min, Math.max(min, max));
        String problem = "";
        try {
            readMemory();
        } catch (UserException e) {
            problem = texts.get(e.key(), e.arguments());
        }
        ramHint.setText(problem.isEmpty() ? texts.get("settings.ram.hint", memoryOfComputer(),
                memorySize.format(SYSTEM_RESERVE_MB)) : problem);
        ramHint.getStyleClass().setAll("label", problem.isEmpty() ? "muted" : "field-error");
    }

    private String memoryOfComputer() {
        return new UsageTexts(texts).size(OptionalLong.of(SYSTEM_RAM_MB * 1024 * 1024));
    }

    void onSaved(Runnable action) {
        onSaved = action;
    }

    /** Sets the changes to ask about before the server is removed. */
    void setUnsavedChanges(UnsavedChanges changes) {
        unsavedChanges = changes;
    }

    void onRemoved(Runnable action) {
        onRemoved = action;
    }

    void show(Server newServer) {
        server = newServer;
        ServerProfile profile = server.profile();
        loading = true;
        name.setText(profile.name());
        minRam.setText(memorySize.format(profile.minRamMb()));
        maxRam.setText(memorySize.format(profile.maxRamMb()));
        jar.setText(profile.jarName());
        java.setText(profile.javaPath());
        javaArguments.setText(profile.javaArguments());
        serverArguments.setText(profile.serverArguments());
        autoRestart.setSelected(profile.autoRestart());
        skipOutdated.setSelected(profile.skipOutdatedWarning());
        serverWindow.setSelected(profile.serverWindow());
        loading = false;
        setChanged(false);
    }

    void refresh() {
        removeButton.setDisable(server.process().state().isActive() || server.isBusy());
    }

    boolean canSave() {
        return !saveButton.isDisabled();
    }

    @FXML
    void save() {
        try {
            context.manager().update(server, read());
            show(server);
            status.setText(texts.get("properties.saved"));
            onSaved.run();
        } catch (UserException | IOException e) {
            context.dialogs().error(e);
        }
    }

    @FXML
    void chooseJar() {
        FileChooser chooser = new FileChooser();
        chooser.setInitialDirectory(existingDirectory());
        ServerFileChooser.choose(context, chooser).ifPresent(file -> {
            if (file.toPath().toAbsolutePath().getParent().equals(server.profile().directoryPath())) {
                jar.setText(file.getName());
            } else {
                context.dialogs().error(new UserException("error.jar.other-folder"));
            }
        });
    }

    @FXML
    void chooseJava() {
        File file = new FileChooser().showOpenDialog(context.dialogs().owner());
        if (file != null) {
            java.setText(file.getPath());
        }
    }

    @FXML
    void createScript() {
        try {
            ServerProfile profile = read();
            profile.validate();
            FileChooser chooser = new FileChooser();
            chooser.setInitialDirectory(existingDirectory());
            var windows = new FileChooser.ExtensionFilter(texts.get("filter.cmd"), "*.cmd");
            var unix = new FileChooser.ExtensionFilter(texts.get("filter.sh"), "*.sh");
            boolean onWindows = System.getProperty("os.name").startsWith("Windows");
            chooser.getExtensionFilters().setAll(onWindows ? List.of(windows, unix) : List.of(unix, windows));
            chooser.setInitialFileName(onWindows ? "start.cmd" : "start.sh");
            File file = chooser.showSaveDialog(context.dialogs().owner());
            if (file != null) {
                StartScript.write(profile, file.toPath());
                status.setText(texts.get("settings.script.saved", file.getName()));
            }
        } catch (UserException | IOException e) {
            context.dialogs().error(e);
        }
    }

    @FXML
    void remove() {
        if (!context.dialogs().confirm(texts.get("settings.remove.confirm", server.profile().name()),
                texts.get("settings.remove")) || !unsavedChanges.canLeave()) {
            return;
        }
        try {
            context.manager().remove(server);
            onRemoved.run();
        } catch (UserException | IOException e) {
            context.dialogs().error(e);
        }
    }

    /** Deletes the server with its files. {@link MainController} notices when it has left the list. */
    void delete() {
        if (deleting) {
            return;
        }
        deleting = true;
        Server target = server;
        context.background().run(() -> context.manager().inspectFiles(target), contents -> {
            if (context.dialogs().confirmIrreversible(describe(target, contents), texts.get("delete.action"))) {
                delete(target, contents);
            } else {
                deleting = false;
            }
        }, error -> {
            deleting = false;
            context.dialogs().error(error);
        });
    }

    private void delete(Server target, ServerFiles.Contents contents) {
        if (server == target) {
            status.setText(texts.get("delete.running"));
        }
        context.background().run(() -> {
            context.manager().delete(target, contents);
            return null;
        }, result -> deleting = false, error -> {
            deleting = false;
            if (server == target) {
                status.setText("");
            }
            context.dialogs().error(error);
        });
    }

    private String describe(Server target, ServerFiles.Contents contents) {
        String question = texts.get("delete.confirm", target.profile().name(), contents.folder());
        if (contents.kept().isEmpty()) {
            return question + "\n\n" + texts.get("delete.confirm.all");
        }
        return question + "\n\n" + texts.get("delete.confirm.deleted", names(contents.deleted()))
                + "\n\n" + texts.get("delete.confirm.kept", names(contents.kept()));
    }

    private String names(List<Path> files) {
        String names = files.stream().limit(LISTED_FILES).map(file -> file.getFileName().toString())
                .collect(Collectors.joining(", "));
        int more = files.size() - LISTED_FILES;
        return more > 0 ? texts.get("delete.more", names, more) : names;
    }

    private Memory readMemory() throws UserException {
        int min = memorySize.parse(minRam.getText()).orElseThrow(() -> new UserException("error.number"));
        int max = memorySize.parse(maxRam.getText()).orElseThrow(() -> new UserException("error.number"));
        if (max > SYSTEM_RAM_MB) {
            throw new UserException("error.ram.high", SYSTEM_RAM_MB);
        }
        ServerProfile.validateMemory(min, max);
        return new Memory(min, max);
    }

    private ServerProfile read() throws UserException {
        Memory memory = readMemory();
        ServerProfile current = server.profile();
        return new ServerProfile(current.id(), name.getText().trim(), current.directory(), jar.getText(),
                memory.min(), memory.max(),
                java.getText(), javaArguments.getText(), serverArguments.getText(),
                serverWindow.isSelected(), skipOutdated.isSelected(), autoRestart.isSelected());
    }

    private File existingDirectory() {
        File directory = server.profile().directoryPath().toFile();
        return directory.isDirectory() ? directory : null;
    }

    private void setChanged(boolean changed) {
        saveButton.setDisable(!changed);
        status.setText(changed ? texts.get("unsaved") : "");
    }

    /** The limits in the form, in megabytes. */
    private record Memory(int min, int max) {
    }

}
