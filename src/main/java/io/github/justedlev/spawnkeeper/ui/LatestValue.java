package io.github.justedlev.spawnkeeper.ui;

import io.github.justedlev.spawnkeeper.server.Server;
import lombok.CustomLog;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.Future;

/**
 * Reads something about the shown server in the background, and again from time to time. Only one reading runs at once.
 * All methods belong to the interface thread.
 */
@CustomLog
final class LatestValue<T> {

    /** Reads the value on a background thread. It should stop when it is interrupted. */
    @FunctionalInterface
    interface Reader<T> {
        T read(Server server) throws Exception;
    }

    /** Identifies a reading, because a stopped one can still report a result. */
    private static final class Reading {
        private Future<?> task;
    }

    private final Background background;
    private final Duration pause;
    private final Reader<T> reader;
    /** The server of the value, or null. */
    private Server server;
    /** Null until it is known. */
    private T value;
    /** Null while nothing is read. */
    private Reading reading;
    private boolean outdated = true;
    private long readAt;

    /** @param pause the time between the end of one reading and the beginning of the next */
    LatestValue(Background background, Duration pause, Reader<T> reader) {
        this.background = background;
        this.pause = pause;
        this.reader = reader;
    }

    /**
     * Reads the value if it is time for it. Call this regularly.
     *
     * @param current the shown server, or null if there is none
     * @param allowed whether the value may be read now. If not, a reading in progress stops, and the next one begins as
     *                soon as it is allowed again. The last value stays.
     */
    void refresh(Server current, boolean allowed) {
        if (current != server) {
            stop();
            server = current;
            value = null;
        }
        if (server == null || !allowed) {
            stop();
        } else if (reading == null && (outdated || System.nanoTime() - readAt >= pause.toNanos())) {
            start();
        }
    }

    Optional<T> get() {
        return Optional.ofNullable(value);
    }

    private void stop() {
        outdated = true;
        if (reading != null) {
            Reading stopped = reading;
            reading = null;
            stopped.task.cancel(true);
        }
    }

    private void start() {
        Reading started = new Reading();
        Server target = server;
        reading = started;
        started.task = background.run(() -> reader.read(target), result -> finish(started, result), error -> {
            if (reading == started) {
                LOG.error(error);
            }
            finish(started, null);
        });
    }

    private void finish(Reading finished, T result) {
        if (reading == finished) {
            reading = null;
            outdated = false;
            readAt = System.nanoTime();
            value = result;
        }
    }

}
