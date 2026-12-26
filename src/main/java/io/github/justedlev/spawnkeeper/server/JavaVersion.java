package io.github.justedlev.spawnkeeper.server;

import io.github.justedlev.spawnkeeper.model.ServerProfile;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Stream;

/**
 * Tells the version of the Java that starts a server. It never runs the program, because the user has not started it.
 * Instead, it reads the file {@code release}, which nearly all distributions of Java contain.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class JavaVersion {

    /** Returns, for example, {@code 21.0.5}, or empty if it is not known. */
    public static Optional<String> of(ServerProfile profile) {
        try {
            return read(Path.of(profile.javaPath().isEmpty() ? LaunchCommand.defaultJava() : profile.javaPath()));
        } catch (IOException | IllegalArgumentException e) {
            // InvalidPathException and damaged files are included.
            return Optional.empty();
        }
    }

    private static Optional<String> read(Path executable) throws IOException {
        if (!executable.isAbsolute()) {
            // A program on the PATH, which only the operating system can find reliably.
            return Optional.empty();
        }
        // On Linux, /usr/bin/java is a link to the real one.
        Path bin = executable.toRealPath().getParent();
        // Java 8 can also have its programs in "jre/bin".
        Optional<Path> release = Stream.iterate(bin, Objects::nonNull, Path::getParent)
                .skip(1)
                .limit(2)
                .map(home -> home.resolve("release"))
                .filter(Files::isRegularFile)
                .findFirst();
        if (release.isEmpty()) {
            return Optional.empty();
        }
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(release.get())) {
            properties.load(reader);
        }
        return Optional.of(properties.getProperty("JAVA_VERSION", "").replace("\"", "").trim())
                .filter(version -> !version.isEmpty());
    }

}
