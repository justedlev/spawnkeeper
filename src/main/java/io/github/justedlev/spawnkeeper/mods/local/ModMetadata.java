package io.github.justedlev.spawnkeeper.mods.local;

import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.dataformat.toml.TomlMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The description of a mod for one loader.
 *
 * @param bundled paths of the libraries that Fabric or Quilt loads from inside the mod
 */
record ModMetadata(
        Loader loader,
        String name,
        String version,
        Side side,
        Set<String> ids,
        Set<String> dependencies,
        Set<String> bundled
) {

    static final String FABRIC_FILE = "fabric.mod.json";
    static final String QUILT_FILE = "quilt.mod.json";
    static final String FORGE_FILE = "META-INF/mods.toml";
    static final String NEOFORGE_FILE = "META-INF/neoforge.mods.toml";

    /** Fabric Loader itself accepts line breaks in texts, so some mods have them. */
    private static final ObjectMapper JSON =
            JsonMapper.builder().enable(JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS).build();
    private static final ObjectMapper TOML = new TomlMapper();

    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_.-]{1,64}");
    private static final int MAX_TEXT_LENGTH = 80;
    /** Parts of the game and the loaders, which are not separate mod files. */
    private static final Set<String> BUILT_IN = Set.of("minecraft", "java", "fabricloader", "fabric-loader",
            "quilt_loader",            "mixinextras", "forge", "neoforge", "fml", "mcp");
    private static final Set<String> BUILT_IN_LANGUAGES = Set.of("javafml", "lowcodefml", "minecraft");
    private static final Set<String> PLATFORM = Set.of("minecraft", "forge", "neoforge");

    static ModMetadata fabric(byte[] content) throws IOException {
        JsonNode mod = JSON.readTree(content);
        Set<String> ids = Stream.concat(Stream.of(mod.path("id")), mod.path("provides").valueStream())
                .map(JsonNode::asText)
                .filter(ModMetadata::isId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> dependencies = mod.path("depends").propertyStream()
                .map(Map.Entry::getKey)
                .filter(id -> isId(id) && !BUILT_IN.contains(id))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> bundled = mod.path("jars").valueStream()
                .map(jar -> jar.path("file").asText())
                .collect(Collectors.toSet());
        return new ModMetadata(Loader.FABRIC, clean(mod.path("name").asText()), clean(mod.path("version").asText()),
                environment(mod.path("environment")), ids, dependencies, bundled);
    }

    static ModMetadata quilt(byte[] content) throws IOException {
        JsonNode mod = JSON.readTree(content);
        JsonNode loader = mod.path("quilt_loader");
        Set<String> ids = Stream.concat(Stream.of(loader.path("id")), loader.path("provides").valueStream())
                .map(ModMetadata::quiltId)
                .filter(ModMetadata::isId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        // A nested list means that any one of several mods is enough, so none of them is certainly needed.
        Set<String> dependencies = loader.path("depends").valueStream()
                .filter(dependency -> !dependency.isArray() && !dependency.path("optional").asBoolean())
                .map(ModMetadata::quiltId)
                .filter(id -> isId(id) && !BUILT_IN.contains(id))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> bundled = loader.path("jars").valueStream().map(JsonNode::asText).collect(Collectors.toSet());
        Side side = switch (mod.path("minecraft").path("environment").asText()) {
            case "*" -> Side.BOTH;
            case "client" -> Side.CLIENT;
            case "dedicated_server" -> Side.SERVER;
            default -> Side.UNKNOWN;
        };
        return new ModMetadata(Loader.QUILT, clean(loader.path("metadata").path("name").asText()),
                clean(loader.path("version").asText()), side, ids, dependencies, bundled);
    }

    /** An id is a text or a field of an object, and can start with the group of the mod and a colon. */
    private static String quiltId(JsonNode node) {
        String id = node.isObject() ? node.path("id").asText() : node.asText();
        return id.substring(id.indexOf(':') + 1);
    }

    /** A missing environment allows both sides, but often only means that the author did not think about it. */
    private static Side environment(JsonNode environment) {
        Set<String> values = new LinkedHashSet<>();
        if (environment.isTextual()) {
            values.add(environment.asText());
        }
        environment.forEach(value -> values.add(value.asText()));
        if (values.contains("*") || values.containsAll(Set.of("client", "server"))) {
            return Side.BOTH;
        }
        if (values.equals(Set.of("client"))) {
            return Side.CLIENT;
        }
        return values.equals(Set.of("server")) ? Side.SERVER : Side.UNKNOWN;
    }

    /** Reads {@code mods.toml} or {@code neoforge.mods.toml}. */
    static ModMetadata forge(byte[] content, boolean neoForgeFile, String jarVersion) throws IOException {
        JsonNode root = TOML.readTree(content);
        String name = "";
        String version = "";
        Set<String> ids = new LinkedHashSet<>();
        Set<String> dependencies = new LinkedHashSet<>();
        List<Side> sides = new ArrayList<>();
        boolean needsForge = false;
        boolean needsNeoForge = neoForgeFile;
        for (JsonNode mod : root.path("mods")) {
            String id = mod.path("modId").asText();
            addId(ids, id);
            if (name.isEmpty()) {
                name = clean(mod.path("displayName").asText());
                version = clean(mod.path("version").asText().replace("${file.jarVersion}", jarVersion));
            }
            JsonNode required = root.path("dependencies").path(id);
            for (JsonNode dependency : required) {
                String other = dependency.path("modId").asText();
                needsForge |= other.equals("forge");
                needsNeoForge |= other.equals("neoforge");
                if (isRequired(dependency) && !side(dependency).equals("CLIENT")) {
                    addId(dependencies, other);
                }
            }
            sides.add(forgeSide(mod, required));
        }
        String language = root.path("modLoader").asText();
        if (!BUILT_IN_LANGUAGES.contains(language)) {
            // Mods in other languages, such as Kotlin, do not always repeat this in their dependencies.
            addId(dependencies, language);
        }
        dependencies.removeAll(BUILT_IN);
        dependencies.removeAll(ids);
        Side side = root.path("clientSideOnly").asBoolean() ? Side.CLIENT : Side.of(sides);
        // The first versions of NeoForge used the same file name as Forge.
        Loader loader = needsNeoForge && !needsForge ? Loader.NEOFORGE : Loader.FORGE;
        return new ModMetadata(neoForgeFile ? Loader.NEOFORGE : loader, name, version, side, ids, dependencies,
                Set.of());
    }

    private static boolean isRequired(JsonNode dependency) {
        JsonNode type = dependency.path("type");
        return type.isMissingNode() ? dependency.path("mandatory").asBoolean(true)
                : type.asText().equalsIgnoreCase("required");
    }

    /**
     * These files have no field for the side of a mod, only hints. The side of a dependency on the game counts only if
     * it is one side: BOTH is the default and part of the template, so mods for the client have it too.
     */
    private static Side forgeSide(JsonNode mod, JsonNode dependencies) {
        Set<Side> hints = new LinkedHashSet<>();
        switch (mod.path("displayTest").asText()) {
            case "MATCH_VERSION" -> hints.add(Side.BOTH);
            case "IGNORE_SERVER_VERSION" -> hints.add(Side.SERVER);
            case "IGNORE_ALL_VERSION" -> hints.add(Side.CLIENT);
            default -> { }
        }
        Set<String> platform = dependencies.valueStream()
                .filter(dependency -> PLATFORM.contains(dependency.path("modId").asText()))
                .map(ModMetadata::side)
                .collect(Collectors.toSet());
        if (platform.equals(Set.of("CLIENT"))) {
            hints.add(Side.CLIENT);
        } else if (platform.equals(Set.of("SERVER"))) {
            hints.add(Side.SERVER);
        }
        // Hints that contradict each other are no better than none.
        return hints.size() == 1 ? hints.iterator().next() : Side.UNKNOWN;
    }

    private static String side(JsonNode dependency) {
        return dependency.path("side").asText("BOTH").toUpperCase(Locale.ROOT);
    }

    private static void addId(Set<String> ids, String id) {
        if (isId(id)) {
            ids.add(id);
        }
    }

    private static boolean isId(String text) {
        return ID.matcher(text).matches();
    }

    /** Keeps texts from mods from filling the window or breaking lines. */
    private static String clean(String text) {
        String line = text.replaceAll("[\\p{Cntrl}\\p{Cf}\\s]+", " ").trim();
        return line.length() > MAX_TEXT_LENGTH ? line.substring(0, MAX_TEXT_LENGTH) + "..." : line;
    }

}
