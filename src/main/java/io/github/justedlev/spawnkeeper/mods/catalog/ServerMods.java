package io.github.justedlev.spawnkeeper.mods.catalog;

import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.AppLog;
import io.github.justedlev.spawnkeeper.files.ServerLayout;
import io.github.justedlev.spawnkeeper.server.Server;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.DoubleConsumer;
import java.util.stream.Collectors;

/** Installs, updates, and removes the mods of a server. */
@RequiredArgsConstructor
public final class ServerMods {

    private static final AppLog LOG = AppLog.of(ServerMods.class);

    @Getter
    private final ModCatalog catalog;

    /**
     * What the {@code mods} folder of a server contains.
     *
     * @param updates newer versions by checksum of the installed file
     * @param problem why the catalog could not be asked, or null. The mods are then unknown.
     */
    public record Overview(
            ModTarget target,
            List<InstalledMod> mods,
            Map<String, ModVersion> updates,
            Exception problem
    ) {

        public Optional<ModVersion> update(InstalledMod mod) {
            return Optional.ofNullable(updates.get(mod.entry().sha512()));
        }

    }

    public ClientSync clientSync() {
        return new ClientSync(catalog);
    }

    public Overview load(Server server) throws IOException, InterruptedException, UserException {
        ModTarget target = ModTarget.detect(server.profile());
        List<ModFolder.Entry> entries = folder(server).list();
        try {
            List<InstalledMod> mods = identify(catalog, entries);
            return new Overview(target, mods, updates(target, mods), null);
        } catch (IOException | UserException e) {
            // Without a connection, the files can still be shown and removed.
            return new Overview(target, entries.stream()
                    .map(entry -> new InstalledMod(entry, null, entry.fileName()))
                    .toList(), Map.of(), e);
        }
    }

    static List<InstalledMod> identify(ModCatalog catalog, List<ModFolder.Entry> entries)
            throws IOException, InterruptedException, UserException {
        Map<String, ModVersion> versions = catalog.identify(entries.stream().map(ModFolder.Entry::sha512).toList());
        Map<String, ModProject> projects = catalog.projects(
                versions.values().stream().map(ModVersion::projectId).collect(Collectors.toSet()));
        return entries.stream().map(entry -> {
            ModVersion version = versions.get(entry.sha512());
            String title = Optional.ofNullable(version)
                    .map(known -> projects.get(known.projectId()))
                    .map(ModProject::title)
                    .orElse(entry.fileName());
            return new InstalledMod(entry, version, title);
        }).toList();
    }

    private Map<String, ModVersion> updates(ModTarget target, List<InstalledMod> mods)
            throws IOException, InterruptedException, UserException {
        Map<String, InstalledMod> known = new HashMap<>();
        mods.stream().filter(InstalledMod::isKnown).forEach(mod -> known.put(mod.entry().sha512(), mod));
        Map<String, ModVersion> latest = latest(target, known, known.keySet(), true);
        // Users of a beta get newer betas, and so do mods that have no release.
        Set<String> unstable = new HashSet<>(known.keySet());
        unstable.removeIf(checksum -> latest.containsKey(checksum) && known.get(checksum).version().release());
        latest.putAll(latest(target, known, unstable, false));
        latest.entrySet().removeIf(entry -> !isUpdate(known.get(entry.getKey()).version(), entry.getValue(), target));
        return latest;
    }

    /**
     * Asks for one loader after the other. A mod made for the loader of the server is not replaced with a newer version
     * that is only made for another one.
     */
    private Map<String, ModVersion> latest(ModTarget target, Map<String, InstalledMod> known, Set<String> checksums,
                                           boolean onlyReleases)
            throws IOException, InterruptedException, UserException {
        Map<String, ModVersion> latest = new HashMap<>();
        Set<String> open = new HashSet<>(checksums);
        for (String loader : target.loaderIds()) {
            Map<String, ModVersion> found = catalog.latest(open, target, loader, onlyReleases);
            latest.putAll(found);
            open.removeIf(checksum -> {
                ModVersion current = known.get(checksum).version();
                return current.fits(target) && current.isPreferred(target)
                        || found.containsKey(checksum) && isUpdate(current, found.get(checksum), target);
            });
        }
        return latest;
    }

    private static boolean isUpdate(ModVersion current, ModVersion candidate, ModTarget target) {
        return candidate.projectId().equals(current.projectId()) && !candidate.id().equals(current.id())
                && candidate.side().worksOnServer()
                // After the server changed its Minecraft version, the right file can also be an older one.
                && (!current.fits(target) || candidate.published().isAfter(current.published()));
    }

    public InstallPlan planInstall(Overview overview, List<ModProject> projects)
            throws IOException, InterruptedException, UserException {
        return new InstallPlanner(catalog, overview.target(), overview.mods()).install(projects);
    }

    public InstallPlan planUpdate(Overview overview, Collection<InstalledMod> mods)
            throws IOException, InterruptedException, UserException {
        return new InstallPlanner(catalog, overview.target(), overview.mods())
                .plan(mods.stream().map(overview::update).flatMap(Optional::stream).toList());
    }

    /** The installed mods that need the given one. */
    public static List<InstalledMod> dependents(Overview overview, InstalledMod mod) {
        return !mod.isKnown() ? List.of() : overview.mods().stream()
                .filter(other -> other != mod && other.isKnown() && other.version()
                        .dependencies(ModVersion.Dependency.Type.REQUIRED).stream()
                        .anyMatch(needed -> mod.isProject(needed.projectId()) || needed.matches(mod.version())
                                || QuiltLibraries.replaces(overview.target(), mod.version().projectId(),
                                needed.projectId())))
                .toList();
    }

    /** Downloads everything first, and changes the server only when all files are complete. */
    public void apply(Server server, InstallPlan plan, DoubleConsumer progress) throws Exception {
        for (InstallPlan.Change change : plan.changes()) {
            ModFolder.checkName(change.version().file().name());
        }
        // Fails before the download if the server is running.
        server.whileStopped(() -> null);
        try (Downloads downloads = new Downloads(catalog, plan.size(), progress)) {
            List<ModFolder.Addition> additions = new ArrayList<>();
            List<ModFolder.Entry> removals = new ArrayList<>();
            for (InstallPlan.Change change : plan.changes()) {
                additions.add(downloads.add(change.version().file()));
                change.replaced().forEach(mod -> removals.add(mod.entry()));
            }
            server.whileStopped(() -> {
                if (!ModTarget.detect(server.profile()).equals(plan.target())) {
                    throw new UserException("error.catalog.server-changed");
                }
                folder(server).change(removals, additions, null);
                return null;
            });
        }
        for (InstallPlan.Change change : plan.changes()) {
            String name = change.version().file().name();
            LOG.info(server.profile().logName() + (change.replaced().isEmpty() ? ": installed the mod " + name
                    : ": updated a mod to " + name + " from " + change.replaced().stream()
                    .map(ServerMods::logName)
                    .collect(Collectors.joining(", "))));
        }
    }

    public void remove(Server server, InstalledMod mod) throws Exception {
        server.whileStopped(() -> {
            folder(server).change(List.of(mod.entry()), List.of(), null);
            return null;
        });
        LOG.info(server.profile().logName() + ": removed the mod " + logName(mod));
    }

    /** The log file can become public, so it gets only names that Modrinth has published. */
    private static String logName(InstalledMod mod) {
        return mod.isKnown() && mod.version().file() != null ? mod.version().file().name() : "(unknown to Modrinth)";
    }

    static ModFolder folder(Server server) {
        return new ModFolder(ServerLayout.mods(server.profile().directoryPath()));
    }

    /** Verified files in a temporary folder, which is deleted at the end. */
    static final class Downloads implements AutoCloseable {

        private final ModCatalog catalog;
        private final Path directory = Files.createTempDirectory("spawnkeeper-mods-");
        private final List<Path> files = new ArrayList<>();
        private final long size;
        private final DoubleConsumer progress;
        private long received;

        Downloads(ModCatalog catalog, long size, DoubleConsumer progress) throws IOException {
            this.catalog = catalog;
            this.size = size;
            this.progress = progress;
        }

        ModFolder.Addition add(ModVersion.File file) throws IOException, InterruptedException, UserException {
            // The name from the internet is not used here, so it does not have to be valid yet.
            Path target = next();
            catalog.download(file, target, count -> {
                received += count;
                progress.accept(Math.min(1.0, (double) received / Math.max(1, size)));
            });
            return new ModFolder.Addition(target, file.name());
        }

        Path next() {
            Path file = directory.resolve(files.size() + ".jar");
            files.add(file);
            return file;
        }

        @Override
        public void close() throws IOException {
            for (Path file : files) {
                Files.deleteIfExists(file);
            }
            Files.deleteIfExists(directory);
        }

    }

}
