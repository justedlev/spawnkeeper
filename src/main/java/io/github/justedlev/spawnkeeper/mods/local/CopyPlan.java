package io.github.justedlev.spawnkeeper.mods.local;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What to copy for a selection of mods.
 *
 * @param selected     the mods that the user selected
 * @param dependencies other mods that these need
 * @param missing      needed mods that neither the client nor the server has, with the names of the mods that need them
 * @param conflicts    names of mods that would be copied more than once, in different files
 */
public record CopyPlan(
        List<ModFile> selected,
        List<ModFile> dependencies,
        Map<String, Set<String>> missing,
        Set<String> conflicts
) {

    public static CopyPlan of(ClientScan scan, Collection<ModFile> selection) {
        Set<ModFile> selected = new LinkedHashSet<>(selection);
        Set<ModFile> all = new LinkedHashSet<>(selected);
        Set<String> available = Stream.concat(scan.serverMods().stream(), selected.stream())
                .flatMap(mod -> mod.provided().stream())
                .collect(Collectors.toCollection(TreeSet::new));
        Map<String, Set<String>> missing = new TreeMap<>();
        Deque<ModFile> open = new ArrayDeque<>(selected);
        while (!open.isEmpty()) {
            ModFile mod = open.remove();
            for (String id : mod.dependencies()) {
                if (available.contains(id)) {
                    continue;
                }
                provider(scan, id).ifPresentOrElse(provider -> {
                    all.add(provider);
                    available.addAll(provider.provided());
                    open.add(provider);
                }, () -> missing.computeIfAbsent(id, key -> new TreeSet<>()).add(mod.name()));
            }
        }
        List<ModFile> dependencies = all.stream().filter(mod -> !selected.contains(mod)).toList();
        return new CopyPlan(List.copyOf(selected), dependencies, missing, conflicts(all));
    }

    public List<ModFile> files() {
        Set<ModFile> files = new LinkedHashSet<>(selected);
        files.addAll(dependencies);
        return List.copyOf(files);
    }

    /** Prefers the mod itself over a copy packed inside another one, and then mods that belong on a server. */
    private static Optional<ModFile> provider(ClientScan scan, String id) {
        return scan.mods().stream()
                .filter(mod -> mod.provided().contains(id))
                .min(Comparator.comparing((ModFile mod) -> !mod.ids().contains(id))
                        .thenComparing(mod -> !scan.fitsServer(mod))
                        .thenComparing(mod -> mod.side() == Side.CLIENT));
    }

    private static Set<String> conflicts(Collection<ModFile> mods) {
        return mods.stream()
                .filter(mod -> mods.stream().anyMatch(other -> other != mod && other.sharesIdWith(mod)))
                .map(ModFile::name)
                .collect(Collectors.toCollection(TreeSet::new));
    }

}
