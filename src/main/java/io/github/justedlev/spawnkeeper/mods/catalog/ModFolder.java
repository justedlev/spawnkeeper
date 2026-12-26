package io.github.justedlev.spawnkeeper.mods.catalog;

import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.Checksums;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** A {@code mods} folder of a server or a client. */
public record ModFolder(Path directory) {

    /** Modrinth finds versions by this checksum. */
    static final String ALGORITHM = "SHA-512";

    private static final Pattern FORBIDDEN = Pattern.compile("[\\p{Cntrl}/\\\\:*?\"<>|]");
    /** Windows opens a device instead of a file for these names, whatever the extension is. */
    private static final Pattern DEVICE = Pattern.compile("(?i)(con|prn|aux|nul|com\\d|lpt\\d) *\\..*");

    public record Entry(String fileName, String sha512) {
    }

    /** A checked file outside the folder, and the name it gets inside. */
    record Addition(Path source, String fileName) {
    }

    /** Returns the mods in the folder. Disabled mods, which have another extension, are left out. */
    List<Entry> list() throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        List<Path> files;
        try (Stream<Path> all = Files.list(directory)) {
            files = all.filter(file -> isMod(file.getFileName().toString()) && Files.isRegularFile(file))
                    .sorted()
                    .toList();
        }
        List<Entry> entries = new ArrayList<>();
        for (Path file : files) {
            entries.add(new Entry(file.getFileName().toString(), checksum(file)));
        }
        return entries;
    }

    private static boolean isMod(String name) {
        return !name.startsWith(".") && name.toLowerCase(Locale.ROOT).endsWith(".jar");
    }

    /** Refuses names that could write outside the folder, or that not every system can store. */
    static void checkName(String name) throws UserException {
        if (!isMod(name) || name.length() > 200 || FORBIDDEN.matcher(name).find() || DEVICE.matcher(name).matches()) {
            throw new UserException("error.catalog.file-name", FORBIDDEN.matcher(name).replaceAll("_"));
        }
    }

    /**
     * Removes and adds mods. If any step fails, the folder gets its previous content back.
     *
     * @param keepIn where the removed files are moved, or null to delete them
     */
    void change(List<Entry> removals, List<Addition> additions, Path keepIn) throws IOException, UserException {
        Set<String> removed = new HashSet<>();
        for (Entry entry : removals) {
            checkUnchanged(entry);
            removed.add(entry.fileName().toLowerCase(Locale.ROOT));
        }
        Files.createDirectories(directory);
        Set<String> added = new HashSet<>();
        for (Addition addition : additions) {
            checkName(addition.fileName());
            // Names that differ only in case are the same file on Windows.
            String name = addition.fileName().toLowerCase(Locale.ROOT);
            if (!added.add(name) || !removed.contains(name)
                    && Files.exists(directory.resolve(addition.fileName()), LinkOption.NOFOLLOW_LINKS)) {
                throw new UserException("error.catalog.file-exists", addition.fileName());
            }
        }

        Path trash = null;
        Map<Path, Path> prepared = new LinkedHashMap<>();
        // Every move that has been made, from the new place to the previous one.
        Map<Path, Path> moved = new LinkedHashMap<>();
        try {
            for (Addition addition : additions) {
                Path temporary = directory.resolve(".spawnkeeper-" + UUID.randomUUID() + ".tmp");
                prepared.put(temporary, directory.resolve(addition.fileName()));
                // Files.createTempFile would make the mod unreadable for a server that runs as another user.
                try (OutputStream output = Files.newOutputStream(temporary, StandardOpenOption.CREATE_NEW)) {
                    Files.copy(addition.source(), output);
                }
            }
            if (!removals.isEmpty()) {
                trash = keepIn != null ? Files.createDirectories(keepIn)
                        : Files.createTempDirectory(directory, ".spawnkeeper-old-");
            }
            for (Entry entry : removals) {
                Path file = directory.resolve(entry.fileName());
                Files.move(file, trash.resolve(entry.fileName()));
                moved.put(trash.resolve(entry.fileName()), file);
            }
            for (Map.Entry<Path, Path> file : prepared.entrySet()) {
                Files.move(file.getKey(), file.getValue());
                moved.put(file.getValue(), file.getKey());
            }
        } catch (IOException | RuntimeException e) {
            undo(moved, e);
            if (trash != null) {
                deleteQuietly(trash);
            }
            throw e;
        } finally {
            for (Path temporary : prepared.keySet()) {
                deleteQuietly(temporary);
            }
        }
        if (trash != null && keepIn == null) {
            for (Entry entry : removals) {
                deleteQuietly(trash.resolve(entry.fileName()));
            }
            deleteQuietly(trash);
        }
    }

    /** The user or another program may have replaced the file after it was shown. */
    private void checkUnchanged(Entry entry) throws IOException, UserException {
        Path file = directory.resolve(entry.fileName());
        if (!Files.isRegularFile(file) || !checksum(file).equals(entry.sha512())) {
            throw new UserException("error.catalog.changed", entry.fileName());
        }
    }

    private static void undo(Map<Path, Path> moved, Exception cause) {
        List<Map.Entry<Path, Path>> steps = new ArrayList<>(moved.entrySet());
        for (int i = steps.size() - 1; i >= 0; i--) {
            try {
                Files.move(steps.get(i).getKey(), steps.get(i).getValue());
            } catch (IOException e) {
                cause.addSuppressed(e);
            }
        }
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            // Loaders ignore these hidden files, and a folder that still contains a mod must stay.
        }
    }

    static String checksum(Path file) throws IOException {
        return Checksums.of(file, ALGORITHM);
    }

}
