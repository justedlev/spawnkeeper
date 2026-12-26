package io.github.justedlev.spawnkeeper.files;

import io.github.justedlev.spawnkeeper.UserException;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.layout.AbstractStringLayout;
import org.apache.logging.log4j.core.layout.PatternLayout;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Writes the log with this pattern of Log4j:
 *
 * <pre>%d{yyyy-MM-dd'T'HH:mm:ss.SSSXXX} %5p %pid --- [%15.15t] %-40.40c{1.} : %m%ex%n</pre>
 *
 * <p>Log4j writes the part before the message. The rest is written here, because {@code %ex} would include the messages
 * of errors. They can contain private data, such as a path or a line of a file. Only messages that are known to be
 * harmless stay.
 */
final class LogFormatter extends AbstractStringLayout {

    private static final String START = "%d{yyyy-MM-dd'T'HH:mm:ss.SSSXXX} %5p %pid --- [%15.15t] %-40.40c{1.} : ";

    /** The status of a service, or the number that the system gives when a program cannot be started. */
    private static final Pattern CODE = Pattern.compile(
            "(?:HTTP \\d{3}|(?:CreateProcess |Exec failed, )?error(?:=|: )\\d{1,5})\\b");
    /** Frequent messages of the operating system. */
    private static final Set<String> SYSTEM = Set.of("No space left on device",
            "There is not enough space on the disk", "Input/output error", "Read-only file system",
            "Too many open files", "Connection reset", "Broken pipe");

    /** Would otherwise add the error itself, because the pattern does not contain it. */
    private final PatternLayout start = PatternLayout.newBuilder().setPattern(START).setAlwaysWriteExceptions(false)
            .build();

    LogFormatter() {
        super(StandardCharsets.UTF_8);
    }

    @Override
    public String toSerializable(LogEvent entry) {
        String line = start.toSerializable(entry) + clean(entry.getMessage().getFormattedMessage())
                + System.lineSeparator();
        return entry.getThrown() == null ? line : line + trace(entry.getThrown());
    }

    /** Further lines are indented, so that no text can look like an entry of its own. */
    private static String clean(String message) {
        return String.valueOf(message).replaceAll("\\R", "\n").replaceAll("[\\p{Cntrl}&&[^\n\t]]", "")
                .replace("\n", System.lineSeparator() + "\t");
    }

    private static String trace(Throwable error) {
        StringWriter text = new StringWriter();
        copy(error, new IdentityHashMap<>()).printStackTrace(new PrintWriter(text));
        return text.toString();
    }

    private static Trace copy(Throwable error, Map<Throwable, Trace> known) {
        Trace existing = known.get(error);
        if (existing != null) {
            return existing;
        }
        Trace copy = new Trace(describe(error));
        known.put(error, copy);
        copy.setStackTrace(error.getStackTrace());
        if (error.getCause() != null) {
            copy.initCause(copy(error.getCause(), known));
        }
        for (Throwable suppressed : error.getSuppressed()) {
            copy.addSuppressed(copy(suppressed, known));
        }
        return copy;
    }

    /** Returns the type of the error, and its message only if that cannot contain private data. */
    static String describe(Throwable error) {
        String type = error.getClass().getName();
        String message = error.getMessage();
        if (message == null) {
            return type;
        }
        String harmless = harmless(error, message);
        return type + (harmless == null ? " (message left out)" : ": " + clean(harmless));
    }

    private static String harmless(Throwable error, String message) {
        return switch (error) {
            case UserException user -> user.key();
            // The rest of the message is the path.
            case FileSystemException file -> file.getReason();
            // These describe the code and not the data.
            case NullPointerException e -> message;
            case IndexOutOfBoundsException e -> message;
            case ClassCastException e -> message;
            case MissingResourceException e -> message;
            case NoClassDefFoundError e -> message;
            case OutOfMemoryError e -> message;
            default -> {
                Matcher code = CODE.matcher(message);
                yield code.lookingAt() ? code.group() : SYSTEM.contains(message) ? message : null;
            }
        };
    }

    /** Has the same stack trace as an error, but another description. Java prints the trace in its usual form. */
    private static final class Trace extends Throwable {

        private final String description;

        private Trace(String description) {
            this.description = description;
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }

        @Override
        public String toString() {
            return description;
        }

    }

}
