package io.github.justedlev.spawnkeeper.files;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.justedlev.spawnkeeper.Configuration;
import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.model.ServerProfile;
import io.github.justedlev.spawnkeeper.ui.Texts;
import org.apache.commons.logging.LogFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class AppLogTest {

    /** The time at the start of each line. */
    private static final String START = "\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{3}(?:Z|[+-]\\d\\d:\\d\\d) ";
    private static final AppLog LOG = AppLog.of(AppLogTest.class);

    @TempDir
    Path directory;

    private LogFile file;

    @AfterEach
    void stop() {
        if (file != null) {
            file.close();
        }
    }

    private void start(String settings) {
        file = LogFile.start(directory, settings);
    }

    private String log() throws IOException {
        return file.read();
    }

    private static void onThread(String name, Runnable work) throws InterruptedException {
        Thread thread = new Thread(work, name);
        thread.start();
        thread.join();
    }

    @Test
    void writesPattern() throws Exception {
        start("");
        onThread("main", () -> LOG.info("Ready"));
        onThread("JavaFX Application Thread", () -> LOG.warn("Careful"));
        long process = ProcessHandle.current().pid();
        List<String> lines = log().lines().toList();
        assertTrue(lines.get(0).matches(START + " INFO " + process + " --- \\[           main] "
                + "i\\.g\\.j\\.s\\.f\\.AppLogTest {21}: Ready"), lines.get(0));
        // Names of threads that are too long lose their beginning.
        assertTrue(lines.get(1).matches(START + " WARN " + process + " --- \\[lication Thread] "
                + "i\\.g\\.j\\.s\\.f\\.AppLogTest {21}: Careful"), lines.get(1));
        assertEquals(2, lines.size());
    }

    @Test
    void writesOnlyChosenLevels() throws IOException {
        start("log.level=warn");
        LOG.debug("detail");
        LOG.info("event");
        LOG.warn("warning");
        LOG.error(new IllegalStateException());
        assertFalse(log().contains("detail") || log().contains("event"), log());
        assertTrue(log().contains("  WARN "), log());
        assertTrue(log().contains(" ERROR "), log());
        stop();
        start("log.level=DEBUG");
        LOG.debug("detail");
        assertTrue(log().contains(" DEBUG "), log());
        stop();
        start("");
        LOG.debug("another");
        assertFalse(log().contains("another"), log());
    }

    @Test
    void keepsMessageWithSeveralLinesTogether() throws IOException {
        start("");
        LOG.info("first\nsecond\r\n2026-01-01T00:00:00.000Z  INFO forged\u001b[31m");
        List<String> lines = log().lines().toList();
        assertTrue(lines.get(0).endsWith(": first"), lines.get(0));
        assertEquals(List.of("\tsecond", "\t2026-01-01T00:00:00.000Z  INFO forged[31m"), lines.subList(1, 3));
    }

    @Test
    void logsShownErrorsWithStackTrace() throws IOException {
        Path data = directory.resolve("100% new/data");
        file = LogFile.start(data);
        IOException error = new IOException("private", new IllegalStateException("private"));
        error.addSuppressed(new AccessDeniedException("private"));
        new Texts("en").describe(error);
        String log = log();
        List<String> lines = log.lines().toList();
        assertTrue(lines.get(0).matches(START
                + "ERROR .* i\\.g\\.j\\.s\\.u\\.Texts +: Unexpected error"),
                log);
        assertEquals("java.io.IOException (message left out)", lines.get(1));
        assertTrue(lines.get(2).startsWith("\tat " + AppLogTest.class.getName() + ".logsShownErrorsWithStackTrace("),
                log);
        assertTrue(log.contains("\tSuppressed: java.nio.file.AccessDeniedException"), log);
        assertTrue(log.contains("Caused by: java.lang.IllegalStateException (message left out)"), log);
        assertFalse(log.contains("private"), log);
    }

    @Test
    void logsUserProblemsWithoutDetails() throws IOException {
        start("");
        new Texts("en").describe(new UserException("error.java.missing", "/home/player/java"));
        String log = log();
        // The class that found the problem, and not the one that shows it.
        assertTrue(log.contains(".AppLogTest" + " ".repeat(21) + ": error.java.missing"), log);
        assertTrue(log.contains(" INFO "), log);
        assertFalse(log.contains("/home/player/java"), log);
        assertFalse(log.contains("\tat "), log);
    }

    /** Real errors of the application whose messages contain private data. */
    @Test
    void leavesPrivateDataOut() throws Exception {
        start("log.level=DEBUG");
        Path properties = directory.resolve("Anna/server.properties");
        Files.createDirectories(properties.getParent());
        Files.writeString(properties, "rcon.password=hunter2\\uZZZZ\n");
        logFailure(() -> PropertiesFile.read(properties));
        logFailure(() -> new ProcessBuilder(directory.resolve("Anna/java").toString()).start());
        logFailure(() -> Files.newInputStream(directory.resolve("Anna/missing")));
        logFailure(() -> new ObjectMapper().readValue("{\"minRamMb\": \"hunter2\"}", ServerProfile.class));
        logFailure(() -> Path.of("hunter2\0"));
        LOG.error(new IOException("HTTP 503: https://Anna:hunter2@192.0.2.7/"));
        LOG.warn("Failed", new UserException("error.jar.missing", "Anna"));
        String log = log();
        for (String secret : List.of("hunter2", "Anna", "192.0.2.7", directory.getFileName().toString())) {
            assertFalse(log.contains(secret), log);
        }
        // What helps to find the reason stays.
        assertTrue(log.contains("java.nio.file.NoSuchFileException"), log);
        assertTrue(Pattern.compile("error(=|: )2").matcher(log).find(), log);
        assertTrue(log.contains("java.io.IOException: HTTP 503"), log);
        assertTrue(log.contains(": Failed: error.jar.missing"), log);
    }

    private static void logFailure(Executable work) {
        LOG.error(assertThrows(Exception.class, work));
    }

    @Test
    void keepsHarmlessMessages() {
        assertEquals("java.nio.file.FileSystemException: The disk is full",
                AppLog.reason(new FileSystemException("/home/player", null, "The disk is full")));
        assertEquals("java.io.IOException: No space left on device",
                AppLog.reason(new IOException("No space left on device")));
        assertEquals("java.lang.NullPointerException: name", AppLog.reason(new NullPointerException("name")));
        assertEquals("java.io.IOException", AppLog.reason(new IOException()));
        assertEquals("error.eula", AppLog.reason(new UserException("error.eula")));
    }

    @Test
    void logsErrorThatCausesItself() throws IOException {
        start("");
        Exception first = new Exception();
        first.initCause(new RuntimeException(first));
        LOG.error(first);
        assertTrue(log().contains("CIRCULAR REFERENCE"), log());
    }

    @Test
    void logsUncaughtExceptions() throws Exception {
        start("");
        onThread("worker", () -> {
            throw new StackOverflowError();
        });
        String log = log();
        assertTrue(log.contains("[         worker] "), log);
        assertTrue(log.contains(": Uncaught exception"), log);
        assertTrue(log.contains("java.lang.StackOverflowError"), log);
    }

    @Test
    void keepsMessagesOfLibrariesOut() throws IOException {
        start("log.level=DEBUG");
        LogFactory.getLog("org.example.Library").error("library");
        assertFalse(log().contains("library"), log());
    }

    @Test
    void limitsSize() throws IOException {
        int limit = 20_000;
        file = new LogFile(directory);
        AppLog.start(directory, Configuration.defaults(), limit);
        for (int i = 0; i < 1000; i++) {
            LOG.info("message " + i);
        }
        assertTrue(log().contains("message 999"));
        List<Path> files;
        try (Stream<Path> list = Files.list(directory)) {
            files = list.filter(path -> path.toString().endsWith(".log")).toList();
        }
        assertEquals(2, files.size());
        for (Path path : files) {
            // A file is replaced after the message that exceeds the limit.
            assertTrue(Files.size(path) < 2 * limit, path + ": " + Files.size(path));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 4})
    void keepsChosenNumberOfFiles(int count) throws IOException {
        // Both signs have a special meaning in the file names of Log4j.
        Path data = directory.resolve("100% ${new}");
        Path settings = Files.writeString(directory.resolve("test.properties"), "log.files=" + count);
        file = new LogFile(data);
        AppLog.start(data, Configuration.load(settings).configuration(), 2000);
        for (int i = 0; i < 200; i++) {
            LOG.info("message " + i);
        }
        try (Stream<Path> list = Files.list(data)) {
            assertEquals(IntStream.range(0, count).mapToObj(i -> "spawnkeeper." + i + ".log").toList(),
                    list.map(path -> path.getFileName().toString()).sorted().toList());
        }
        assertTrue(log().endsWith(": message 199" + System.lineSeparator()), log());
        assertTrue(Files.size(data.resolve("spawnkeeper.0.log")) < 4000);
    }

    @Test
    void continuesFileInOldFormat() throws IOException {
        String old = "2026-01-15 12:00:00 INFO Spawnkeeper 1.0.0\n";
        Files.writeString(directory.resolve("spawnkeeper.0.log"), old);
        start("");
        LOG.info("first");
        stop();
        start("");
        LOG.info("second");
        assertTrue(log().startsWith(old), log());
        assertTrue(log().contains(": first") && log().contains(": second"), log());
    }

    @Test
    void worksWithoutFile() throws IOException {
        Path blocked = Files.createFile(directory.resolve("file"));
        file = new LogFile(directory);
        assertDoesNotThrow(() -> AppLog.start(blocked, Configuration.defaults()));
        assertDoesNotThrow(() -> LOG.error(new IOException("test")));
        assertDoesNotThrow(() -> LOG.info("test"));
    }

    @Test
    void portableVersionLogsToItsFolder() {
        assertEquals(directory.resolve(".spawnkeeper"), AppStorage.inHome(directory).logDirectory());
        assertEquals(directory.toAbsolutePath().resolve("data"), AppStorage.portable(directory).logDirectory());
    }

}
