package io.github.justedlev.spawnkeeper.mods.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.justedlev.spawnkeeper.Configuration;
import io.github.justedlev.spawnkeeper.download.Downloader;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Collectors;

/** Imitates the parts of Modrinth that Spawnkeeper uses, on a local web server. */
final class FakeModrinth implements AutoCloseable {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpServer http;
    private final String base;
    private final Map<String, Map<String, Object>> versions = new LinkedHashMap<>();
    private final Map<String, byte[]> files = new HashMap<>();
    final List<String> requests = new CopyOnWriteArrayList<>();
    /** The decoded query of each search. */
    final List<Map<String, String>> searches = new CopyOnWriteArrayList<>();
    final List<String> userAgents = new CopyOnWriteArrayList<>();
    int status = 200;
    /** Answers whose path starts with this stop after their first byte, until this server is closed. */
    volatile String stalled;
    private final CountDownLatch closed = new CountDownLatch(1);

    FakeModrinth() throws IOException {
        http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        base = "http://" + http.getAddress().getAddress().getHostAddress() + ":" + http.getAddress().getPort() + "/";
        http.createContext("/", this::answer);
        http.start();
    }

    ModCatalog catalog() {
        return catalog(Configuration.defaults().stallTimeout());
    }

    ModCatalog catalog(Duration stallTimeout) {
        return new ModCatalog(URI.create(base + "v2/"), URI.create(base),
                new Downloader(ModCatalog.USER_AGENT, stallTimeout));
    }

    /** A version for Fabric and Minecraft 1.21.1. Later calls are published later. */
    Version version(String id, String project) {
        return new Version(id, project);
    }

    static String dependency(String type, String project, String version) {
        return "{\"dependency_type\":\"" + type + "\",\"project_id\":" + quote(project) + ",\"version_id\":"
                + quote(version) + "}";
    }

    private static String quote(String text) {
        return text == null ? "null" : '"' + text + '"';
    }

    final class Version {

        private final Map<String, Object> json = new LinkedHashMap<>();
        private final Map<String, Object> file = new LinkedHashMap<>();
        private final List<Object> dependencies = new ArrayList<>();
        final byte[] content;

        private Version(String id, String project) {
            content = ("content of " + id).getBytes(StandardCharsets.UTF_8);
            files.put(id, content);
            file.put("filename", project + "-" + id + ".jar");
            file.put("url", base + "files/" + id);
            file.put("size", content.length);
            file.put("primary", true);
            file.put("hashes", Map.of("sha512", checksum(content)));
            json.put("id", id);
            json.put("project_id", project);
            json.put("version_number", "v-" + id);
            json.put("loaders", List.of("fabric"));
            json.put("game_versions", List.of("1.21.1"));
            json.put("environment", "client_and_server");
            json.put("version_type", "release");
            json.put("date_published", String.format("2026-01-%02dT10:00:00.5Z", versions.size() + 1));
            json.put("dependencies", dependencies);
            json.put("files", List.of(file));
            versions.put(id, json);
        }

        Version with(String field, Object value) {
            json.put(field, value);
            return this;
        }

        Version file(String field, Object value) {
            file.put(field, value);
            return this;
        }

        Version needs(String type, String project, String version) {
            dependencies.add(read(dependency(type, project, version)));
            return this;
        }

    }

    static String checksum(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-512").digest(content));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonNode read(String json) {
        try {
            return MAPPER.readTree(json);
        } catch (IOException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private void answer(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        requests.add(path);
        userAgents.add(exchange.getRequestHeaders().getFirst("User-Agent"));
        byte[] body = path.startsWith("/files/") ? files.get(path.substring(7))
                : MAPPER.writeValueAsBytes(api(path, exchange));
        exchange.sendResponseHeaders(status, body.length);
        if (stalled != null && path.startsWith(stalled)) {
            exchange.getResponseBody().write(body, 0, 1);
            exchange.getResponseBody().flush();
            awaitClose();
        } else {
            exchange.getResponseBody().write(body);
        }
        exchange.close();
    }

    private void awaitClose() {
        try {
            closed.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private Object api(String path, HttpExchange exchange) throws IOException {
        Map<String, String> query = query(exchange);
        if (path.equals("/v2/search")) {
            searches.add(query);
            return Map.of("hits", versions.values().stream()
                    .map(version -> version.get("project_id"))
                    .distinct()
                    .map(id -> Map.of("project_id", id, "title", "Mod\n" + id, "author", "A", "downloads", 5))
                    .toList());
        } else if (path.equals("/v2/projects")) {
            return ids(query).stream().map(id -> Map.of("id", id, "title", "Mod " + id)).toList();
        } else if (path.equals("/v2/versions")) {
            return ids(query).stream().filter(versions::containsKey).map(versions::get).toList();
        } else if (path.startsWith("/v2/project/")) {
            // Deliberately ignores the requested loader and game version: the client must check them itself.
            String project = path.split("/")[3];
            return versions.values().stream().filter(version -> version.get("project_id").equals(project)).toList();
        }
        JsonNode request = MAPPER.readTree(exchange.getRequestBody());
        boolean update = path.endsWith("/update");
        Map<String, Object> result = new HashMap<>();
        for (JsonNode hash : request.path("hashes")) {
            versions.values().stream()
                    .filter(version -> hasFile(version, hash.asText()))
                    .findFirst()
                    .map(version -> update ? newest(version, request) : version)
                    .ifPresent(version -> result.put(hash.asText(), version));
        }
        return result;
    }

    private Map<String, Object> newest(Map<String, Object> current, JsonNode request) {
        List<Map<String, Object>> all = versions.values().stream()
                .filter(version -> version.get("project_id").equals(current.get("project_id")))
                .filter(version -> !request.has("version_types") || version.get("version_type").equals("release"))
                .filter(version -> ((List<?>) version.get("game_versions"))
                        .contains(request.path("game_versions").path(0).asText()))
                .filter(version -> ((List<?>) version.get("loaders"))
                        .contains(request.path("loaders").path(0).asText()))
                .toList();
        return all.isEmpty() ? null : all.get(all.size() - 1);
    }

    private static boolean hasFile(Map<String, Object> version, String hash) {
        Map<?, ?> file = (Map<?, ?>) ((List<?>) version.get("files")).get(0);
        return ((Map<?, ?>) file.get("hashes")).get("sha512").equals(hash);
    }

    private static List<String> ids(Map<String, String> query) throws IOException {
        return List.of(MAPPER.readValue(query.get("ids"), String[].class));
    }

    private static Map<String, String> query(HttpExchange exchange) {
        String query = exchange.getRequestURI().getRawQuery();
        return query == null ? Map.of() : Arrays.stream(query.split("&"))
                .map(part -> part.split("=", 2))
                .collect(Collectors.toMap(part -> part[0], part -> URLDecoder.decode(part[1], StandardCharsets.UTF_8)));
    }

    @Override
    public void close() {
        closed.countDown();
        http.stop(0);
    }

}
