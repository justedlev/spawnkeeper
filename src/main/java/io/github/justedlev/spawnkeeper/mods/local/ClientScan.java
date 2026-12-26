package io.github.justedlev.spawnkeeper.mods.local;

import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.ServerLayout;
import io.github.justedlev.spawnkeeper.model.ServerProfile;
import io.github.justedlev.spawnkeeper.mods.local.GameSetup.Warning;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The mods of a client, compared with those of a server.
 *
 * @param mods     the mods that the server does not have
 * @param existing the mods that the server already has
 * @param damaged  names of the files that cannot be read
 * @param warnings differences between the client and the server
 */
public record ClientScan(
        GameSetup client,
        GameSetup server,
        List<ModFile> mods,
        List<Existing> existing,
        List<String> damaged,
        List<Warning> warnings,
        List<ModFile> serverMods
) {

    /** A mod on both sides, possibly in different versions. */
    public record Existing(ModFile mod, ModFile onServer) {

        public boolean sameVersion() {
            return mod.version().equals(onServer.version());
        }

    }

    record Folder(List<ModFile> mods, List<String> damaged) {
    }

    /** Reads the mods in a client folder. This can take a while. */
    public static ClientScan of(Path chosenFolder, ServerProfile profile)
            throws UserException, IOException, InterruptedException {
        Path directory = ClientFolder.modsDirectory(chosenFolder);
        Path serverDirectory = ServerLayout.mods(profile.directoryPath());
        checkSeparate(directory, serverDirectory);
        GameSetup server = ServerSetup.detect(profile);
        GameSetup client = ClientFolder.setup(directory);
        Folder found = read(directory, server.loader().isKnown() ? server.loader() : client.loader());
        client = client.or(new GameSetup(commonLoader(found.mods()), ""));

        List<ModFile> serverMods = read(serverDirectory, server.loader()).mods();
        List<ModFile> missing = new ArrayList<>();
        List<Existing> existing = new ArrayList<>();
        for (ModFile mod : found.mods()) {
            onServer(mod, serverMods).ifPresentOrElse(other -> existing.add(new Existing(mod, other)),
                    () -> missing.add(mod));
        }
        return new ClientScan(client, server, missing, existing, found.damaged(),
                GameSetup.compare(client, server), serverMods);
    }

    /** The mods that should be selected at first. Of several files with the same mod, the user has to choose one. */
    public List<ModFile> recommended() {
        return mods.stream().filter(mod -> mod.side() == Side.BOTH && !isDuplicate(mod) && fitsServer(mod)).toList();
    }

    public boolean isDuplicate(ModFile mod) {
        return mods.stream().anyMatch(other -> other != mod && other.sharesIdWith(mod));
    }

    /** Whether the mod is made for the loader of the server, as far as both are known. */
    public boolean fitsServer(ModFile mod) {
        return server.loader() == Loader.UNKNOWN || server.loader() == Loader.NONE
                || canLoad(server.loader(), mod);
    }

    private static boolean canLoad(Loader loader, ModFile mod) {
        return mod.loaders().isEmpty() || mod.loaders().stream().anyMatch(loader::loads);
    }

    /** Both can be the same folder, for example through a link. Then copying would change the client. */
    static void checkSeparate(Path clientMods, Path serverMods) throws UserException, IOException {
        if (Files.exists(serverMods) && Files.isSameFile(clientMods, serverMods)) {
            throw new UserException("error.mods.same-folder");
        }
    }

    static Optional<ModFile> onServer(ModFile mod, List<ModFile> serverMods) {
        return serverMods.stream().filter(mod::sharesIdWith).findFirst();
    }

    /** Reads all mods in a folder. Damaged files do not stop it. */
    static Folder read(Path directory, Loader loader) throws IOException, InterruptedException {
        List<ModFile> mods = new ArrayList<>();
        List<String> damaged = new ArrayList<>();
        if (!Files.isDirectory(directory)) {
            return new Folder(mods, damaged);
        }
        List<Path> files;
        try (Stream<Path> stream = Files.list(directory)) {
            files = stream.filter(file -> file.getFileName().toString().endsWith(".jar"))
                    .filter(Files::isRegularFile)
                    .sorted()
                    .toList();
        }
        for (Path file : files) {
            if (Thread.interrupted()) {
                throw new InterruptedException();
            }
            try {
                mods.add(ModReader.read(file, loader));
            } catch (IOException e) {
                damaged.add(file.getFileName().toString());
            }
        }
        mods.sort(Comparator.comparing(ModFile::name, String.CASE_INSENSITIVE_ORDER).thenComparing(ModFile::fileName));
        return new Folder(mods, damaged);
    }

    /** The only loader that can run all of these mods. */
    private static Loader commonLoader(List<ModFile> mods) {
        List<Loader> common = Stream.of(Loader.FABRIC, Loader.FORGE, Loader.NEOFORGE)
                .filter(loader -> mods.stream().allMatch(mod -> canLoad(loader, mod)))
                .toList();
        if (common.isEmpty() && mods.stream().allMatch(mod -> canLoad(Loader.QUILT, mod))) {
            // Quilt also loads mods for Fabric, so only a mod that Fabric cannot load tells them apart.
            return Loader.QUILT;
        }
        return common.size() == 1 ? common.get(0) : Loader.UNKNOWN;
    }

}
