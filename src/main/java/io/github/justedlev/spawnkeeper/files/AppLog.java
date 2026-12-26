package io.github.justedlev.spawnkeeper.files;

import io.github.justedlev.spawnkeeper.Configuration;
import io.github.justedlev.spawnkeeper.UserException;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.config.Configurator;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Writes what the application does, and its errors, to a file that users can add to a problem report. Each class has a
 * log of its own, whose name is in every line. The messages go through Commons Logging to Log4j, which
 * {@link LogConfiguration} sets up.
 *
 * <p>Such reports are public. Never pass passwords, console commands, server output, player names, network addresses,
 * names of servers, or paths to it. Errors can be passed, because {@link LogFormatter} leaves their messages out.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class AppLog {

    private final Log logger;

    public static AppLog of(Class<?> type) {
        return new AppLog(LogFactory.getLog(type));
    }

    /** Starts to write to files in the given directory and to log uncaught exceptions. */
    public static void start(Path directory, Configuration configuration) {
        start(directory, configuration, configuration.logFileSize());
    }

    static void start(Path directory, Configuration configuration, int maxFileSize) {
        AppLog log = of(AppLog.class);
        Thread.setDefaultUncaughtExceptionHandler((thread, error) ->
                log.logger.error("Uncaught exception", error));
        LogConfiguration log4j = new LogConfiguration(Level.valueOf(configuration.logLevel().name()));
        Configurator.reconfigure(log4j);
        try {
            log4j.writeTo(directory, maxFileSize, configuration.logFiles());
        } catch (IOException | RuntimeException e) {
            // The application works without the file, and the messages still go to the standard error stream.
            log.warn("The log file cannot be written", e);
        }
    }

    /** Logs an error with its stack trace, or only the text key if it is a problem that the user can solve. */
    public void error(Throwable error) {
        if (error instanceof UserException user) {
            // Without a stack trace, the class that found the problem says more than the one that shows it.
            StackTraceElement[] trace = user.getStackTrace();
            AppLog origin = trace.length == 0 ? this : new AppLog(LogFactory.getLog(trace[0].getClassName()));
            origin.info(user.key());
        } else {
            logger.error("Unexpected error", error);
        }
    }

    public void warn(String message) {
        logger.warn(message);
    }

    /** Logs a failure that is not logged elsewhere, with its stack trace unless the user can solve the problem. */
    public void warn(String message, Throwable error) {
        if (error instanceof UserException) {
            warn(message + ": " + reason(error));
        } else {
            logger.warn(message, error);
        }
    }

    public void info(String message) {
        logger.info(message);
    }

    public void debug(String message) {
        logger.debug(message);
    }

    /** Names an error in one line, without private data. */
    public static String reason(Throwable error) {
        return error instanceof UserException user ? user.key() : LogFormatter.describe(error);
    }

}
