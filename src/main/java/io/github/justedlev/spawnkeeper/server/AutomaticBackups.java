package io.github.justedlev.spawnkeeper.server;

import io.github.justedlev.spawnkeeper.model.BackupSchedule;
import lombok.AccessLevel;
import lombok.Getter;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** The automatic backups of one server: their settings and how the last one went. All methods are thread-safe. */
public final class AutomaticBackups {

    /**
     * How the last automatic backup went.
     *
     * @param created the new backup, or null if it failed
     * @param error   why the backup failed or, if there is a new one, why old ones were not deleted. Null if all is well.
     */
    public record Result(Instant time, Path created, Throwable error) {
    }

    /**
     * The last attempt to make an automatic backup.
     *
     * @param time       when it was, or null if there was none
     * @param retryDelay how long to wait before trying again, or null if the attempt did not fail
     */
    record Attempt(Instant time, Duration retryDelay) {
    }

    /** Clocks are often corrected a little. That must not repeat a backup. */
    static final Duration CLOCK_CORRECTION = Duration.ofHours(1);

    @Getter
    private volatile BackupSchedule schedule = BackupSchedule.OFF;
    /** The last result since the application was started or the backups were turned on. Null if there is none. */
    @Getter
    private volatile Result result;
    private volatile boolean working;
    /** Null until {@link BackupScheduler} has looked for existing backups. */
    @Getter(AccessLevel.PACKAGE)
    private volatile Attempt lastAttempt;

    /** Returns the settings of all servers by server ID. */
    static Map<String, BackupSchedule> schedules(List<Server> servers) {
        return servers.stream().collect(Collectors.toMap(
                server -> server.profile().id(), server -> server.automaticBackups().schedule()));
    }

    /** Whether an automatic backup is being made. */
    public boolean isWorking() {
        return working;
    }

    /** Whether the user should look at the last result. */
    public boolean hasProblem() {
        Result last = result;
        return schedule.enabled() && last != null && last.error() != null;
    }

    /**
     * Returns when the next automatic backup is planned. If this is not in the future, the backup is made as soon as
     * the server runs. Empty if automatic backups are off, or if the time is not known yet.
     */
    public Optional<Instant> next(Clock clock) {
        return next(clock.instant(), clock.getZone());
    }

    Optional<Instant> next(Instant now, ZoneId zone) {
        BackupSchedule current = schedule;
        Attempt last = lastAttempt;
        if (!current.enabled()) {
            return Optional.empty();
        }
        Instant since = current.since();
        if (since != null && since.isAfter(now.plus(CLOCK_CORRECTION))) {
            // The clock was wrong at that time. Waiting for it could take years.
            since = null;
        }
        if (last == null) {
            // An existing backup can only move the next one to a later time, never to an earlier one.
            return Optional.ofNullable(since)
                    .map(start -> current.nextAfter(start, zone))
                    .filter(next -> next.isAfter(now));
        }
        boolean changedLater = since != null && (last.time() == null || since.isAfter(last.time()));
        if (last.retryDelay() != null && !changedLater) {
            return Optional.of(last.time().plus(last.retryDelay()));
        }
        Instant previous = changedLater ? since : last.time();
        return Optional.of(previous == null ? now : current.nextAfter(previous, zone));
    }

    void setLastAttempt(Attempt lastAttempt) {
        this.lastAttempt = lastAttempt;
    }

    void setSchedule(BackupSchedule schedule) {
        this.schedule = schedule;
        if (!schedule.enabled()) {
            result = null;
        }
    }

    void setResult(Result result) {
        this.result = result;
    }

    void setWorking(boolean working) {
        this.working = working;
    }

}
