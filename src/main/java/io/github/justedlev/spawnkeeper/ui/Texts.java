package io.github.justedlev.spawnkeeper.ui;

import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.AppLog;
import lombok.Getter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** User interface texts in the selected language. */
public final class Texts {

    private static final AppLog LOG = AppLog.of(Texts.class);
    private static final String DEFAULT = "en";
    private static final Pattern FILE = Pattern.compile("(?:.*/)?messages(?:_(\\w+))?\\.properties");
    private static final SortedMap<String, String> LANGUAGES = findLanguages();

    @Getter
    private final String language;
    @Getter
    private final ResourceBundle bundle;

    /** Uses the closest available language, or English if there is none. */
    public Texts(String language) {
        this.language = closest(language);
        // Without this control, English would fall back to the language of the operating system.
        bundle = ResourceBundle.getBundle("i18n.messages", Locale.forLanguageTag(this.language),
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }

    /** The codes of the languages that have a text file, with their names in that language. */
    public static SortedMap<String, String> languages() {
        return LANGUAGES;
    }

    public String get(String key, Object... arguments) {
        return arguments.length == 0 ? bundle.getString(key) : String.format(bundle.getString(key), arguments);
    }

    /** Returns a short date and time in the time zone of the computer. */
    String dateAndTime(Instant instant) {
        return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(Locale.forLanguageTag(language))
                .format(instant.atZone(ZoneId.systemDefault()));
    }

    /** Returns the message to show for an error, and logs the error because the message has no stack trace. */
    public String describe(Throwable error) {
        LOG.error(error);
        if (error instanceof UserException user) {
            return get(user.key(), user.arguments());
        }
        String type = error.getClass().getSimpleName();
        return get("error.unexpected", error.getMessage() == null ? type : type + ": " + error.getMessage());
    }

    private static String closest(String requested) {
        if (requested == null || LANGUAGES.containsKey(requested)) {
            return requested == null ? DEFAULT : requested;
        }
        String general = Locale.forLanguageTag(requested).getLanguage();
        return LANGUAGES.containsKey(general) ? general : DEFAULT;
    }

    private static SortedMap<String, String> findLanguages() {
        SortedMap<String, String> languages = new TreeMap<>();
        for (String file : textFiles()) {
            Matcher matcher = FILE.matcher(file);
            if (matcher.matches()) {
                String code = matcher.group(1) == null ? DEFAULT : matcher.group(1).replace('_', '-');
                Locale locale = Locale.forLanguageTag(code);
                // Some languages write their own name in lowercase, which looks wrong in a menu.
                String name = locale.getDisplayName(locale);
                languages.put(code, name.substring(0, 1).toUpperCase(locale) + name.substring(1));
            }
        }
        return Collections.unmodifiableSortedMap(languages);
    }

    /** The files are in a jar file, or in a folder when the application is started from an IDE or a test. */
    private static List<String> textFiles() {
        URL english = Texts.class.getResource("/i18n/messages.properties");
        try {
            if (english.openConnection() instanceof JarURLConnection connection) {
                // The class loader shares this jar file, so it must stay open.
                return connection.getJarFile().stream()
                        .map(entry -> entry.getName())
                        .filter(name -> name.startsWith("i18n/"))
                        .toList();
            }
            try (Stream<Path> files = Files.list(Path.of(URI.create(english.toString())).getParent())) {
                return files.map(file -> file.getFileName().toString()).toList();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

}
