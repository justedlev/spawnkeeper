package io.github.justedlev.spawnkeeper.mods.catalog;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * One published version of a mod.
 *
 * @param file the file to install, or null if the version has none that can be verified
 */
public record ModVersion(
        String id,
        String projectId,
        String number,
        Set<String> gameVersions,
        Set<String> loaders,
        ModSide side,
        boolean release,
        Instant published,
        List<Dependency> dependencies,
        File file
) {

    /** The name comes from the internet, so it is only used through {@link ModFolder}. */
    public record File(String name, URI uri, String sha512, long size) {
    }

    /** At least one of the ids can be null. */
    public record Dependency(String projectId, String versionId, Type type) {

        public enum Type {
            REQUIRED, INCOMPATIBLE, OTHER
        }

        boolean matches(ModVersion version) {
            return versionId != null ? versionId.equals(version.id()) : version.projectId().equals(projectId);
        }

    }

    boolean fits(ModTarget target) {
        return target.loaderIds().stream().anyMatch(loaders::contains) && gameVersions.contains(target.gameVersion());
    }

    /** Whether the author made this version for the loader of the server itself, not only for one it also supports. */
    boolean isPreferred(ModTarget target) {
        return loaders.contains(target.loaderIds().get(0));
    }

    List<Dependency> dependencies(Dependency.Type type) {
        return dependencies.stream().filter(dependency -> dependency.type() == type).toList();
    }

}
