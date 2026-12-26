package io.github.justedlev.spawnkeeper.files;

import io.github.justedlev.spawnkeeper.Configuration;
import org.apache.logging.log4j.core.config.Configurator;
import org.apache.logging.log4j.core.config.DefaultConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Writes the log to a folder of a test. */
public final class LogFile implements AutoCloseable {

    private final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
    private final Path directory;

    /** Only for a log that the test starts itself. */
    public LogFile(Path directory) {
        this.directory = directory;
    }

    public static LogFile start(Path directory) {
        return start(directory, "");
    }

    /** @param settings lines of {@code spawnkeeper.properties} */
    public static LogFile start(Path directory, String settings) {
        LogFile log = new LogFile(directory);
        try {
            Path file = Files.createDirectories(directory).resolve("test.properties");
            Files.writeString(file, settings);
            AppLog.start(directory, Configuration.load(file).configuration());
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        return log;
    }

    public String read() throws IOException {
        return Files.readString(directory.resolve("spawnkeeper.0.log"));
    }

    /** Windows cannot delete the temporary directory while the file is open. */
    @Override
    public void close() {
        Configurator.reconfigure(new DefaultConfiguration());
        Thread.setDefaultUncaughtExceptionHandler(previous);
    }

}
