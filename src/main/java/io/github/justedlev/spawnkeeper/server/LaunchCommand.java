package io.github.justedlev.spawnkeeper.server;

import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.ForgeFiles;
import io.github.justedlev.spawnkeeper.model.Arguments;
import io.github.justedlev.spawnkeeper.model.ServerProfile;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class LaunchCommand {

    /** Builds the command as separate arguments, so no shell quoting is involved. */
    public static List<String> of(ServerProfile profile) throws UserException, IOException {
        return of(profile, isWindows());
    }

    /** Builds the command for a certain system, which can be another one than this. */
    public static List<String> of(ServerProfile profile, boolean windows) throws UserException, IOException {
        boolean forge = ForgeFiles.isRunScript(profile.jarName());
        List<String> command = new ArrayList<>();
        command.add(profile.javaPath().isEmpty() ? defaultJava() : profile.javaPath());
        if (forge) {
            // Comes first, so that the memory and other settings of this application win.
            ForgeFiles.userArgumentFile(profile.directoryPath()).ifPresent(file -> command.add("@" + file));
        }
        command.add("-Xms" + profile.minRamMb() + "M");
        command.add("-Xmx" + profile.maxRamMb() + "M");
        command.add("-Dfile.encoding=UTF-8");
        command.add("-Dstdout.encoding=UTF-8");
        command.add("-Dstderr.encoding=UTF-8");
        if (profile.skipOutdatedWarning()) {
            command.add("-DIReallyKnowWhatIAmDoingISwear");
        }
        // Java uses the last value of a repeated option, so the user can override the ones above.
        command.addAll(Arguments.split(profile.javaArguments()));
        if (forge) {
            // Ends with the main class or -jar, so everything after it goes to the server.
            command.add("@" + ForgeFiles.argumentFile(profile.directoryPath(), profile.jarName(), windows));
        } else {
            command.add("-jar");
            command.add(profile.jarName());
        }
        if (!profile.serverWindow()) {
            command.add("nogui");
        }
        command.addAll(Arguments.split(profile.serverArguments()));
        return command;
    }

    public static boolean isWindows() {
        return System.getProperty("os.name").startsWith("Windows");
    }

    /** The Java running this application, or the one on the PATH when the runtime has no launcher. */
    public static String defaultJava() {
        return Stream.of("java", "java.exe")
                .map(executable -> Path.of(System.getProperty("java.home"), "bin", executable))
                .filter(Files::isRegularFile)
                .findFirst()
                .map(Path::toString)
                .orElse("java");
    }

}
