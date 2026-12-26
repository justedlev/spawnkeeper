package io.github.justedlev.spawnkeeper.server;

import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalLong;

/**
 * The counters of the system at one moment. They only grow, so usage is the difference between two samples.
 *
 * @param nanos    when the sample was taken, from {@link System#nanoTime()}
 * @param cpu      milliseconds of processor time by process ID; empty if unknown
 * @param memory   bytes of physical memory used now
 * @param received bytes by network adapter; empty if unknown
 * @param sent     bytes by network adapter; empty if unknown
 */
record UsageSample(
        long nanos,
        Map<Long, Long> cpu,
        OptionalLong memory,
        Map<String, Long> received,
        Map<String, Long> sent
) {

    /** @param previous an earlier sample of the same server, or null if this is the first one */
    ResourceUsage since(UsageSample previous, int processors) {
        if (previous == null || nanos <= previous.nanos) {
            return new ResourceUsage(OptionalDouble.empty(), memory, OptionalDouble.empty(), OptionalDouble.empty());
        }
        double seconds = (nanos - previous.nanos) / 1e9;
        OptionalDouble cpuMillis = growth(previous.cpu, cpu);
        return new ResourceUsage(
                cpuMillis.isEmpty() ? cpuMillis
                        // The counters are slightly older than the time of the sample, so the result can exceed 1.
                        : OptionalDouble.of(Math.min(1, cpuMillis.getAsDouble() / 1000 / seconds / processors)),
                memory, perSecond(growth(previous.received, received), seconds),
                perSecond(growth(previous.sent, sent), seconds));
    }

    private static OptionalDouble perSecond(OptionalDouble amount, double seconds) {
        return amount.isEmpty() ? amount : OptionalDouble.of(amount.getAsDouble() / seconds);
    }

    /**
     * How much the counters grew. A process or adapter that appeared in between is left out, because its counter also
     * includes what happened before. A counter that became smaller was reset.
     */
    private static <K> OptionalDouble growth(Map<K, Long> before, Map<K, Long> after) {
        return after.keySet().stream().anyMatch(before::containsKey)
                ? OptionalDouble.of(after.entrySet().stream()
                        .filter(entry -> before.containsKey(entry.getKey()))
                        .mapToLong(entry -> Math.max(0, entry.getValue() - before.get(entry.getKey())))
                        .sum())
                : OptionalDouble.empty();
    }

}
