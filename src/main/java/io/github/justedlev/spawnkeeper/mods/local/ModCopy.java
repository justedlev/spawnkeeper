package io.github.justedlev.spawnkeeper.mods.local;

import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.ServerLayout;
import io.github.justedlev.spawnkeeper.server.Server;
import lombok.AccessLevel;
import lombok.CustomLog;
import lombok.NoArgsConstructor;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Copies mods from a client to a server: all of them, or none if something fails. */
@CustomLog
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ModCopy {

    /** Mod loaders only read files that end with .jar, so an unfinished copy is never loaded. */
    private static final String PREFIX = ".spawnkeeper-";
    private static final String SUFFIX = ".part";

    /**
     * What was done.
     *
     * @param skipped mods that were added to the server since the scan, or whose file name is in use there
     */
    public record Result(List<ModFile> copied, List<ModFile> skipped) {
    }

    public static Result copy(Server server, List<ModFile> mods) throws Exception {
        Result result = server.whileStopped(() -> copy(ServerLayout.mods(server.profile().directoryPath()), mods));
        LOG.info(server.profile().logName() + ": mods installed from a client: " + result.copied().size()
                + ", skipped: " + result.skipped().size());
        return result;
    }

    private static Result copy(Path target, List<ModFile> mods)
            throws UserException, IOException, InterruptedException {
        for (ModFile mod : mods) {
            ClientScan.checkSeparate(mod.file().toAbsolutePath().getParent(), target);
            if (!Files.isRegularFile(mod.file())) {
                throw new UserException("error.mods.gone", mod.fileName());
            }
        }
        boolean created = !Files.isDirectory(target);
        if (created) {
            Files.createDirectory(target);
        }
        try {
            deleteLeftovers(target);
            List<ModFile> present = new ArrayList<>(ClientScan.read(target, Loader.UNKNOWN).mods());
            List<ModFile> copied = new ArrayList<>();
            List<ModFile> skipped = new ArrayList<>();
            for (ModFile mod : mods) {
                if (Files.exists(target.resolve(mod.fileName())) || ClientScan.onServer(mod, present).isPresent()) {
                    skipped.add(mod);
                } else {
                    copied.add(mod);
                    present.add(mod);
                }
            }
            copyAll(target, copied);
            return new Result(copied, skipped);
        } catch (Exception e) {
            if (created) {
                delete(target, e);
            }
            throw e;
        }
    }

    static void copyAll(Path target, List<ModFile> mods) throws UserException, IOException {
        Map<Path, Path> parts = new LinkedHashMap<>();
        List<Path> finished = new ArrayList<>();
        try {
            for (ModFile mod : mods) {
                Path part = target.resolve(PREFIX + parts.size() + SUFFIX);
                parts.put(part, target.resolve(mod.fileName()));
                // Gives the copy the usual permissions of a new file. Files.copy to a path would take the client's.
                try (OutputStream output = Files.newOutputStream(part)) {
                    Files.copy(mod.file(), output);
                }
            }
            for (Map.Entry<Path, Path> part : parts.entrySet()) {
                Files.move(part.getKey(), part.getValue());
                finished.add(part.getValue());
            }
        } catch (IOException | RuntimeException e) {
            finished.forEach(file -> delete(file, e));
            parts.keySet().forEach(file -> delete(file, e));
            if (e instanceof FileAlreadyExistsException) {
                throw new UserException("error.mods.exists", e.getMessage());
            }
            throw e;
        }
    }

    /** Deletes parts of a copy that was cut off, for example by a power failure. */
    private static void deleteLeftovers(Path directory) throws IOException {
        try (DirectoryStream<Path> parts = Files.newDirectoryStream(directory, PREFIX + "*" + SUFFIX)) {
            for (Path part : parts) {
                Files.deleteIfExists(part);
            }
        }
    }

    private static void delete(Path file, Exception reason) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            reason.addSuppressed(e);
        }
    }

}
