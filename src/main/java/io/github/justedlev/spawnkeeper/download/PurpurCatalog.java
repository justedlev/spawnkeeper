package io.github.justedlev.spawnkeeper.download;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.justedlev.spawnkeeper.Configuration;
import io.github.justedlev.spawnkeeper.UserException;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.IntStream;

/** Downloads Purpur servers from the <a href="https://api.purpurmc.org/v2/purpur">Purpur downloads API</a>. */
public final class PurpurCatalog implements ServerSource {

    private final URI service;
    private final VersionCatalog minecraft;
    private final Downloader downloader;

    /** @param minecraft tells which Java version the Minecraft server needs, because Purpur does not */
    public PurpurCatalog(Configuration configuration, VersionCatalog minecraft) {
        this(configuration.purpur(), minecraft, configuration.stallTimeout());
    }

    PurpurCatalog(URI service, VersionCatalog minecraft, Duration stallTimeout) {
        this.service = service;
        this.minecraft = minecraft;
        this.downloader = new Downloader(stallTimeout);
    }

    /**
     * Each version stands for its newest successful build. Versions after the current one of the project are not
     * stable. Only the builds themselves are marked as experimental, which would take a request for each version.
     */
    @Override
    public List<Version> versions() throws IOException, InterruptedException, UserException {
        JsonNode project = downloader.json(service.resolve("v2/purpur"));
        // The service lists the oldest version first.
        List<String> ids = project.path("versions").valueStream().map(JsonNode::asText).toList();
        if (ids.isEmpty()) {
            throw new IOException("Purpur: no versions");
        }
        int current = ids.indexOf(project.at("/metadata/current").asText());
        return IntStream.range(0, ids.size())
                .mapToObj(index -> new Version(ids.get(index), index <= current,
                        service.resolve("v2/purpur/" + Downloader.encode(ids.get(index)) + "/latest")))
                .toList()
                .reversed();
    }

    @Override
    public Download download(Version version, Path directory, Progress progress)
            throws IOException, InterruptedException, UserException {
        JsonNode build = latestBuild(version);
        String md5 = build.path("md5").asText("");
        if (md5.isEmpty()) {
            throw new IOException("Purpur: no checksum in " + version.details());
        }
        int javaVersion = minecraft.javaVersion(version.id());
        // Not "latest/download", which could already be a newer build with another checksum.
        URI file = version.details().resolve(Downloader.encode(build.path("build").asText()) + "/download");
        // MD5 is the only checksum the service provides.
        Path jar = downloader.server(file, directory, 0, Downloader.checksum("MD5", md5), progress);
        return new Download(jar, javaVersion);
    }

    private JsonNode latestBuild(Version version) throws IOException, InterruptedException, UserException {
        JsonNode build;
        try {
            build = downloader.json(version.details());
        } catch (Downloader.StatusException e) {
            if (e.status() != 404) {
                throw e;
            }
            // "latest" leaves out failed and unfinished builds, so it is missing if there are no others.
            UserException failure = new UserException("error.download.no-build", version.id());
            failure.initCause(e);
            throw failure;
        }
        if (!build.path("result").asText().equals("SUCCESS")) {
            throw new UserException("error.download.no-build", version.id());
        }
        return build;
    }

}
