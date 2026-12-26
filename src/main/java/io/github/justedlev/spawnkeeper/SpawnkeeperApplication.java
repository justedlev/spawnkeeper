package io.github.justedlev.spawnkeeper;

import io.github.justedlev.spawnkeeper.download.ReleaseCheck;
import io.github.justedlev.spawnkeeper.download.VersionCatalog;
import io.github.justedlev.spawnkeeper.files.AppLog;
import io.github.justedlev.spawnkeeper.files.AppStorage;
import io.github.justedlev.spawnkeeper.model.Theme;
import io.github.justedlev.spawnkeeper.mods.catalog.ModCatalog;
import io.github.justedlev.spawnkeeper.mods.catalog.ServerMods;
import io.github.justedlev.spawnkeeper.server.BackupScheduler;
import io.github.justedlev.spawnkeeper.server.Server;
import io.github.justedlev.spawnkeeper.server.ServerManager;
import io.github.justedlev.spawnkeeper.server.UsageMonitor;
import io.github.justedlev.spawnkeeper.ui.Background;
import io.github.justedlev.spawnkeeper.ui.Dialogs;
import io.github.justedlev.spawnkeeper.ui.MainController;
import io.github.justedlev.spawnkeeper.ui.ReleaseNotice;
import io.github.justedlev.spawnkeeper.ui.Texts;
import io.github.justedlev.spawnkeeper.ui.Themes;
import io.github.justedlev.spawnkeeper.ui.TitleBars;
import io.github.justedlev.spawnkeeper.ui.UiContext;
import io.github.palexdev.materialfx.controls.MFXButton;
import io.vavr.control.Try;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.text.Font;
import javafx.stage.Stage;

import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class SpawnkeeperApplication extends Application {

    private static final AppLog LOG = AppLog.of(SpawnkeeperApplication.class);

    private final AppStorage storage = AppStorage.create();
    /** Mistakes in the file have already been logged at the start of the program. */
    private final Configuration configuration = Configuration.load(storage.configurationFile()).configuration();
    private final VersionCatalog catalog = new VersionCatalog(configuration);
    private final ServerMods mods = new ServerMods(new ModCatalog(configuration));
    private final Background background = new Background();
    private final BackupScheduler scheduler = new BackupScheduler(Clock.systemDefaultZone(),
            configuration.backupRetryDelay());
    private ServerManager manager;
    private UsageMonitor usage;
    private MainController controller;
    private ReleaseNotice releaseNotice;
    private Themes themes;
    private Stage stage;
    private AppStorage.Settings settings;

    @Override
    public void start(Stage primaryStage) throws IOException {
        stage = primaryStage;
        try {
            storage.checkWritable();
            storage.lock();
            settings = storage.loadSettings();
            manager = new ServerManager(storage, configuration);
        } catch (IOException e) {
            LOG.error(e);
            // Continuing with an empty list would overwrite the saved servers.
            Texts texts = new Texts("en");
            new Dialogs(null, texts, createThemes(Theme.DARK)).error(texts.get("error.startup", e.getMessage()));
            Platform.exit();
            return;
        } catch (UserException e) {
            AppStorage.Settings saved = savedSettings();
            new Dialogs(null, new Texts(saved.language()), createThemes(saved.theme())).error(e);
            Platform.exit();
            return;
        }
        // Independent of the window content, so the history survives a change of the language.
        usage = new UsageMonitor(configuration.usageInterval(), manager::servers);
        Runtime.getRuntime().addShutdownHook(new Thread(manager::stopAll));

        for (String style : List.of("Regular", "Bold")) {
            Font.loadFont(MFXButton.class.getResourceAsStream(
                    "/io/github/palexdev/materialfx/fonts/OpenSans/OpenSans-" + style + ".ttf"), 13);
        }
        releaseNotice = new ReleaseNotice(new ReleaseCheck(configuration), background, settings.checkReleases(),
                enabled -> saveOrShowError(settings.withCheckReleases(enabled)));
        themes = createThemes(settings.theme());
        TitleBars.extend(stage);
        // Still shown in the task bar.
        stage.setTitle("Spawnkeeper");
        stage.getIcons().add(new Image(Objects.requireNonNull(
                getClass().getResourceAsStream("/gui/assets/icon.png"))));
        stage.setMinWidth(980);
        stage.setMinHeight(600);
        stage.setOnCloseRequest(event -> {
            event.consume();
            controller.exit();
        });
        show(settings.language());
        stage.show();
        // Runs independently of the window content, which is replaced when the language changes.
        Timeline backups = new Timeline(new KeyFrame(javafx.util.Duration.seconds(10), event -> checkBackups()));
        backups.setCycleCount(Animation.INDEFINITE);
        backups.play();
    }

    private void checkBackups() {
        List<Server> servers = manager.servers();
        // Failures are kept in the servers, where the window finds them.
        background.run(() -> {
            scheduler.check(servers);
            return null;
        }, result -> { }, error -> { });
    }

    /** The language and the theme for errors that appear before the settings are loaded. */
    private AppStorage.Settings savedSettings() {
        return Try.of(storage::loadSettings)
                .recover(IOException.class,
                        e -> new AppStorage.Settings("en", Map.of(), true, Theme.DARK, true))
                .get();
    }

    private Themes createThemes(Theme theme) {
        return new Themes(theme, Platform.getPreferences().colorSchemeProperty(),
                chosen -> saveOrShowError(settings.withTheme(chosen)));
    }

    private void show(String language) throws IOException {
        if (controller != null) {
            controller.dispose();
        }
        Texts texts = new Texts(language);
        UiContext context = new UiContext(configuration, manager, storage.serversDirectory(), catalog, mods,
                background, texts, new Dialogs(stage, texts, themes),
                uri -> getHostServices().showDocument(uri), this::changeLanguage, settings.shortcuts(),
                shortcuts -> saveOrShowError(settings.withShortcuts(shortcuts)), settings.wrapLines(),
                wrap -> saveOrShowError(settings.withWrapLines(wrap)), themes, releaseNotice);
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/gui/main.fxml"), texts.bundle());
        loader.setControllerFactory(type -> create(type, context));
        Parent root = loader.load();
        controller = loader.getController();
        if (stage.getScene() == null) {
            stage.setScene(new Scene(root, 1120, 760));
        } else {
            stage.getScene().setRoot(root);
        }
        themes.apply(stage);
    }

    private void changeLanguage(String language) {
        try {
            save(settings.withLanguage(language));
            show(language);
        } catch (IOException e) {
            Texts texts = new Texts(language);
            new Dialogs(stage, texts, themes).error(texts.describe(e));
        }
    }

    private void saveOrShowError(AppStorage.Settings changed) {
        try {
            save(changed);
        } catch (IOException e) {
            new Dialogs(stage, new Texts(settings.language()), themes).error(e);
        }
    }

    private void save(AppStorage.Settings changed) throws IOException {
        storage.saveSettings(changed);
        settings = changed;
    }

    @Override
    public void stop() {
        LOG.info("Spawnkeeper closes");
        if (usage != null) {
            usage.close();
        }
        if (themes != null) {
            themes.close();
        }
        if (controller != null) {
            controller.dispose();
        }
    }

    private static Object create(Class<?> type, UiContext context) {
        try {
            return type.getConstructor(UiContext.class).newInstance(context);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    public static void main(String[] args) {
        startLog(AppStorage.create());
        launch(args);
    }

    static void startLog(AppStorage storage) {
        Configuration.Loaded loaded = Configuration.load(storage.configurationFile());
        AppLog.start(storage.logDirectory(), loaded.configuration());
        // Only the packaged jar file knows its version.
        String version = SpawnkeeperApplication.class.getPackage().getImplementationVersion();
        LOG.info("Spawnkeeper " + (version == null ? "(development version)" : version) + " started, Java "
                + System.getProperty("java.version") + ", " + System.getProperty("os.name") + " "
                + System.getProperty("os.version"));
        loaded.problems().forEach(LOG::warn);
    }

}
