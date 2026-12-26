package io.github.justedlev.spawnkeeper.files;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.justedlev.spawnkeeper.Configuration;
import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.model.BackupSchedule;
import io.github.justedlev.spawnkeeper.model.ServerProfile;
import io.github.justedlev.spawnkeeper.model.Theme;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Saves the application data as JSON files in one directory.
 *
 * <p>The portable version keeps everything in its own folder. Paths inside that folder are saved relative to it, so
 * they stay correct when the folder is moved.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class AppStorage {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** Set by {@code packaging/build-installer.sh} to the application folder, only in the portable version. */
    private static final String PORTABLE_PROPERTY = "spawnkeeper.portable";
    private static final String SERVERS = "servers.json";
    /** Separate from the servers, so that an older version, which does not know these settings, keeps them. */
    private static final String BACKUPS = "backups.json";
    private static final String SETTINGS = "settings.json";
    private static final String LOCK = "spawnkeeper.lock";

    /**
     * @param language      language tag, for example {@code en}
     * @param shortcuts     changed keyboard shortcuts by menu item
     * @param checkReleases whether to look for a newer version of the application at the start
     * @param theme         the look of the application. One from a newer version counts as not chosen
     * @param wrapLines     whether long lines in the console continue on the next row
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Settings(
            String language,
            Map<String, String> shortcuts,
            Boolean checkReleases,
            @JsonFormat(with = JsonFormat.Feature.READ_UNKNOWN_ENUM_VALUES_AS_NULL) Theme theme,
            Boolean wrapLines
    ) {

        public Settings {
            // Files from older versions do not contain all values.
            shortcuts = shortcuts == null ? Map.of() : Map.copyOf(shortcuts);
            checkReleases = checkReleases == null || checkReleases;
            theme = theme == null ? Theme.DARK : theme;
            wrapLines = wrapLines == null || wrapLines;
        }

        public Settings withLanguage(String language) {
            return new Settings(language, shortcuts, checkReleases, theme, wrapLines);
        }

        public Settings withShortcuts(Map<String, String> shortcuts) {
            return new Settings(language, shortcuts, checkReleases, theme, wrapLines);
        }

        public Settings withCheckReleases(boolean checkReleases) {
            return new Settings(language, shortcuts, checkReleases, theme, wrapLines);
        }

        public Settings withTheme(Theme theme) {
            return new Settings(language, shortcuts, checkReleases, theme, wrapLines);
        }

        public Settings withWrapLines(boolean wrapLines) {
            return new Settings(language, shortcuts, checkReleases, theme, wrapLines);
        }

    }

    private final Path directory;
    /** Where new servers are created unless the user chooses another place. */
    @Getter
    private final Path serversDirectory;
    /** The folder of the portable version, or null if the application is installed. */
    private final Path portableRoot;
    /** Kept for as long as this object exists, because an unreachable channel is closed and loses its lock. */
    private FileChannel lockChannel;

    /** The storage for this copy of the application: its own folder if it is portable, or the home folder. */
    public static AppStorage create() {
        String root = System.getProperty(PORTABLE_PROPERTY);
        return root == null ? inHome(Path.of(System.getProperty("user.home"))) : portable(Path.of(root));
    }

    public static AppStorage inHome(Path home) {
        return new AppStorage(home.resolve(".spawnkeeper"), home.resolve("Spawnkeeper"), null);
    }

    public static AppStorage portable(Path folder) {
        Path root = folder.toAbsolutePath().normalize();
        return new AppStorage(root.resolve("data"), root.resolve("servers"), root);
    }

    /** Where {@link AppLog} writes its files. */
    public Path logDirectory() {
        return directory;
    }

    /** Where the user can change the technical settings. The file does not exist unless the user creates it. */
    public Path configurationFile() {
        return directory.resolve(Configuration.FILE);
    }

    /** Folders that hold more than one server. Neither they nor the folders around them can be deleted as a server. */
    public List<Path> protectedFolders() {
        Path home = portableRoot == null ? directory.getParent() : Path.of(System.getProperty("user.home"));
        return List.of(directory, serversDirectory, portableRoot == null ? home : portableRoot, home,
                home.resolve("Desktop"), home.resolve("Documents"), home.resolve("Downloads"));
    }

    /** Fails if the portable version is in a folder where it cannot save anything. */
    public void checkWritable() throws UserException {
        if (portableRoot == null) {
            return;
        }
        try {
            Files.createDirectories(directory);
            // Files.isWritable is not reliable for folders on Windows.
            Files.delete(Files.createTempFile(directory, "check", ".tmp"));
        } catch (IOException e) {
            throw new UserException("error.portable.read-only", portableRoot);
        }
    }

    /**
     * Reserves the data for this copy of the application until its process ends. Call it once, before reading any data.
     *
     * <p>The operating system releases the lock, also after a crash. The file itself stays: if it were deleted, two
     * copies could lock different files with the same name.
     *
     * @throws UserException if another copy uses the data, or if the lock file cannot be created
     */
    public void lock() throws UserException {
        FileChannel channel;
        try {
            Files.createDirectories(directory);
            channel = FileChannel.open(directory.resolve(LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        } catch (IOException e) {
            throw new UserException("error.data.read-only", directory);
        }
        lockChannel = channel;
        boolean locked;
        try {
            locked = channel.tryLock() != null;
        } catch (IOException e) {
            // Some network drives do not support locks. Refusing to start there would lock users out of their servers.
            locked = true;
        }
        if (!locked) {
            throw new UserException("error.already-open", directory);
        }
    }

    public List<ServerProfile> loadServers() throws IOException {
        Path file = directory.resolve(SERVERS);
        if (!Files.exists(file)) {
            return List.of();
        }
        List<ServerProfile> servers = MAPPER.readValue(file.toFile(), new TypeReference<>() {
        });
        return portableRoot == null ? servers : servers.stream()
                .map(server -> withPaths(server, this::fromPortable))
                .toList();
    }

    public void saveServers(List<ServerProfile> servers) throws IOException {
        write(SERVERS, portableRoot == null ? servers : servers.stream()
                .map(server -> withPaths(server, this::toPortable))
                .toList());
    }

    /** Returns the settings of the automatic backups by server ID. Servers without an entry have none. */
    public Map<String, BackupSchedule> loadBackupSchedules() throws IOException {
        Path file = directory.resolve(BACKUPS);
        return Files.exists(file) ? MAPPER.readValue(file.toFile(), new TypeReference<>() {
        }) : Map.of();
    }

    public void saveBackupSchedules(Map<String, BackupSchedule> schedules) throws IOException {
        write(BACKUPS, schedules);
    }

    private static ServerProfile withPaths(ServerProfile server, UnaryOperator<String> change) {
        // An empty Java path means the default Java.
        String java = server.javaPath().isEmpty() ? "" : change.apply(server.javaPath());
        return server.withPaths(change.apply(server.directory()), java);
    }

    private String toPortable(String path) {
        Path absolute = Path.of(path).toAbsolutePath().normalize();
        return absolute.startsWith(portableRoot)
                ? portableRoot.relativize(absolute).toString().replace(File.separatorChar, '/')
                : absolute.toString();
    }

    private String fromPortable(String path) {
        return portableRoot.resolve(path).normalize().toString();
    }

    public Settings loadSettings() throws IOException {
        Path file = directory.resolve(SETTINGS);
        return Files.exists(file)
                ? MAPPER.readValue(file.toFile(), Settings.class)
                : new Settings(Locale.getDefault().toLanguageTag(), Map.of(), true, Theme.DARK, true);
    }

    public void saveSettings(Settings settings) throws IOException {
        write(SETTINGS, settings);
    }

    private void write(String name, Object value) throws IOException {
        SafeFiles.write(directory.resolve(name),
                MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(value));
    }

}
