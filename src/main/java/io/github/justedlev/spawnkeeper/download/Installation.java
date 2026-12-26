package io.github.justedlev.spawnkeeper.download;

import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.AppLog;
import io.github.justedlev.spawnkeeper.files.ServerFiles;
import io.github.justedlev.spawnkeeper.server.LaunchCommand;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Creates a server in an empty directory with an official installer, which runs as a separate process. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class Installation {

    private static final AppLog LOG = AppLog.of(Installation.class);
    private static final String INSTALLER = "installer.jar";
    /** The installer of Forge and NeoForge writes this file itself, with the same content as its output. */
    private static final String INSTALLER_LOG = INSTALLER + ".log";
    private static final String OUTPUT = "installer-output.txt";
    /** Installers do not always delete their temporary files, so they must not be in the folder of the system. */
    private static final String TEMPORARY = "installer-tmp";
    private static final String README = "README.txt";
    private static final int DELETION_ATTEMPTS = 20;
    private static final Duration DELETION_DELAY = Duration.ofMillis(250);
    private static final int SHOWN_LINES = 3;
    private static final int SHOWN_LENGTH = 200;

    /** Downloads the files and runs the installer. */
    interface Steps<T> {
        T run(Installation installation) throws IOException, InterruptedException, UserException;
    }

    /** Finds the file that starts the installed server. */
    interface Finder {
        Optional<Path> find() throws IOException;
    }

    private final Path directory;

    /**
     * Runs the steps in the given directory, which must be empty or missing. If they fail or the thread is interrupted,
     * the installer is stopped and the directory is as before.
     */
    static <T> T create(Path directory, Steps<T> steps) throws IOException, InterruptedException, UserException {
        boolean created = Files.notExists(directory);
        Files.createDirectories(directory);
        // A failure deletes everything in the folder, so nothing else may be there.
        try (Stream<Path> files = Files.list(directory)) {
            if (files.findAny().isPresent()) {
                throw new UserException("error.folder.exists", directory);
            }
        }
        boolean installed = false;
        try {
            T result = steps.run(new Installation(directory));
            installed = true;
            return result;
        } finally {
            if (!installed) {
                discard(directory, created);
            }
        }
    }

    /** Where the installer has to be before it runs. */
    Path installer() {
        return directory.resolve(INSTALLER);
    }

    /**
     * Runs the installer in the directory and deletes its own files afterwards.
     *
     * @param server decides whether the installation was successful, because not every installer reports a failure with
     *               its exit code
     */
    Path run(List<String> arguments, Finder server) throws IOException, InterruptedException, UserException {
        Path output = directory.resolve(OUTPUT);
        Path temporary = Files.createDirectory(directory.resolve(TEMPORARY));
        List<String> command = Stream.concat(Stream.of(LaunchCommand.defaultJava(), "-Djava.awt.headless=true",
                "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8", "-Djava.io.tmpdir=" + TEMPORARY,
                "-jar", INSTALLER), arguments.stream()).toList();
        // Written to a file, because reading from a process cannot be interrupted.
        Process process = new ProcessBuilder(command)
                .directory(directory.toFile())
                .redirectErrorStream(true)
                .redirectOutput(output.toFile())
                .start();
        int exitCode;
        try {
            exitCode = process.waitFor();
        } finally {
            stop(process);
        }
        Path start = exitCode == 0 ? server.find().orElse(null) : null;
        if (start == null) {
            LOG.warn("The server was not installed. Exit code of the installer: " + exitCode);
            throw new UserException("error.install.failed", lastMessages(output));
        }
        // The readme explains how to start the server by hand. It would stay when the user deletes the server, because
        // files with such a name can also belong to the user.
        retry(() -> {
            for (String file : List.of(INSTALLER, INSTALLER_LOG, OUTPUT, README)) {
                Files.deleteIfExists(directory.resolve(file));
            }
            ServerFiles.discard(temporary);
            Files.delete(temporary);
        });
        return start;
    }

    /** Waits until the process has ended, because it could still create files. */
    private static void stop(Process process) {
        if (process.isAlive()) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            process.onExit().join();
        }
    }

    private static String lastMessages(Path output) throws IOException {
        // The constructor replaces damaged characters instead of failing.
        List<String> lines = new String(Files.readAllBytes(output), StandardCharsets.UTF_8).lines()
                .filter(line -> !line.isBlank())
                // Stack traces would hide the messages.
                .filter(line -> !line.matches("\\s+at .*|\\s*\\.\\.\\. \\d+ more"))
                .map(line -> line.length() > SHOWN_LENGTH ? line.substring(0, SHOWN_LENGTH) + "..." : line)
                .toList();
        return lines.isEmpty() ? "-" : lines.stream()
                .skip(Math.max(0, lines.size() - SHOWN_LINES))
                .collect(Collectors.joining("\n"));
    }

    /** The reason of the failure is more useful than a problem here, so that one is only logged. */
    private static void discard(Path directory, boolean created) {
        try {
            retry(() -> {
                ServerFiles.discard(directory);
                if (created) {
                    Files.deleteIfExists(directory);
                }
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            LOG.error(e);
        }
    }

    private interface Deletion {
        void run() throws IOException;
    }

    /** Windows can keep the files of a process in use for a moment after it has ended. */
    private static void retry(Deletion deletion) throws IOException, InterruptedException {
        for (int attempt = 1; ; attempt++) {
            try {
                deletion.run();
                return;
            } catch (IOException e) {
                if (attempt == DELETION_ATTEMPTS) {
                    throw e;
                }
                Thread.sleep(DELETION_DELAY);
            }
        }
    }

}
