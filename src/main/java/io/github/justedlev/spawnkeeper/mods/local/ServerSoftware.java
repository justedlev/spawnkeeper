package io.github.justedlev.spawnkeeper.mods.local;

import io.github.justedlev.spawnkeeper.files.ForgeFiles;
import io.github.justedlev.spawnkeeper.model.ServerProfile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/**
 * The type and Minecraft version of a server, to show to the user. Unlike {@link GameSetup}, it also tells servers with
 * plugins apart. An empty string means that a value is not known.
 */
public record ServerSoftware(String type, String minecraftVersion) {

    /** The names of servers based on Paper, as they are in the names of their files. */
    private static final Map<String, String> PAPER_TYPES =
            Map.of("paper", "Paper", "folia", "Folia", "purpur", "Purpur");
    /** A checksum, the Minecraft version, and the file, for example {@code 1.21.8/paper-1.21.8.jar}. */
    private static final Pattern PAPER_FILE = Pattern.compile("\\S+\\t(\\S+)\\t\\S+/([a-z]+)-[^/\\s]+\\.jar\\s*");

    /** Uses only what the server file itself tells. This reads files, so it does not belong on the interface thread. */
    public static ServerSoftware detect(ServerProfile profile) {
        GameSetup setup = ServerSetup.detectCertain(profile);
        String type = setup.loader() == Loader.NONE ? "Vanilla" : setup.loader().title();
        return type.isEmpty() && !ForgeFiles.isRunScript(profile.jarName())
                ? fromPaper(profile, setup.minecraftVersion()) : new ServerSoftware(type, setup.minecraftVersion());
    }

    /** The files of Paper and servers based on it contain a list with the server that they unpack. */
    private static ServerSoftware fromPaper(ServerProfile profile, String knownVersion) {
        try (ZipFile jar = new ZipFile(profile.jarPath().toFile())) {
            Matcher file = PAPER_FILE.matcher(text(jar, "META-INF/versions.list"));
            if (file.matches()) {
                return new ServerSoftware(PAPER_TYPES.getOrDefault(file.group(2), ""), file.group(1));
            }
            // Before Minecraft 1.18, nothing in the files of Paper and Purpur tells them apart.
            return new ServerSoftware("", knownVersion.isEmpty()
                    ? ServerSetup.load(text(jar, "patch.properties").getBytes(StandardCharsets.ISO_8859_1))
                            .getProperty("version", "").trim() : knownVersion);
        } catch (IOException | IllegalArgumentException e) {
            return new ServerSoftware("", knownVersion);
        }
    }

    /**
     * Whether the server writes its world to disk and confirms it when it is asked to. Folia leaves out the command
     * {@code save-all}, and nothing else replaces it. A server of an unknown type is assumed to have it.
     */
    public boolean savesOnRequest() {
        return !type.equals(PAPER_TYPES.get("folia"));
    }

    private static String text(ZipFile jar, String name) throws IOException {
        return Archives.read(jar, name)
                .map(content -> new String(content, StandardCharsets.ISO_8859_1))
                .orElse("");
    }

}
