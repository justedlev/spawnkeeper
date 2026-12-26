package io.github.justedlev.spawnkeeper.files;

import io.github.justedlev.spawnkeeper.Configuration;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.ConsoleAppender;
import org.apache.logging.log4j.core.appender.RollingFileAppender;
import org.apache.logging.log4j.core.appender.rolling.DefaultRolloverStrategy;
import org.apache.logging.log4j.core.appender.rolling.RolloverDescriptionImpl;
import org.apache.logging.log4j.core.appender.rolling.RolloverStrategy;
import org.apache.logging.log4j.core.appender.rolling.SizeBasedTriggeringPolicy;
import org.apache.logging.log4j.core.appender.rolling.action.AbstractAction;
import org.apache.logging.log4j.core.config.AbstractConfiguration;
import org.apache.logging.log4j.core.config.ConfigurationSource;
import org.apache.logging.log4j.core.config.LoggerConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Sets Log4j up in code and not in a file, because the values come from {@code spawnkeeper.properties}. All messages go
 * to the standard error stream, and those of the application also to the log file.
 */
final class LogConfiguration extends AbstractConfiguration {

    /** Above the logs of all classes. Not the root logger, so that messages of the libraries stay out of the file. */
    private static final String APPLICATION = Configuration.class.getPackageName();

    private final LoggerConfig application;

    LogConfiguration(Level level) {
        super(LoggerContext.getContext(false), ConfigurationSource.NULL_SOURCE);
        setName("Spawnkeeper");
        Appender console = ConsoleAppender.newBuilder().setName("console").setLayout(new LogFormatter())
                .setTarget(ConsoleAppender.Target.SYSTEM_ERR).setConfiguration(this).build();
        addAppender(console);
        getRootLogger().setLevel(Level.WARN);
        getRootLogger().addAppender(console, null, null);
        application = new LoggerConfig(APPLICATION, level, true);
        addLogger(APPLICATION, application);
    }

    /** Everything is set in the constructor. Otherwise Log4j would replace it with its default configuration. */
    @Override
    protected void doConfigure() {
    }

    /**
     * Adds the log file. The newest messages are in the file with the number 0.
     *
     * @param maxFileSize in bytes
     * @param files       how many files to keep, with the one that is written
     */
    void writeTo(Path directory, int maxFileSize, int files) throws IOException {
        Files.createDirectories(directory);
        Appender file = RollingFileAppender.newBuilder().setName("file").setLayout(new LogFormatter())
                .withFileName(directory.resolve("spawnkeeper.0.log").toString())
                // A percent sign has a special meaning in the pattern.
                .withFilePattern(directory.toString().replace("%", "%%") + "/spawnkeeper.%i.log")
                .withPolicy(SizeBasedTriggeringPolicy.createPolicy(String.valueOf(maxFileSize)))
                .withStrategy(files == 1 ? deleteFile() : shiftFiles(files - 1))
                .setConfiguration(this).build();
        if (file == null) {
            // Log4j has already written the reason to the standard error stream.
            throw new IOException();
        }
        file.start();
        addAppender(file);
        application.addAppender(file, null, null);
    }

    private RolloverStrategy shiftFiles(int older) {
        return DefaultRolloverStrategy.newBuilder().withFileIndex("min").withMin("1").withMax(String.valueOf(older))
                .withConfig(this).build();
    }

    /** The strategy of Log4j always keeps at least one older file. */
    private static RolloverStrategy deleteFile() {
        return manager -> new RolloverDescriptionImpl(manager.getFileName(), false, new AbstractAction() {
            @Override
            public boolean execute() throws IOException {
                return Files.deleteIfExists(Path.of(manager.getFileName()));
            }
        }, null);
    }

}
