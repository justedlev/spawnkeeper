package io.github.justedlev.spawnkeeper.download;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.justedlev.spawnkeeper.Configuration;
import io.github.justedlev.spawnkeeper.UserException;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** Downloads official servers listed in Mojang's version manifest. */
public final class VersionCatalog implements ServerSource {

    private final URI manifest;
    private final Downloader downloader;

    public VersionCatalog(Configuration configuration) {
        this(configuration.mojang(), configuration.stallTimeout());
    }

    VersionCatalog(URI manifest, Duration stallTimeout) {
        this.manifest = manifest;
        this.downloader = new Downloader(stallTimeout);
    }

    @Override
    public List<Version> versions() throws IOException, InterruptedException, UserException {
        return downloader.json(manifest).path("versions").valueStream()
                .map(node -> new Version(node.path("id").asText(), node.path("type").asText().equals("release"),
                        URI.create(node.path("url").asText())))
                .toList();
    }

    @Override
    public Download download(Version version, Path directory, Progress progress)
            throws IOException, InterruptedException, UserException {
        JsonNode details = downloader.json(version.details());
        JsonNode server = details.path("downloads").path("server");
        if (server.isMissingNode()) {
            throw new UserException("error.download.no-server", version.id());
        }
        // SHA-1 is the only checksum the manifest provides.
        Path jar = downloader.server(URI.create(server.path("url").asText()), directory, server.path("size").asLong(),
                Downloader.checksum("SHA-1", server.path("sha1").asText()), progress);
        return new Download(jar, javaVersion(details));
    }

    /** Returns the major Java version that a version of Minecraft needs, or 0 if unknown. */
    int javaVersion(String id) throws IOException, InterruptedException, UserException {
        Optional<Version> known = versions().stream().filter(version -> version.id().equals(id)).findFirst();
        return known.isPresent() ? javaVersion(downloader.json(known.get().details())) : 0;
    }

    private static int javaVersion(JsonNode details) {
        return details.path("javaVersion").path("majorVersion").asInt(0);
    }

}
