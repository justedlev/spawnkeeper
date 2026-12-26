package io.github.justedlev.spawnkeeper.mods.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.justedlev.spawnkeeper.Configuration;
import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.download.Downloader;
import io.github.justedlev.spawnkeeper.files.Checksums;
import io.github.justedlev.spawnkeeper.mods.catalog.ModVersion.Dependency;
import io.vavr.control.Try;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Finds and downloads mods on Modrinth. Its answers are untrusted: ids, names, and addresses are checked. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class ModCatalog {

    /** Not configurable, so that a changed address of the service cannot add other sources of files. */
    private static final URI FILES = URI.create("https://cdn.modrinth.com/");
    /** Modrinth requires a name that identifies the application. It must not say anything about the user. */
    static final String USER_AGENT = "Spawnkeeper";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9]{1,64}");
    private static final Pattern SHA512 = Pattern.compile("[0-9a-f]{128}");
    /** Keeps the addresses of requests with many ids short enough. */
    private static final int BATCH = 100;

    private final URI api;
    private final URI files;
    private final Downloader downloader;

    public ModCatalog(Configuration configuration) {
        this(configuration.modrinth(), FILES, new Downloader(USER_AGENT, configuration.stallTimeout()));
    }

    /** Returns the most relevant mods that run on the server, or the most popular ones for an empty query. */
    public List<ModProject> search(ModTarget target, String query)
            throws IOException, InterruptedException, UserException {
        List<List<String>> facets = List.of(List.of("project_type:mod"),
                target.loaderIds().stream().map(loader -> "categories:" + loader).toList(),
                List.of("versions:" + target.gameVersion()),
                Stream.of(ModSide.values())
                        .filter(ModSide::worksOnServer)
                        .map(side -> "environment:" + side.id())
                        .toList());
        JsonNode result = get("search", Map.of("query", query.trim(), "facets", MAPPER.writeValueAsString(facets),
                "index", query.isBlank() ? "downloads" : "relevance", "limit", "50"));
        return result.path("hits").valueStream()
                .filter(node -> isId(node.path("project_id")))
                .map(node -> project(node, "project_id"))
                .toList();
    }

    Map<String, ModProject> projects(Collection<String> ids) throws IOException, InterruptedException, UserException {
        Map<String, ModProject> projects = new HashMap<>();
        for (List<String> batch : batches(ids)) {
            for (JsonNode node : get("projects", Map.of("ids", MAPPER.writeValueAsString(batch)))) {
                if (isId(node.path("id"))) {
                    projects.put(node.path("id").asText(), project(node, "id"));
                }
            }
        }
        return projects;
    }

    /** Returns the versions of a mod that fit the server and can be installed, best first. */
    List<ModVersion> versions(String projectId, ModTarget target)
            throws IOException, InterruptedException, UserException {
        if (!ID.matcher(projectId).matches()) {
            throw new IOException("Invalid project id");
        }
        JsonNode result = get("project/" + projectId + "/version", Map.of(
                "loaders", MAPPER.writeValueAsString(target.loaderIds()),
                "game_versions", MAPPER.writeValueAsString(List.of(target.gameVersion())),
                "include_changelog", "false"));
        return result.valueStream()
                .map(this::version)
                .flatMap(Optional::stream)
                .filter(version -> version.projectId().equals(projectId) && isInstallable(version, target))
                .sorted(bestFirst(target))
                .toList();
    }

    /** Releases first, then versions made for the loader itself, then the newest. */
    private static Comparator<ModVersion> bestFirst(ModTarget target) {
        return Comparator.comparing(ModVersion::release)
                .thenComparing((ModVersion version) -> version.isPreferred(target))
                .thenComparing(ModVersion::published).reversed();
    }

    Map<String, ModVersion> versions(Collection<String> ids) throws IOException, InterruptedException, UserException {
        Map<String, ModVersion> versions = new HashMap<>();
        for (List<String> batch : batches(ids)) {
            for (JsonNode node : get("versions", Map.of("ids", MAPPER.writeValueAsString(batch)))) {
                version(node).ifPresent(version -> versions.put(version.id(), version));
            }
        }
        return versions;
    }

    /** Recognizes files by their SHA-512 checksums. Unknown files are missing in the result. */
    Map<String, ModVersion> identify(Collection<String> checksums)
            throws IOException, InterruptedException, UserException {
        return byChecksum("version_files", checksums, Map.of());
    }

    /**
     * Returns the newest version for each of the given files, whether or not it is newer than the file.
     *
     * @param loader one of {@link ModTarget#loaderIds()}
     */
    Map<String, ModVersion> latest(Collection<String> checksums, ModTarget target, String loader, boolean onlyReleases)
            throws IOException, InterruptedException, UserException {
        Map<String, Object> options = new HashMap<>(Map.of("loaders", List.of(loader),
                "game_versions", List.of(target.gameVersion())));
        if (onlyReleases) {
            options.put("version_types", List.of("release"));
        }
        Map<String, ModVersion> versions = byChecksum("version_files/update", checksums, options);
        versions.values().removeIf(version -> !isInstallable(version, target));
        return versions;
    }

    private Map<String, ModVersion> byChecksum(String path, Collection<String> checksums, Map<String, Object> options)
            throws IOException, InterruptedException, UserException {
        Map<String, ModVersion> versions = new HashMap<>();
        if (checksums.isEmpty()) {
            return versions;
        }
        Map<String, Object> body = new LinkedHashMap<>(options);
        body.put("hashes", checksums);
        body.put("algorithm", "sha512");
        JsonNode result = send(() -> downloader.post(api.resolve(path), MAPPER.valueToTree(body)));
        for (String checksum : checksums) {
            version(result.path(checksum)).ifPresent(version -> versions.put(checksum, version));
        }
        return versions;
    }

    /** Downloads a mod and verifies its checksum. The target is deleted if this fails. */
    void download(ModVersion.File file, Path target, LongConsumer onReceived)
            throws IOException, InterruptedException, UserException {
        MessageDigest digest = Checksums.digest(ModFolder.ALGORITHM);
        boolean complete = false;
        AtomicLong received = new AtomicLong();
        try (OutputStream output = Files.newOutputStream(target)) {
            send(() -> {
                downloader.fetch(file.uri(), part -> {
                    if (received.addAndGet(part.length) > file.size()) {
                        throw new UserException("error.download.checksum");
                    }
                    output.write(part);
                    digest.update(part);
                    onReceived.accept(part.length);
                });
                return null;
            });
            if (!Checksums.finish(digest).equals(file.sha512())) {
                throw new UserException("error.download.checksum");
            }
            complete = true;
        } finally {
            if (!complete) {
                Files.deleteIfExists(target);
            }
        }
    }

    private static boolean isInstallable(ModVersion version, ModTarget target) {
        return version.file() != null && version.fits(target);
    }

    private static List<List<String>> batches(Collection<String> ids) {
        List<String> valid = ids.stream().filter(id -> ID.matcher(id).matches()).distinct().toList();
        List<List<String>> batches = new ArrayList<>();
        for (int i = 0; i < valid.size(); i += BATCH) {
            batches.add(valid.subList(i, Math.min(i + BATCH, valid.size())));
        }
        return batches;
    }

    private static boolean isId(JsonNode node) {
        return node.isTextual() && ID.matcher(node.asText()).matches();
    }

    private static ModProject project(JsonNode node, String idField) {
        return new ModProject(node.path(idField).asText(), line(node.path("title")), line(node.path("description")),
                line(node.path("author")), node.path("downloads").asLong());
    }

    /** Titles are shown in one line, so line breaks could imitate other texts of the interface. */
    private static String line(JsonNode node) {
        return node.asText("").replaceAll("[\\p{Cntrl}\\u2028\\u2029\\u202A-\\u202E\\u2066-\\u2069]+", " ").trim();
    }

    /** Returns nothing if the version or its mod has no valid id. */
    private Optional<ModVersion> version(JsonNode node) {
        if (!isId(node.path("id")) || !isId(node.path("project_id"))) {
            return Optional.empty();
        }
        List<Dependency> dependencies = node.path("dependencies").valueStream().map(ModCatalog::dependency).toList();
        Instant published = Try.of(() -> Instant.parse(node.path("date_published").asText()))
                .recover(DateTimeParseException.class, e -> Instant.EPOCH)
                .get();
        return Optional.of(new ModVersion(node.path("id").asText(), node.path("project_id").asText(),
                line(node.path("version_number")), strings(node.path("game_versions")), strings(node.path("loaders")),
                ModSide.of(node.path("environment").asText()), node.path("version_type").asText().equals("release"),
                published, dependencies, file(node.path("files")).orElse(null)));
    }

    private static Dependency dependency(JsonNode node) {
        Dependency.Type type = switch (node.path("dependency_type").asText()) {
            case "required" -> Dependency.Type.REQUIRED;
            case "incompatible" -> Dependency.Type.INCOMPATIBLE;
            default -> Dependency.Type.OTHER;
        };
        return new Dependency(id(node.path("project_id")), id(node.path("version_id")), type);
    }

    private static String id(JsonNode node) {
        return isId(node) ? node.asText() : null;
    }

    private static Set<String> strings(JsonNode nodes) {
        return nodes.valueStream().map(JsonNode::asText).collect(Collectors.toSet());
    }

    /**
     * Returns the primary file, or the first one if none is marked, as Modrinth recommends. Returns nothing if this
     * file cannot be verified.
     */
    private Optional<ModVersion.File> file(JsonNode nodes) {
        JsonNode selected = nodes.valueStream()
                .filter(node -> node.path("primary").asBoolean())
                .findFirst()
                .orElse(nodes.path(0));
        String checksum = selected.path("hashes").path("sha512").asText().toLowerCase(Locale.ROOT);
        return Try.of(() -> URI.create(selected.path("url").asText()))
                .map(Optional::of)
                .recover(IllegalArgumentException.class, e -> Optional.empty())
                .get()
                .filter(this::isTrusted)
                .filter(uri -> SHA512.matcher(checksum).matches())
                .map(uri -> new ModVersion.File(selected.path("filename").asText(), uri, checksum,
                        selected.path("size").asLong()));
    }

    private boolean isTrusted(URI uri) {
        return files.getScheme().equals(uri.getScheme()) && files.getAuthority().equals(uri.getAuthority());
    }

    private JsonNode get(String path, Map<String, String> parameters)
            throws IOException, InterruptedException, UserException {
        String query = parameters.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        return send(() -> downloader.json(api.resolve(path + "?" + query)));
    }

    private interface Request<T> {
        T send() throws IOException, InterruptedException, UserException;
    }

    /** Explains errors of Modrinth. Only the host is named, because the address can contain many ids. */
    private <T> T send(Request<T> request) throws IOException, InterruptedException, UserException {
        try {
            return request.send();
        } catch (Downloader.StatusException e) {
            if (e.status() == 429) {
                throw new UserException("error.catalog.limit");
            }
            throw new IOException("HTTP " + e.status() + ": " + e.uri().getHost());
        }
    }

}
