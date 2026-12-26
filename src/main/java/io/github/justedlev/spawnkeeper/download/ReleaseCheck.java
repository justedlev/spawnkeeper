package io.github.justedlev.spawnkeeper.download;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.justedlev.spawnkeeper.Configuration;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Asks GitHub whether a newer version of Spawnkeeper was released. It never downloads one. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class ReleaseCheck {

    private static final Pattern VERSION = Pattern.compile("(\\d{1,9})\\.(\\d{1,9})\\.(\\d{1,9})");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();
    /** Not "releases/latest": it leaves out prereleases, and all beta versions are marked as prereleases. */
    private final URI releases;
    private final Duration timeLimit;

    public ReleaseCheck(Configuration configuration) {
        this(configuration.releases(), configuration.releaseCheckTimeout());
    }

    /** Whether this is the version of a release, and not of a development build, whose version is null. */
    public static boolean isRelease(String version) {
        return version != null && VERSION.matcher(version).matches();
    }

    /** Returns the newest released version if it is newer than the given one. Sends nothing for other builds. */
    public Optional<String> newerThan(String current) throws IOException, InterruptedException {
        if (!isRelease(current)) {
            return Optional.empty();
        }
        return MAPPER.readTree(get()).valueStream()
                .filter(release -> !release.path("draft").asBoolean())
                .map(release -> release.path("tag_name").asText())
                .filter(tag -> tag.startsWith("v"))
                .map(tag -> tag.substring(1))
                .filter(ReleaseCheck::isRelease)
                .filter(version -> isNewer(version, current))
                .reduce((newest, version) -> isNewer(version, newest) ? version : newest);
    }

    private static boolean isNewer(String version, String other) {
        return Arrays.compare(numbers(version), numbers(other)) > 0;
    }

    private byte[] get() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(releases)
                .header("Accept", "application/vnd.github+json")
                // GitHub requires a name. The default one would also tell the Java version.
                .header("User-Agent", "Spawnkeeper")
                .build();
        CompletableFuture<HttpResponse<byte[]>> answer =
                client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        try {
            // The time limit of a request ends with the headers, so it would not stop a stalled answer.
            HttpResponse<byte[]> response = answer.get(timeLimit.toMillis(), TimeUnit.MILLISECONDS);
            if (response.statusCode() != 200) {
                throw new IOException("HTTP " + response.statusCode() + ": " + releases);
            }
            return response.body();
        } catch (ExecutionException e) {
            throw new IOException(e.getCause());
        } catch (TimeoutException e) {
            throw new IOException("No answer in time: " + releases, e);
        } finally {
            answer.cancel(true);
        }
    }

    private static int[] numbers(String version) {
        Matcher matcher = VERSION.matcher(version);
        if (!matcher.matches()) {
            throw new IllegalArgumentException(version);
        }
        return new int[] {Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)),
                Integer.parseInt(matcher.group(3))};
    }

}
