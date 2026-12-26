package io.github.justedlev.spawnkeeper.server;

import java.util.OptionalDouble;
import java.util.OptionalLong;

/**
 * What a running server uses. A value is empty while it is not known.
 *
 * @param cpu              share of all processors of the computer, from 0 to 1
 * @param memory           bytes of physical memory
 * @param computerDownload bytes per second received by the whole computer, not only by the server
 * @param computerUpload   bytes per second sent by the whole computer, not only by the server
 */
public record ResourceUsage(
        OptionalDouble cpu,
        OptionalLong memory,
        OptionalDouble computerDownload,
        OptionalDouble computerUpload
) {

    public static final ResourceUsage UNKNOWN = new ResourceUsage(OptionalDouble.empty(), OptionalLong.empty(),
            OptionalDouble.empty(), OptionalDouble.empty());

}
