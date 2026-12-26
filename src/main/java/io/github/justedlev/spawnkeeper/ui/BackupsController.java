package io.github.justedlev.spawnkeeper.ui;

import io.github.justedlev.spawnkeeper.files.AppLog;
import io.github.justedlev.spawnkeeper.files.Backups;
import io.github.justedlev.spawnkeeper.files.Backups.Backup;
import io.github.justedlev.spawnkeeper.files.Backups.Kind;
import io.github.justedlev.spawnkeeper.model.BackupSchedule;
import io.github.justedlev.spawnkeeper.model.BackupSchedule.Mode;
import io.github.justedlev.spawnkeeper.server.AutomaticBackups;
import io.github.justedlev.spawnkeeper.server.Server;
import io.github.justedlev.spawnkeeper.server.ServerState;
import io.github.justedlev.spawnkeeper.server.WorldBackup;
import io.github.palexdev.materialfx.controls.MFXButton;
import io.github.palexdev.mfxresources.fonts.MFXFontIcon;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableValue;
import javafx.fxml.FXML;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.format.TextStyle;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

public class BackupsController {

    private static final AppLog LOG = AppLog.of(BackupsController.class);
    private static final List<Integer> INTERVALS = List.of(1, 2, 3, 6, 12, 24);
    private static final int DEFAULT_INTERVAL = 24;
    /** Every half hour of a day. */
    private static final List<LocalTime> TIMES = IntStream.range(0, 48)
            .mapToObj(half -> LocalTime.MIDNIGHT.plusMinutes(half * 30L))
            .toList();
    private static final List<Integer> KEEP = List.of(3, 5, 10, 20, 50, 100);

    private final UiContext context;
    private final Texts texts;
    private final Locale locale;
    private final Clock clock = Clock.systemDefaultZone();
    private final Map<DayOfWeek, CheckBox> dayBoxes = new EnumMap<>(DayOfWeek.class);
    private Server server;
    private int refreshes;
    private boolean loading;
    private AutomaticBackups.Result shownResult;
    /** Whether automatic backups work with the type of the server. True until it is known. */
    private boolean automaticPossible;

    @FXML private MFXButton createButton;
    @FXML private MFXButton restoreButton;
    @FXML private MFXButton deleteButton;
    @FXML private Label status;
    @FXML private ComboBox<Mode> mode;
    @FXML private ComboBox<Integer> interval;
    @FXML private ComboBox<LocalTime> time;
    @FXML private HBox days;
    @FXML private ComboBox<Integer> keep;
    @FXML private Label next;
    @FXML private Label problem;
    @FXML private Label total;
    @FXML private ListView<Backup> backups;

    public BackupsController(UiContext context) {
        this.context = context;
        this.texts = context.texts();
        locale = Locale.forLanguageTag(texts.language());
    }

    @FXML
    void initialize() {
        backups.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(Backup backup, boolean empty) {
                super.updateItem(backup, empty);
                setText(empty ? null : describe(backup));
                setGraphicTextGap(10);
                setGraphic(empty ? null : new MFXFontIcon(
                        backup.kind() == Kind.REPLACED_WORLD ? "fas-folder" : "fas-box-archive", 14));
            }
        });
        // The buttons must never act on a selection that has just changed or disappeared.
        backups.getSelectionModel().selectedItemProperty().addListener(selection -> refreshState());
        mode.setConverter(new DisplayConverter<>(value -> texts.get("backups.auto.mode." + value)));
        mode.getItems().setAll(Mode.values());
        interval.setConverter(new DisplayConverter<>(hours -> texts.get("unit.hours", hours)));
        time.setConverter(new DisplayConverter<>(
                DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)::format));
        keep.setConverter(new DisplayConverter<>(Object::toString));
        for (DayOfWeek day : DayOfWeek.values()) {
            CheckBox box = new CheckBox(day.getDisplayName(TextStyle.SHORT_STANDALONE, locale));
            box.setId(day.name());
            box.setMinWidth(Region.USE_PREF_SIZE);
            dayBoxes.put(day, box);
            days.getChildren().add(box);
        }
        Stream.<ObservableValue<?>>concat(
                        Stream.of(mode.valueProperty(), interval.valueProperty(), time.valueProperty()),
                        dayBoxes.values().stream().map(CheckBox::selectedProperty))
                .forEach(property -> property.addListener((observable, old, value) -> save(this::chosenSchedule)));
        // The planned time stays the same, so a backup that was missed is still made.
        keep.valueProperty().addListener((observable, old, value) ->
                save(() -> server.automaticBackups().schedule().withKeep(value)));
        Stream.of(interval, time, days, problem).forEach(node -> node.managedProperty().bind(node.visibleProperty()));
    }

    private void showSchedule() {
        BackupSchedule schedule = server.automaticBackups().schedule();
        loading = true;
        mode.setValue(schedule.mode());
        select(interval, INTERVALS, schedule.mode() == Mode.INTERVAL ? schedule.intervalHours() : DEFAULT_INTERVAL);
        select(time, TIMES, schedule.time() == null ? BackupSchedule.DEFAULT_TIME : schedule.time());
        Set<DayOfWeek> chosen = schedule.days() == null ? BackupSchedule.DEFAULT_DAYS : schedule.days();
        dayBoxes.forEach((day, box) -> box.setSelected(chosen.contains(day)));
        select(keep, KEEP, schedule.keep());
        loading = false;
        showMode();
    }

    /** Shows only the controls that the chosen mode uses. */
    private void showMode() {
        Mode chosen = mode.getValue();
        interval.setVisible(chosen == Mode.INTERVAL);
        time.setVisible(chosen == Mode.DAILY || chosen == Mode.WEEKLY);
        days.setVisible(chosen == Mode.WEEKLY);
        keep.setDisable(chosen == Mode.OFF);
        // An existing schedule can still be turned off.
        mode.setDisable(!automaticPossible && chosen == Mode.OFF);
        // At least one day must stay.
        Set<DayOfWeek> selected = selectedDays();
        dayBoxes.forEach((day, box) -> box.setDisable(selected.equals(Set.of(day))));
    }

    private Set<DayOfWeek> selectedDays() {
        return dayBoxes.keySet().stream().filter(day -> dayBoxes.get(day).isSelected()).collect(Collectors.toSet());
    }

    /** Also offers a value that is not in the list, because the file with the settings can contain any number. */
    private static <T extends Comparable<? super T>> void select(ComboBox<T> box, List<T> values, T value) {
        box.getItems().setAll(Stream.concat(values.stream(), Stream.of(value)).distinct().sorted().toList());
        box.setValue(value);
    }

    private BackupSchedule chosenSchedule() {
        return switch (mode.getValue()) {
            case OFF -> new BackupSchedule(0, keep.getValue());
            case INTERVAL -> new BackupSchedule(interval.getValue(), keep.getValue());
            case DAILY -> BackupSchedule.daily(time.getValue(), keep.getValue(), clock.instant());
            case WEEKLY -> BackupSchedule.weekly(selectedDays(), time.getValue(), keep.getValue(), clock.instant());
        };
    }

    private void save(Supplier<BackupSchedule> schedule) {
        if (loading) {
            return;
        }
        try {
            context.manager().updateBackups(server, schedule.get());
            showMode();
        } catch (IOException e) {
            showSchedule();
            context.dialogs().error(e);
        }
        refreshState();
    }

    void show(Server newServer) {
        server = newServer;
        automaticPossible = true;
        status.setText("");
        showSchedule();
        showResult(server.automaticBackups().result());
        // Measuring can take a while, and the backups of another server must not stay in the list meanwhile.
        showBackups(List.of(), "backups.loading");
        refresh();
        refreshState();
    }

    void refresh() {
        if (server == null) {
            return;
        }
        // An older refresh can finish later, and would bring back what has been deleted since.
        int current = ++refreshes;
        context.background().run(server::allowsBackupWhileRunning, possible -> {
            if (current == refreshes) {
                automaticPossible = possible;
                showMode();
                showResult(server.automaticBackups().result());
                refreshState();
            }
        }, LOG::error);
        Path directory = server.profile().directoryPath();
        context.background().run(() -> Backups.list(directory), found -> {
            if (current == refreshes) {
                showBackups(found, "backups.none");
            }
        }, error -> {
            if (current == refreshes) {
                showBackups(List.of(), "backups.none");
                status.setText(texts.describe(error));
            }
        });
    }

    private void showBackups(List<Backup> found, String placeholder) {
        Backup selected = backups.getSelectionModel().getSelectedItem();
        backups.setPlaceholder(new Label(texts.get(placeholder)));
        backups.getItems().setAll(found);
        backups.getSelectionModel().clearSelection();
        if (selected != null) {
            found.stream()
                    .filter(backup -> backup.file().equals(selected.file()))
                    .findFirst()
                    .ifPresent(backups.getSelectionModel()::select);
        }
        total.setText(found.isEmpty() ? "" : texts.get("backups.total",
                megabytes(found.stream().mapToLong(Backup::size).sum())));
    }

    private String describe(Backup backup) {
        String name = backup.file().getFileName().toString();
        String label = switch (backup.kind()) {
            case ARCHIVE -> name;
            case AUTOMATIC -> texts.get("backups.automatic", name);
            case REPLACED_WORLD -> texts.get("backups.replaced", name);
        };
        return label + "   " + megabytes(backup.size());
    }

    private String megabytes(long bytes) {
        return texts.get("unit.mb", String.format("%.1f", bytes / (1024.0 * 1024.0)));
    }

    private void showResult(AutomaticBackups.Result result) {
        shownResult = result;
        if (!automaticPossible) {
            problem.setVisible(true);
            problem.setText(texts.get("backups.auto.folia"));
            return;
        }
        boolean failed = result != null && result.error() != null;
        problem.setVisible(failed);
        problem.setText(failed ? texts.get(
                result.created() == null ? "backups.auto.failed" : "backups.auto.cleanup-failed",
                texts.dateAndTime(result.time()), texts.describe(result.error())) : "");
    }

    private String describeNext(AutomaticBackups automatic) {
        if (!automaticPossible) {
            return "";
        }
        if (automatic.isWorking()) {
            return texts.get("backups.auto.running");
        }
        return automatic.next(clock).map(planned -> {
            if (planned.isAfter(clock.instant())) {
                return texts.get("backups.auto.next", texts.dateAndTime(planned));
            }
            return texts.get(server.process().state() == ServerState.RUNNING
                    ? "backups.auto.next.soon" : "backups.auto.next.start");
        }).orElse("");
    }

    void refreshState() {
        AutomaticBackups automatic = server.automaticBackups();
        AutomaticBackups.Result result = automatic.result();
        if (result != shownResult) {
            showResult(result);
            refresh();
        }
        next.setText(describeNext(automatic));
        boolean working = server.isBusy();
        createButton.setDisable(working);
        Backup selected = backups.getSelectionModel().getSelectedItem();
        restoreButton.setDisable(working || server.process().state().isActive()
                || selected == null || selected.kind() == Kind.REPLACED_WORLD);
        deleteButton.setDisable(working || selected == null);
    }

    @FXML
    void create() {
        Server target = server;
        run(target, "backups.running", () -> WorldBackup.create(target),
                file -> texts.get("backups.done", file.getFileName()));
    }

    @FXML
    void restore() {
        Server target = server;
        Backup backup = backups.getSelectionModel().getSelectedItem();
        // Always starts with the safe choice, so nobody deletes a world out of habit.
        ToggleGroup choices = new ToggleGroup();
        RadioButton keepCurrent = choice("keepCurrentWorld", "backups.restore.keep", choices);
        RadioButton overwrite = choice("overwriteCurrentWorld", "backups.restore.overwrite", choices);
        keepCurrent.setSelected(true);
        Label question = new Label(texts.get("backups.restore.question", backup.file().getFileName()));
        question.setWrapText(true);
        VBox content = new VBox(12, question, keepCurrent, overwrite);
        content.setPrefWidth(440);
        if (!context.dialogs().confirm(texts.get("backups.restore.title"), content, texts.get("backups.restore"),
                new SimpleBooleanProperty(false))) {
            return;
        }
        if (overwrite.isSelected()) {
            confirmOverwriting(target, backup);
        } else {
            run(target, "backups.restoring", () -> {
                WorldBackup.restore(target, backup.file());
                return null;
            }, result -> texts.get("backups.restored"));
        }
    }

    private RadioButton choice(String id, String key, ToggleGroup group) {
        RadioButton button = new RadioButton(texts.get(key));
        button.setId(id);
        button.setWrapText(true);
        button.setToggleGroup(group);
        return button;
    }

    private void confirmOverwriting(Server target, Backup backup) {
        context.background().run(() -> Backups.currentWorld(target.profile().directoryPath()), world -> {
            if (context.dialogs().confirmIrreversible(
                    texts.get("backups.overwrite.confirm", world, backup.file().getFileName()),
                    texts.get("backups.overwrite"))) {
                run(target, "backups.restoring", () -> WorldBackup.restoreAndDeleteCurrent(target, backup.file()),
                        left -> texts.get(left.isEmpty() ? "backups.overwritten" : "backups.overwritten.partly"),
                        left -> {
                            if (!left.isEmpty()) {
                                context.dialogs().info(
                                        texts.get("backups.overwritten.left", left.size(), left.get(0)));
                            }
                        });
            }
        }, context.dialogs()::error);
    }

    @FXML
    void delete() {
        Server target = server;
        Backup backup = backups.getSelectionModel().getSelectedItem();
        String question = backup.kind() == Kind.REPLACED_WORLD
                ? "backups.delete.confirm.replaced" : "backups.delete.confirm";
        Path name = backup.file().getFileName();
        if (context.dialogs().confirmIrreversible(texts.get(question, name, megabytes(backup.size())),
                texts.get("backups.delete"))) {
            run(target, "backups.deleting", () -> {
                WorldBackup.delete(target, backup.file());
                return null;
            }, result -> texts.get("backups.deleted", name));
        }
    }

    private <T> void run(Server target, String progressKey, Callable<T> work, Function<T, String> message) {
        run(target, progressKey, work, message, result -> { });
    }

    /** @param next what to do after the message is shown and the list is updated, such as opening a dialog */
    private <T> void run(Server target, String progressKey, Callable<T> work, Function<T, String> message,
                         Consumer<T> next) {
        status.setText(texts.get(progressKey));
        refreshState();
        context.background().run(work,
                result -> {
                    finish(target, message.apply(result));
                    next.accept(result);
                },
                error -> {
                    finish(target, "");
                    context.dialogs().error(error);
                });
    }

    private void finish(Server target, String message) {
        if (server == target) {
            status.setText(message);
            refresh();
            refreshState();
        }
    }

}
