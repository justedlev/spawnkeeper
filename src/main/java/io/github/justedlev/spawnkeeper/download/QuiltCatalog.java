package io.github.justedlev.spawnkeeper.download;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.justedlev.spawnkeeper.Configuration;
import io.github.justedlev.spawnkeeper.UserException;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Installs Quilt servers with the official installer, which <a href="https://meta.quiltmc.org">Quilt Meta</a> lists.
 * The installer downloads the newest stable Quilt loader and its libraries, and creates the file that starts them.
 */
public final class QuiltCatalog implements ServerSource {

    private static final String LAUNCHER = "quilt-server-launch.jar";

    private final URI service;
    private final VersionCatalog minecraft;
    private final Downloader downloader;

    /** @param minecraft provides the Minecraft server, which Quilt starts */
    public QuiltCatalog(Configuration configuration, VersionCatalog minecraft) {
        this(configuration.quilt(), minecraft, configuration.stallTimeout());
    }

    QuiltCatalog(URI service, VersionCatalog minecraft, Duration stallTimeout) {
        this.service = service;
        this.minecraft = minecraft;
        this.downloader = new Downloader(stallTimeout);
    }

    /** The same installer is used for every version. */
    @Override
    public List<Version> versions() throws IOException, InterruptedException, UserException {
        URI installers = service.resolve("v3/versions/installer");
        return downloader.json(service.resolve("v3/versions/game")).valueStream()
                .map(node -> new Version(node.path("version").asText(), node.path("stable").asBoolean(), installers))
                .toList();
    }

    @Override
    public Download download(Version version, Path directory, Progress progress)
            throws IOException, InterruptedException, UserException {
        Version game = minecraft.versions().stream()
                .filter(item -> item.id().equals(version.id()))
                .findFirst()
                .orElseThrow(() -> new UserException("error.download.no-server", version.id()));
        JsonNode installer = newest(downloader.json(version.details()));
        return Installation.create(directory, installation -> {
            // The installer could download Minecraft too, but it would not notice a damaged file.
            Download server = minecraft.download(game, directory, progress);
            downloader.file(URI.create(installer.path("url").asText()), installation.installer(),
                    installer.path("file_size").asLong(),
                    Downloader.checksum("SHA-256", installer.path("hashes").path("sha256").asText()), progress);
            progress.installing();
            // The exit code is 0 even after a failure. The launcher is created last, when all libraries are there.
            Path launcher = directory.resolve(LAUNCHER);
            Path start = installation.run(List.of("install", "server", version.id(), "--install-dir=."),
                    () -> Optional.of(launcher).filter(Files::isRegularFile));
            return new Download(start, server.javaVersion());
        });
    }

    /** The service lists the newest version first. */
    private static JsonNode newest(JsonNode installers) throws IOException {
        return installers.valueStream()
                .filter(node -> !node.path("version").asText().contains("-"))
                .findFirst()
                .orElseThrow(() -> new IOException("Quilt: no stable installer"));
    }

}
