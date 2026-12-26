package io.github.justedlev.spawnkeeper;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.logging.Level;

/**
 * Technical settings that have no place in the interface. The defaults are in {@code spawnkeeper.properties} in the
 * application, which also explains each value. A file with the same name in the data folder can change some of them.
 *
 * <p>Rules that protect data or check downloads do not belong here.
 *
 * @param stableUptime after this time without a crash, the automatic restarts are counted from the beginning
 * @param logFileSize  in bytes
 * @param logLevel     the lowest level that is written to the log file
 */
public record Configuration(
        URI mojang,
        URI paper,
        URI purpur,
        URI fabric,
        URI quilt,
        URI forge,
        URI forgePromotions,
        URI neoForge,
        URI modrinth,
        URI releases,
        Duration stallTimeout,
        Duration releaseCheckTimeout,
        Duration saveTimeout,
        Duration backupRetryDelay,
        int automaticRestarts,
        Duration stableUptime,
        int consoleLines,
        Duration usageInterval,
        Duration folderTimeout,
        int logFileSize,
        int logFiles,
        LogLevel logLevel
) {

    public static final String FILE = "spawnkeeper.properties";

    /** The levels of the log file, with the names that Spring Boot uses. */
    @Getter
    @RequiredArgsConstructor
    public enum LogLevel {
        ERROR(Level.SEVERE),
        WARN(Level.WARNING),
        INFO(Level.INFO),
        DEBUG(Level.FINE);

        private final Level level;
    }

    /** @param problems why some values of the user are not used, for the log */
    public record Loaded(Configuration configuration, List<String> problems) {
    }

    public static Configuration defaults() {
        return new Values(new Properties()).configuration();
    }

    /** Reads the file of the user, which does not have to exist. A mistake in it never prevents the start. */
    public static Loaded load(Path file) {
        if (Files.notExists(file)) {
            return new Loaded(defaults(), List.of());
        }
        try {
            return parse(Files.readString(file));
        } catch (IOException e) {
            return new Loaded(defaults(), List.of(FILE + " cannot be read, so the defaults are used: "
                    + e.getClass().getSimpleName()));
        }
    }

    static Loaded parse(String text) {
        Properties custom = new Properties();
        try {
            // Some Windows editors add this invisible character, which would become part of the first key.
            custom.load(new StringReader(text.startsWith("\uFEFF") ? text.substring(1) : text));
        } catch (IOException | IllegalArgumentException e) {
            return new Loaded(defaults(), List.of(FILE + " is damaged, so the defaults are used"));
        }
        Values values = new Values(custom);
        Configuration configuration = values.configuration();
        return new Loaded(configuration, List.copyOf(values.problems));
    }

    /** Takes each value from the user if it can be used, and otherwise from the defaults. */
    @RequiredArgsConstructor
    private static final class Values {

        private static final Properties DEFAULTS = readDefaults();

        private final Properties custom;
        private final List<String> problems = new ArrayList<>();

        private static Properties readDefaults() {
            Properties defaults = new Properties();
            try (InputStream input = Configuration.class.getResourceAsStream("/" + FILE);
                 Reader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
                defaults.load(reader);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return defaults;
        }

        private Configuration configuration() {
            new TreeSet<>(custom.stringPropertyNames()).stream()
                    .filter(key -> !DEFAULTS.containsKey(key))
                    .forEach(key -> problems.add(FILE + ": unknown setting " + key));
            return new Configuration(
                    address("service.mojang.url"),
                    folder("service.paper.url"),
                    folder("service.purpur.url"),
                    folder("service.fabric.url"),
                    folder("service.quilt.url"),
                    folder("service.forge.url"),
                    address("service.forge-promotions.url"),
                    folder("service.neoforge.url"),
                    folder("service.modrinth.url"),
                    address("service.releases.url"),
                    Duration.ofSeconds(number("download.stall-timeout-seconds", 1, 3600)),
                    Duration.ofSeconds(number("release-check.timeout-seconds", 1, 3600)),
                    Duration.ofSeconds(number("backup.save-timeout-seconds", 1, 3600)),
                    Duration.ofMinutes(number("backup.retry-delay-minutes", 1, 1440)),
                    number("server.automatic-restarts", 0, 100),
                    Duration.ofMinutes(number("server.stable-uptime-minutes", 1, 1440)),
                    number("console.lines", 100, 100_000),
                    Duration.ofMillis(number("usage.interval-millis", 250, 60_000)),
                    Duration.ofSeconds(number("folder.open-timeout-seconds", 1, 60)),
                    number("log.file-size-kb", 64, 102_400) * 1024,
                    number("log.files", 1, 20),
                    value("log.level", "ERROR, WARN, INFO, or DEBUG",
                            text -> Optional.of(LogLevel.valueOf(text.toUpperCase(Locale.ROOT)))));
        }

        private int number(String key, int lowest, int highest) {
            return value(key, "a whole number from " + lowest + " to " + highest, text -> {
                int number = Integer.parseInt(text);
                return number >= lowest && number <= highest ? Optional.of(number) : Optional.empty();
            });
        }

        /** Only HTTPS, because the services tell the application which files to download and how to check them. */
        private URI address(String key) {
            return value(key, "an address that starts with https://", text -> Optional.of(URI.create(text))
                    .filter(uri -> "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null));
        }

        /** An address that others are added to. Without the slash, its last part would be replaced. */
        private URI folder(String key) {
            URI address = address(key);
            return address.toString().endsWith("/") ? address : URI.create(address + "/");
        }

        /** The value itself is not reported, because an address can contain a password and log files are shared. */
        private <T> T value(String key, String expected, Function<String, Optional<T>> parser) {
            String text = custom.getProperty(key);
            if (text != null) {
                try {
                    Optional<T> value = parser.apply(text.trim());
                    if (value.isPresent()) {
                        return value.get();
                    }
                } catch (IllegalArgumentException e) {
                    // Reported below, like a value that is out of range.
                }
                problems.add(FILE + ": " + key + " must be " + expected + ", so the default is used");
            }
            return parser.apply(DEFAULTS.getProperty(key)).orElseThrow(() -> new IllegalStateException(key));
        }

    }

}
