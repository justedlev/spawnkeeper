package io.github.justedlev.spawnkeeper.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.ForgeFiles;
import io.vavr.control.Try;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * Everything needed to launch one server.
 *
 * @param jarName         the server's {@code .jar} file, or the run script of Forge and NeoForge; see {@link ForgeFiles}
 * @param javaPath        path of the Java executable, or an empty string for the default one
 * @param javaArguments   additional arguments for Java, as typed by the user; see {@link Arguments}
 * @param serverArguments additional arguments for the server, in the same form
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ServerProfile(String id, String name, String directory, String jarName,
                            int minRamMb, int maxRamMb, String javaPath,
                            String javaArguments, String serverArguments,
                            boolean serverWindow, boolean skipOutdatedWarning, boolean autoRestart) {

    public static final int LOWEST_RAM_MB = 512;
    private static final int LOGGED_ID_LENGTH = 8;
    /** Java options that set the same memory limits as {@link #minRamMb} and {@link #maxRamMb}. */
    private static final List<String> MEMORY_OPTIONS =
            List.of("-Xms", "-Xmx", "-ms", "-mx", "-XX:InitialHeapSize=", "-XX:MaxHeapSize=");

    public ServerProfile {
        javaPath = javaPath == null ? "" : javaPath.trim();
        // Files from versions without custom arguments do not contain them.
        javaArguments = javaArguments == null ? "" : javaArguments.trim();
        serverArguments = serverArguments == null ? "" : serverArguments.trim();
    }

    /** Describes a server that was not in the list before. Forge and NeoForge servers keep their memory limits. */
    public static ServerProfile create(String name, Path jar) {
        Path absolute = jar.toAbsolutePath().normalize();
        int min = 1024;
        int max = 2048;
        if (ForgeFiles.isRunScript(absolute.getFileName().toString())) {
            ForgeFiles.Memory memory = forgeMemory(absolute.getParent());
            // A limit that is set wins over the default value of the other one.
            max = memory.max() != null ? Math.max(LOWEST_RAM_MB, memory.max())
                    : Math.max(max, memory.min() == null ? 0 : memory.min());
            min = Math.min(max, Math.max(LOWEST_RAM_MB, memory.min() == null ? min : memory.min()));
        }
        return new ServerProfile(UUID.randomUUID().toString(), name, absolute.getParent().toString(),
                absolute.getFileName().toString(), min, max, "", "", "", false, false, false);
    }

    private static ForgeFiles.Memory forgeMemory(Path directory) {
        // The limits are only a suggestion, and the user sees them in the settings.
        return Try.of(() -> ForgeFiles.memory(directory))
                .recover(IOException.class, e -> new ForgeFiles.Memory(null, null)).get();
    }

    public ServerProfile withPaths(String newDirectory, String newJavaPath) {
        return new ServerProfile(id, name, newDirectory, jarName, minRamMb, maxRamMb, newJavaPath,
                javaArguments, serverArguments, serverWindow, skipOutdatedWarning, autoRestart);
    }

    /** Identifies the server in the log file, which can become public. The name and the folder can be private. */
    public String logName() {
        String text = String.valueOf(id);
        return "Server " + text.substring(0, Math.min(LOGGED_ID_LENGTH, text.length()));
    }

    public Path directoryPath() {
        return Path.of(directory);
    }

    public Path jarPath() {
        return directoryPath().resolve(jarName);
    }

    public void validate() throws UserException {
        if (name == null || name.isBlank()) {
            throw new UserException("error.name.empty");
        }
        validateMemory(minRamMb, maxRamMb);
        if (!javaPath.isEmpty() && !isFile(javaPath)) {
            throw new UserException("error.java.missing", javaPath);
        }
        for (String argument : Arguments.split(javaArguments)) {
            // Java would silently use the last value, so the memory shown in the settings would be wrong.
            if (MEMORY_OPTIONS.stream().anyMatch(argument::startsWith)) {
                throw new UserException("error.arguments.memory", argument);
            }
        }
        Arguments.split(serverArguments);
    }

    public static void validateMemory(int minRamMb, int maxRamMb) throws UserException {
        if (minRamMb < LOWEST_RAM_MB) {
            throw new UserException("error.ram.low", LOWEST_RAM_MB);
        }
        if (minRamMb > maxRamMb) {
            throw new UserException("error.ram.order");
        }
    }

    private static boolean isFile(String path) {
        return Try.of(() -> Files.isRegularFile(Path.of(path))).recover(InvalidPathException.class, e -> false).get();
    }

}
