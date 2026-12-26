package io.github.justedlev.spawnkeeper.mods.local;

import java.nio.file.Path;
import java.util.Collections;
import java.util.Set;

/**
 * A mod file and what it says about itself.
 *
 * @param name         name for the user, or the file name if the mod does not give one
 * @param version      an empty string if it is not known
 * @param loaders      the loaders this file is made for, empty if it does not describe itself as a mod
 * @param ids          the mods in this file
 * @param provided     everything this file makes available, including libraries packed inside it
 * @param dependencies the mods that this file needs on a server
 */
public record ModFile(
        Path file,
        String name,
        String version,
        Set<Loader> loaders,
        Side side,
        Set<String> ids,
        Set<String> provided,
        Set<String> dependencies
) {

    public String fileName() {
        return file.getFileName().toString();
    }

    boolean sharesIdWith(ModFile other) {
        return !Collections.disjoint(ids, other.ids);
    }

}
