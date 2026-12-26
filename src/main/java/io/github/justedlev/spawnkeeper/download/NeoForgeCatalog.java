package io.github.justedlev.spawnkeeper.download;

import io.github.justedlev.spawnkeeper.Configuration;
import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.model.NeoForgeVersion;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Installs NeoForge servers with the official installers from the
 * <a href="https://maven.neoforged.net">Maven repository of NeoForge</a>.
 *
 * <p>Minecraft 1.20.1 is not offered. NeoForge for it is another artifact with other version numbers, and it runs the
 * same mods as Forge.
 */
public final class NeoForgeCatalog implements ServerSource {

    private static final String BETA = "-beta";

    private final MavenInstallers installers;
    private final VersionCatalog minecraft;

    /** @param minecraft tells which Java version the Minecraft server needs, because NeoForge does not */
    public NeoForgeCatalog(Configuration configuration, VersionCatalog minecraft) {
        this(configuration.neoForge(), minecraft, configuration.stallTimeout());
    }

    NeoForgeCatalog(URI repository, VersionCatalog minecraft, Duration stallTimeout) {
        this.installers = new MavenInstallers(new Downloader(stallTimeout), repository, "net/neoforged", "neoforge");
        this.minecraft = minecraft;
    }

    /** Each version stands for its newest stable build, or for its newest beta build if none is stable. */
    @Override
    public List<Version> versions() throws IOException, InterruptedException, UserException {
        NavigableMap<String, List<String>> builds = installers.versions().stream()
                .filter(build -> NeoForgeVersion.minecraft(build).isPresent())
                .collect(Collectors.groupingBy(build -> NeoForgeVersion.minecraft(build).orElseThrow(),
                        () -> new TreeMap<>(MavenInstallers.BY_NUMBER), Collectors.toList()));
        return builds.descendingMap().entrySet().stream()
                .map(entry -> version(entry.getKey(), entry.getValue()))
                .toList();
    }

    private Version version(String id, List<String> builds) {
        List<String> stable = builds.stream().filter(build -> !build.endsWith(BETA)).toList();
        // The repository lists the builds in no particular order.
        String build = Collections.max(stable.isEmpty() ? builds : stable, MavenInstallers.BY_NUMBER);
        return new Version(id, !stable.isEmpty(), installers.installer(build));
    }

    @Override
    public Download download(Version version, Path directory, Progress progress)
            throws IOException, InterruptedException, UserException {
        int javaVersion = minecraft.javaVersion(version.id());
        return new Download(installers.install(version.details(), directory, javaVersion, progress), javaVersion);
    }

}
