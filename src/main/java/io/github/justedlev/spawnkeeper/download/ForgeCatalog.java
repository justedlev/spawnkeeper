package io.github.justedlev.spawnkeeper.download;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.justedlev.spawnkeeper.Configuration;
import io.github.justedlev.spawnkeeper.UserException;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Installs Forge servers with the official installers from the
 * <a href="https://maven.minecraftforge.net">Maven repository of Forge</a>.
 */
public final class ForgeCatalog implements ServerSource {

    /** The Minecraft version and the version of Forge. Very old builds and prereleases have other forms. */
    private static final Pattern BUILD = Pattern.compile("(\\d+(?:\\.\\d+)+)-(\\d+(?:\\.\\d+)+)");
    /** Installers for older versions do not create the run scripts that {@code ForgeFiles} needs. */
    private static final String OLDEST = "1.17";

    private final MavenInstallers installers;
    private final URI promotions;
    private final VersionCatalog minecraft;
    private final Downloader downloader;

    /** @param minecraft tells which Java version the Minecraft server needs, because Forge does not */
    public ForgeCatalog(Configuration configuration, VersionCatalog minecraft) {
        this(configuration.forge(), configuration.forgePromotions(), minecraft, configuration.stallTimeout());
    }

    ForgeCatalog(URI repository, URI promotions, VersionCatalog minecraft, Duration stallTimeout) {
        this.downloader = new Downloader(stallTimeout);
        this.installers = new MavenInstallers(downloader, repository, "net/minecraftforge", "forge");
        this.promotions = promotions;
        this.minecraft = minecraft;
    }

    /** Each version stands for its recommended build, or for its newest build if none is recommended. */
    @Override
    public List<Version> versions() throws IOException, InterruptedException, UserException {
        NavigableMap<String, List<String>> builds = installers.versions().stream()
                .map(BUILD::matcher)
                .filter(Matcher::matches)
                .filter(build -> MavenInstallers.BY_NUMBER.compare(build.group(1), OLDEST) >= 0)
                .collect(Collectors.groupingBy(build -> build.group(1), () -> new TreeMap<>(MavenInstallers.BY_NUMBER),
                        Collectors.mapping(build -> build.group(2), Collectors.toList())));
        JsonNode promoted = downloader.json(promotions).path("promos");
        return builds.descendingMap().entrySet().stream().map(entry -> version(entry, promoted)).toList();
    }

    private Version version(Map.Entry<String, List<String>> builds, JsonNode promoted) {
        String id = builds.getKey();
        String recommended = promoted.path(id + "-recommended").asText();
        boolean stable = builds.getValue().contains(recommended);
        // The repository lists the builds in no particular order.
        String build = stable ? recommended : Collections.max(builds.getValue(), MavenInstallers.BY_NUMBER);
        return new Version(id, stable, installers.installer(id + "-" + build));
    }

    @Override
    public Download download(Version version, Path directory, Progress progress)
            throws IOException, InterruptedException, UserException {
        int javaVersion = minecraft.javaVersion(version.id());
        return new Download(installers.install(version.details(), directory, javaVersion, progress), javaVersion);
    }

}
