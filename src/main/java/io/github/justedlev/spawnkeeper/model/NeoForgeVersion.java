package io.github.justedlev.spawnkeeper.model;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Derives the Minecraft version from a version of NeoForge.
 *
 * @see <a href="https://docs.neoforged.net/docs/gettingstarted/versioning">NeoForge versioning</a>
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class NeoForgeVersion {

    /**
     * NeoForge 21.1.77 is for Minecraft 1.21.1, and 26.1.0.5 is for 26.1. Test versions for snapshots do not match,
     * because their names are not documented.
     */
    private static final Pattern VERSION = Pattern.compile(
            "(?:(?<old>2[01]\\.\\d+)|(?<full>(?:2[6-9]|[3-9]\\d)\\.\\d+\\.\\d+))\\.\\d+(?:-beta)?");

    /** Returns nothing for a version that does not certainly belong to a release of Minecraft. */
    public static Optional<String> minecraft(String neoForge) {
        return Optional.of(VERSION.matcher(neoForge))
                .filter(Matcher::matches)
                .map(version -> version.group("old") != null ? "1." + version.group("old") : version.group("full"))
                // Minecraft leaves out a patch number of zero.
                .map(version -> version.replaceFirst("^(\\d+\\.\\d+)\\.0$", "$1"));
    }

}
