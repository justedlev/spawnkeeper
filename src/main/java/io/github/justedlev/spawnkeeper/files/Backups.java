package io.github.justedlev.spawnkeeper.files;

import io.github.justedlev.spawnkeeper.UserException;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileSystemLoopException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Zips and restores the world directories of a server.
 *
 * <p>A backup follows links, so it contains the files that the server sees. A restore never does: it moves links like
 * any other file and does not touch what they lead to. Measuring and deleting do not follow links either.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Backups {

    public static final String DIRECTORY = "backups";
    /** Bukkit-based servers keep the other dimensions in separate directories. */
    private static final List<String> DIMENSION_SUFFIXES = List.of("", "_nether", "_the_end");
    private static final long MEGABYTE = 1024 * 1024;
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    private static final String MANUAL_PREFIX = "world-";
    /** The mark of automatic backups. Old ones are deleted without asking, so nothing else may get such a name. */
    private static final String AUTOMATIC_PREFIX = "auto-";
    private static final Pattern AUTOMATIC =
            Pattern.compile(AUTOMATIC_PREFIX + "(\\d{4}-\\d\\d-\\d\\d_\\d\\d-\\d\\d-\\d\\d)(?:-(\\d{1,6}))?\\.zip");
    private static final String REPLACED_PREFIX = "before-restore-";
    private static final Pattern REPLACED_WORLD =
            Pattern.compile(REPLACED_PREFIX + "\\d{4}-\\d\\d-\\d\\d_\\d\\d-\\d\\d-\\d\\d(-\\d+)?");
    private static final Pattern GENERATED = Pattern.compile("(?:" + MANUAL_PREFIX + "|" + AUTOMATIC_PREFIX + "|"
            + REPLACED_PREFIX + ")\\d{4}-\\d\\d-\\d\\d_\\d\\d-\\d\\d-\\d\\d(?:-\\d+)?(?:\\.zip)?");
    private static final String EXTRACTED_PREFIX = ".spawnkeeper-restore-";
    private static final Pattern UNFINISHED_BACKUP =
            Pattern.compile("(world|auto)-\\d{4}-\\d\\d-\\d\\d_\\d\\d-\\d\\d-\\d\\d(-\\d+)?\\.zip\\.tmp");

    public enum Kind {
        /** A zip file that can be restored. */
        ARCHIVE,
        /** A zip file that the schedule created. It can be restored too. */
        AUTOMATIC,
        /** A directory with the world that a restore replaced. */
        REPLACED_WORLD
    }

    /** @param size the bytes that the backup itself uses, without files that links lead to */
    public record Backup(Path file, Kind kind, long size, Instant created) {
    }

    /** When an automatic backup was made, according to its name. Copying a file can change its other times. */
    private record AutomaticBackup(Path file, LocalDateTime time, int number) {
    }

    /** Names a backup in the log file, which can become public. A name that the user chose can be private. */
    public static String logName(Path backup) {
        String name = backup.getFileName().toString();
        return GENERATED.matcher(name).matches() ? name : "(name chosen by the user)";
    }

    /** Returns the existing backups, newest first. This can be slow, because it measures the replaced worlds. */
    public static List<Backup> list(Path serverDirectory) throws IOException {
        Path directory = serverDirectory.resolve(DIRECTORY);
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        List<Backup> backups = new ArrayList<>();
        for (Path file : FileTree.children(directory)) {
            try {
                BasicFileAttributes attributes = FileTree.attributes(file);
                Kind kind = kind(file, attributes);
                if (kind != null) {
                    long size = kind == Kind.REPLACED_WORLD ? FileTree.size(file) : attributes.size();
                    backups.add(new Backup(file, kind, size, attributes.lastModifiedTime().toInstant()));
                }
            } catch (NoSuchFileException e) {
                // It was deleted after the directory was read.
            }
        }
        backups.sort(Comparator.comparing(Backup::created).reversed());
        return backups;
    }

    /**
     * Returns when the newest backup that can be restored was made, or empty if there is none. Unlike {@link #list},
     * this is quick, because it measures nothing.
     */
    public static Optional<Instant> last(Path serverDirectory) throws IOException {
        Path directory = serverDirectory.resolve(DIRECTORY);
        if (!Files.isDirectory(directory)) {
            return Optional.empty();
        }
        Instant last = null;
        for (Path file : FileTree.children(directory)) {
            try {
                BasicFileAttributes attributes = FileTree.attributes(file);
                Kind kind = kind(file, attributes);
                Instant created = attributes.lastModifiedTime().toInstant();
                if (kind != null && kind != Kind.REPLACED_WORLD && (last == null || created.isAfter(last))) {
                    last = created;
                }
            } catch (NoSuchFileException e) {
                // It was deleted after the directory was read.
            }
        }
        return Optional.ofNullable(last);
    }

    /**
     * Deletes a backup permanently. Links in it are deleted themselves, but not what they lead to. Deletes as much as
     * possible, and fails if something is left.
     */
    public static void delete(Path serverDirectory, Path backup) throws IOException, UserException {
        Kind kind;
        try {
            kind = serverDirectory.resolve(DIRECTORY).equals(backup.getParent())
                    ? kind(backup, FileTree.attributes(backup)) : null;
        } catch (NoSuchFileException e) {
            // Something else has deleted it, which is just as good.
            return;
        }
        if (kind == null) {
            throw new UserException("error.backup.unknown", backup);
        }
        if (kind == Kind.REPLACED_WORLD && containsCurrentWorld(serverDirectory, backup)) {
            throw new UserException("error.backup.in-use", backup);
        }
        List<Path> failed = new ArrayList<>();
        FileTree.delete(backup, failed);
        if (!failed.isEmpty()) {
            throw new UserException("error.backup.delete", failed.size(), failed.get(0));
        }
    }

    /** Backs up the world. Fails rather than leaving out something because a link cannot be followed. */
    public static Path create(Path serverDirectory) throws IOException, UserException {
        return create(serverDirectory, MANUAL_PREFIX, LocalDateTime.now());
    }

    /** Backs up the world like {@link #create}, but marks the backup as one that may be deleted automatically. */
    public static Path createAutomatic(Path serverDirectory, LocalDateTime time) throws IOException, UserException {
        return create(serverDirectory, AUTOMATIC_PREFIX, time);
    }

    /** Returns when the last automatic backup was made, or null if there is none. Ignores times in the future. */
    public static Instant lastAutomatic(Path serverDirectory, Clock clock) throws IOException {
        Instant now = clock.instant();
        return automatic(serverDirectory).stream()
                .map(backup -> backup.time().atZone(clock.getZone()).toInstant())
                .filter(time -> !time.isAfter(now))
                .max(Comparator.naturalOrder())
                .orElse(null);
    }

    /**
     * Deletes the oldest automatic backups, and never anything else. Returns how many.
     *
     * @param created the backup that was just made, which always stays
     * @param keep    how many to keep, including the new one
     */
    public static int deleteOldAutomatic(Path serverDirectory, Path created, int keep)
            throws IOException, UserException {
        List<Path> old = automatic(serverDirectory).stream()
                .filter(backup -> !backup.file().equals(created))
                .sorted(Comparator.comparing(AutomaticBackup::time).thenComparing(AutomaticBackup::number).reversed())
                .skip(Math.max(0, keep - 1))
                .map(AutomaticBackup::file)
                .toList();
        UserException problem = null;
        for (Path file : old) {
            try {
                delete(serverDirectory, file);
            } catch (UserException e) {
                problem = problem == null ? e : problem;
            }
        }
        if (problem != null) {
            throw problem;
        }
        return old.size();
    }

    private static List<AutomaticBackup> automatic(Path serverDirectory) throws IOException {
        Path directory = serverDirectory.resolve(DIRECTORY);
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        return FileTree.children(directory).stream()
                .filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                .map(Backups::parseAutomatic)
                .filter(Objects::nonNull)
                .toList();
    }

    /** Returns null if the name is not exactly one that the schedule gives. */
    private static AutomaticBackup parseAutomatic(Path file) {
        Matcher matcher = AUTOMATIC.matcher(file.getFileName().toString());
        if (!matcher.matches()) {
            return null;
        }
        try {
            return new AutomaticBackup(file, LocalDateTime.parse(matcher.group(1), TIMESTAMP),
                    matcher.group(2) == null ? 1 : Integer.parseInt(matcher.group(2)));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Path create(Path serverDirectory, String prefix, LocalDateTime time)
            throws IOException, UserException {
        List<Path> worlds = existingWorlds(serverDirectory);
        if (worlds.isEmpty()) {
            throw new UserException("error.backup.no-world");
        }
        Path directory = Files.createDirectories(serverDirectory.resolve(DIRECTORY));
        deleteLeftovers(directory);
        // Check first, so that a link to a large folder around the world does not fill the disk before it is noticed.
        for (Path world : worlds) {
            checkLinks(world, directory);
        }
        Path target = unused(directory, prefix + time.format(TIMESTAMP), ".zip");
        Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
        try {
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(temporary))) {
                int files = 0;
                for (Path world : worlds) {
                    files += add(zip, serverDirectory, world);
                }
                if (files == 0) {
                    throw new UserException("error.backup.no-world");
                }
            }
            return Files.move(temporary, target);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /**
     * Replaces the current world with a backup. The current world is moved to the backups directory,
     * so the operation can be undone by hand. If it is a link, only the link is moved: the files it leads to stay
     * where they are, and the restored world becomes a normal directory of the server.
     */
    public static void restore(Path serverDirectory, Path backup) throws IOException, UserException {
        replaceWorld(serverDirectory, backup, false);
    }

    /**
     * Restores a backup like {@link #restore}, and then permanently deletes the world that it replaced. Refuses backups
     * that are damaged or do not contain the current world, because nothing could undo restoring the wrong files.
     *
     * @return what could not be deleted of the replaced world. The backup is restored in any case.
     */
    public static List<Path> restoreAndDeleteCurrent(Path serverDirectory, Path backup)
            throws IOException, UserException {
        Path previous = replaceWorld(serverDirectory, backup, true);
        List<Path> failed = new ArrayList<>();
        FileTree.delete(previous, failed);
        return failed;
    }

    /** Returns the name of the main world, which a restore replaces together with the other dimensions. */
    public static String currentWorld(Path serverDirectory) throws IOException, UserException {
        return mainWorld(serverDirectory).getFileName().toString();
    }

    /**
     * Puts the world from a backup in the place of the current one. If this fails, the current world stays.
     *
     * @param strict whether the backup must be complete and contain the current world, and nothing else
     * @return the directory with everything that was replaced
     */
    private static Path replaceWorld(Path serverDirectory, Path backup, boolean strict)
            throws IOException, UserException {
        Path directory = serverDirectory.resolve(DIRECTORY);
        deleteLeftovers(directory);
        // Some drives do not tell how much space is free, which is no reason to refuse.
        OptionalInt entries = checkArchive(backup, StorageUse.free(directory).orElse(Long.MAX_VALUE));
        if (strict && entries.isEmpty()) {
            throw new UserException("error.backup.damaged");
        }
        // Extract first, so a damaged archive leaves the current world untouched.
        Path extracted = Files.createTempDirectory(directory, EXTRACTED_PREFIX);
        try {
            int count = extract(backup, extracted);
            // Reading stops without an error where the next entry is damaged.
            if (strict && count != entries.getAsInt()) {
                throw new UserException("error.backup.damaged");
            }
            if (!containsFile(extracted)) {
                throw new UserException("error.backup.empty");
            }
            List<Path> restored = FileTree.children(extracted);
            if (strict) {
                checkContainsOnlyCurrentWorld(serverDirectory, extracted, restored);
            }
            return swap(serverDirectory, directory, restored);
        } finally {
            // What is left only takes up space, and the next backup or restore tries again. An error here would hide
            // whether the restore was successful.
            FileTree.delete(extracted, new ArrayList<>());
        }
    }

    /** Moves the current world away and the restored one in its place, or undoes everything if a step fails. */
    private static Path swap(Path serverDirectory, Path directory, List<Path> restored)
            throws IOException, UserException {
        List<Path> replaced = new ArrayList<>(existingWorlds(serverDirectory));
        for (Path world : restored) {
            Path current = serverDirectory.resolve(world.getFileName().toString());
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS) && !replaced.contains(current)) {
                replaced.add(current);
            }
        }
        Path previous = Files.createDirectory(
                unused(directory, REPLACED_PREFIX + LocalDateTime.now().format(TIMESTAMP), ""));
        List<Path[]> moved = new ArrayList<>();
        try {
            for (Path world : replaced) {
                move(world, previous.resolve(world.getFileName()), moved);
            }
            for (Path world : restored) {
                move(world, serverDirectory.resolve(world.getFileName().toString()), moved);
            }
            return previous;
        } catch (IOException | RuntimeException e) {
            undo(moved, previous, e);
            throw e;
        }
    }

    /** Moves back as much as possible. A world that cannot be moved back stays in the directory of replaced worlds. */
    private static void undo(List<Path[]> moved, Path previous, Exception failure) {
        for (Path[] paths : moved.reversed()) {
            try {
                Files.move(paths[1], paths[0]);
            } catch (IOException e) {
                failure.addSuppressed(e);
            }
        }
        try {
            // Only deletes it if it is empty.
            Files.deleteIfExists(previous);
        } catch (IOException e) {
            failure.addSuppressed(e);
        }
    }

    /**
     * Checks whether there is enough space to extract an archive.
     *
     * @return the number of entries, or empty if the list of them at the end of the archive is damaged or missing
     */
    static OptionalInt checkArchive(Path archive, long usableSpace) throws IOException, UserException {
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            long size = zip.stream().mapToLong(entry -> Math.max(0, entry.getSize())).sum();
            if (size > usableSpace) {
                throw new UserException("error.backup.space",
                        Math.ceilDiv(size, MEGABYTE), Math.floorDiv(usableSpace, MEGABYTE));
            }
            return OptionalInt.of(zip.size());
        } catch (ZipException e) {
            return OptionalInt.empty();
        }
    }

    /** Any zip file can be in the directory. Overwriting must delete nothing but the world that takes its place. */
    private static void checkContainsOnlyCurrentWorld(Path serverDirectory, Path extracted, List<Path> restored)
            throws IOException, UserException {
        String name = currentWorld(serverDirectory);
        Set<String> worlds = DIMENSION_SUFFIXES.stream().map(suffix -> name + suffix).collect(Collectors.toSet());
        Path main = extracted.resolve(name);
        boolean onlyWorlds = restored.stream()
                .allMatch(path -> worlds.contains(path.getFileName().toString()) && Files.isDirectory(path));
        if (!onlyWorlds || !restored.contains(main) || !containsFile(main)) {
            throw new UserException("error.backup.other-world", name);
        }
    }

    private static void move(Path source, Path target, List<Path[]> moved) throws IOException {
        Files.move(source, target);
        moved.add(new Path[]{source, target});
    }

    /** Returns the directory of the main world, which may not exist. */
    private static Path mainWorld(Path serverDirectory) throws IOException, UserException {
        String name = ServerLayout.worldName(serverDirectory);
        Path world;
        try {
            world = serverDirectory.resolve(name).normalize();
        } catch (InvalidPathException e) {
            throw new UserException("error.backup.level-name", name);
        }
        // Worlds elsewhere, or nested in other directories, are not supported.
        if (!serverDirectory.normalize().equals(world.getParent()) || world.endsWith(DIRECTORY)) {
            throw new UserException("error.backup.level-name", name);
        }
        return world;
    }

    /** Returns the world directories, including links to them and broken links in their place. */
    private static List<Path> existingWorlds(Path serverDirectory) throws IOException, UserException {
        Path world = mainWorld(serverDirectory);
        return DIMENSION_SUFFIXES.stream()
                .map(suffix -> world.resolveSibling(world.getFileName() + suffix))
                .filter(path -> Files.isDirectory(path) || isBrokenLink(path))
                .toList();
    }

    /** Whether the server uses a world in this directory, through a link or through its {@code level-name}. */
    private static boolean containsCurrentWorld(Path serverDirectory, Path directory) throws IOException {
        Path real = directory.toRealPath();
        String name = ServerLayout.worldName(serverDirectory);
        for (String suffix : DIMENSION_SUFFIXES) {
            try {
                if (serverDirectory.resolve(name + suffix).toRealPath().startsWith(real)) {
                    return true;
                }
            } catch (NoSuchFileException | InvalidPathException e) {
                // There is no such world.
            }
        }
        return false;
    }

    /** Returns what kind of backup this is, or null if it is something else. */
    private static Kind kind(Path file, BasicFileAttributes attributes) {
        String name = file.getFileName().toString();
        if (name.endsWith(".zip") && (attributes.isRegularFile() || attributes.isSymbolicLink())) {
            return attributes.isRegularFile() && parseAutomatic(file) != null ? Kind.AUTOMATIC : Kind.ARCHIVE;
        }
        return REPLACED_WORLD.matcher(name).matches() && FileTree.isRealDirectory(attributes)
                ? Kind.REPLACED_WORLD : null;
    }

    private static Path unused(Path directory, String name, String extension) {
        Path candidate = directory.resolve(name + extension);
        for (int i = 2; Files.exists(candidate); i++) {
            candidate = directory.resolve(name + "-" + i + extension);
        }
        return candidate;
    }

    /** Whether this is a link to something that does not exist. Unlike a symbolic link check, it covers junctions. */
    private static boolean isBrokenLink(Path path) {
        return Files.exists(path, LinkOption.NOFOLLOW_LINKS) && !Files.exists(path);
    }

    private static boolean containsFile(Path directory) throws IOException {
        try (Stream<Path> files = Files.walk(directory)) {
            return files.anyMatch(Files::isRegularFile);
        }
    }

    /** Fails if the world has broken links, or links to a directory that contains the world or its backups. */
    private static void checkLinks(Path world, Path backups) throws IOException, UserException {
        UserException[] problem = new UserException[1];
        walk(world, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) throws IOException {
                // The backup would contain all older backups and the unfinished archive itself.
                return Files.isSameFile(dir, backups) ? stop("error.backup.link-loop", dir) : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                return check(file);
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                // Other failures are left to the copying, because a running server may just have deleted the file.
                return e instanceof FileSystemLoopException ? stop("error.backup.link-loop", file) : check(file);
            }

            private FileVisitResult check(Path file) {
                return isBrokenLink(file) ? stop("error.backup.link-broken", file) : FileVisitResult.CONTINUE;
            }

            private FileVisitResult stop(String key, Path link) {
                problem[0] = new UserException(key, link);
                return FileVisitResult.TERMINATE;
            }
        });
        if (problem[0] != null) {
            throw problem[0];
        }
    }

    /** Visits everything in a world, also behind links. A link to a directory around it is reported as a failure. */
    private static void walk(Path world, SimpleFileVisitor<Path> visitor) throws IOException {
        Files.walkFileTree(world, Set.of(FileVisitOption.FOLLOW_LINKS), Integer.MAX_VALUE, visitor);
    }

    /** Returns the number of files added. */
    private static int add(ZipOutputStream zip, Path root, Path world) throws IOException {
        int[] count = new int[1];
        walk(world, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) throws IOException {
                zip.putNextEntry(new ZipEntry(entryName(root, dir) + "/"));
                zip.closeEntry();
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                if (attributes.isSymbolicLink()) {
                    // Only links that cannot be followed get here. This one broke after the check.
                    throw new NoSuchFileException(file.toString());
                }
                // The running server holds an exclusive lock on session.lock and recreates it on start.
                if (attributes.isRegularFile() && !file.endsWith("session.lock")) {
                    zip.putNextEntry(new ZipEntry(entryName(root, file)));
                    Files.copy(file, zip);
                    zip.closeEntry();
                    count[0]++;
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return count[0];
    }

    private static String entryName(Path root, Path path) {
        return root.relativize(path).toString().replace('\\', '/');
    }

    /** Returns the number of entries. */
    private static int extract(Path archive, Path target) throws IOException {
        int count = 0;
        try (InputStream input = Files.newInputStream(archive); ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                Path path = target.resolve(entry.getName()).normalize();
                if (!path.startsWith(target)) {
                    throw new IOException("Unsafe path in archive: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(path);
                } else {
                    Files.createDirectories(path.getParent());
                    try (OutputStream output = Files.newOutputStream(path)) {
                        zip.transferTo(output);
                    }
                }
                count++;
            }
            return count;
        }
    }

    /** Deletes temporary files of a backup or restore that was cut off, for example by a power failure. */
    private static void deleteLeftovers(Path directory) throws IOException {
        List<Path> leftovers;
        try (Stream<Path> files = Files.list(directory)) {
            leftovers = files.filter(file -> {
                String name = file.getFileName().toString();
                return name.startsWith(EXTRACTED_PREFIX) || UNFINISHED_BACKUP.matcher(name).matches();
            }).toList();
        }
        for (Path leftover : leftovers) {
            try {
                deleteRecursively(leftover);
            } catch (IOException e) {
                // It only takes up space, which is no reason to refuse a new backup. The next one tries again.
            }
        }
    }

    private static void deleteRecursively(Path directory) throws IOException {
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path path : (Iterable<Path>) files.sorted(Comparator.reverseOrder())::iterator) {
                Files.deleteIfExists(path);
            }
        }
    }

}
