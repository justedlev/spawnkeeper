package io.github.justedlev.spawnkeeper.ui;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Third-party software in the application. Maven writes the libraries and their versions to a file during the build;
 * the licenses are listed here and in {@code NOTICE}.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class ThirdParty {

    private static final String LIST = "/third-party.txt";
    /** For example: {@code org.openjfx:javafx-base:jar:linux:21.0.13.1:compile}. The operating system is optional. */
    private static final Pattern LIBRARY =
            Pattern.compile("\\s*([\\w.-]+):([\\w.-]+):jar:(?:[\\w.-]+:)?([\\w.-]+):(?:compile|runtime)\\b.*");

    private static final String APACHE = "Apache License 2.0";
    private static final String MIT = "MIT License";
    private static final String FONT = "SIL Open Font License 1.1";
    private static final String GPL = "GNU GPL 2.0 with the Classpath Exception";

    /** Libraries by the group ID of their developer. */
    private static final Map<String, Component> LIBRARIES = Map.ofEntries(
            Map.entry("org.openjfx", new Component("JavaFX", GPL, "https://openjfx.io/", null, List.of())),
            Map.entry("io.github.palexdev", new Component("MaterialFX", "GNU LGPL 3.0",
                    "https://github.com/palexdev/MaterialFX", null, List.of())),
            Map.entry("com.fasterxml.jackson.dataformat", new Component("Jackson TOML", APACHE,
                    "https://github.com/FasterXML/jackson-dataformats-text", null, List.of())),
            Map.entry("com.fasterxml.jackson.core", new Component("Jackson", APACHE,
                    "https://github.com/FasterXML/jackson", null, List.of())),
            Map.entry("com.github.oshi", new Component("OSHI", MIT, "https://github.com/oshi/oshi", null, List.of())),
            Map.entry("net.java.dev.jna", new Component("Java Native Access (JNA)", APACHE,
                    "https://github.com/java-native-access/jna", null, List.of())),
            Map.entry("commons-logging", new Component("Apache Commons Logging", APACHE,
                    "https://commons.apache.org/logging", null, List.of())),
            Map.entry("org.apache.logging.log4j", new Component("Apache Log4j", APACHE,
                    "https://logging.apache.org/log4j/2.x/", null, List.of())),
            Map.entry("org.slf4j", new Component("SLF4J", MIT, "https://www.slf4j.org/", null, List.of())),
            Map.entry("io.vavr", new Component("Vavr", APACHE, "https://github.com/vavr-io/vavr", null, List.of())),
            Map.entry("org.jspecify", new Component("JSpecify", APACHE, "https://github.com/jspecify/jspecify", null,
                    List.of())));

    private static final List<Component> OTHER = List.of(
            new Component("Font Awesome Free", FONT, "https://fontawesome.com/",
                    "third-party.icons", List.of()),
            new Component("Open Sans", APACHE, "https://github.com/googlefonts/opensans",
                    "third-party.font", List.of()),
            new Component("Roboto", APACHE, "https://github.com/googlefonts/roboto-2",
                    "third-party.included-font", List.of()),
            new Component("Comfortaa", FONT, "https://github.com/googlefonts/comfortaa",
                    "third-party.included-font", List.of()),
            new Component("Button by Voxybuns", MIT, "https://uiverse.io/Voxybuns/lucky-fireant-71",
                    "third-party.button", List.of()),
            new Component("Eclipse Temurin", GPL, "https://adoptium.net/", "third-party.java", List.of()));

    /**
     * @param license   an empty string if nobody has added the license here yet
     * @param noteKey   key of a text that explains what this is for, or null
     * @param libraries names and versions
     */
    record Component(String name, String license, String url, String noteKey, List<String> libraries) {
    }

    static List<Component> components() {
        List<Component> components = new ArrayList<>();
        try (InputStream input = ThirdParty.class.getResourceAsStream(LIST)) {
            // An IDE can start the application without the files that Maven generates.
            if (input != null) {
                components.addAll(parse(new String(input.readAllBytes(), StandardCharsets.UTF_8)));
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        components.addAll(OTHER);
        return components;
    }

    static List<Component> parse(String list) {
        // As sets, because JavaFX has a second file for the operating system.
        Map<String, Set<String>> groups = list.lines().map(LIBRARY::matcher).filter(Matcher::matches)
                .collect(Collectors.groupingBy(line -> line.group(1), TreeMap::new, Collectors.mapping(
                        line -> line.group(2) + " " + line.group(3), Collectors.toCollection(LinkedHashSet::new))));
        return groups.entrySet().stream().map(group -> component(group.getKey(), group.getValue())).toList();
    }

    private static Component component(String group, Set<String> libraries) {
        Component known = LIBRARIES.getOrDefault(group, new Component(group, "", "", null, List.of()));
        return new Component(known.name(), known.license(), known.url(), known.noteKey(), List.copyOf(libraries));
    }

}
