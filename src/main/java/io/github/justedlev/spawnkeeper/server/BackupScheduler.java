package io.github.justedlev.spawnkeeper.server;

import io.github.justedlev.spawnkeeper.files.Backups;
import io.github.justedlev.spawnkeeper.server.AutomaticBackups.Attempt;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Makes the automatic backups that are due.
 *
 * <p>Only running servers are backed up: the world of a stopped server does not change, and equal copies would push out
 * useful ones. A backup that became due while the server or the application was not running is made once, as soon as the
 * server runs. This is the same for an interval and for set times: a backup at an unusual time is better than none, for
 * example if the computer is always off at the set time.
 *
 * <p>Servers that cannot be backed up while they run are skipped, because every attempt would fail.
 */
@CustomLog
@RequiredArgsConstructor
public final class BackupScheduler {

    private final Clock clock;
    /** How long to wait after a failure, so that a full disk does not cause one attempt after another. */
    private final Duration retryDelay;
    private final AtomicBoolean checking = new AtomicBoolean();

    /**
     * Backs up the servers that are due, one after another, and returns when this is finished. Call it regularly outside
     * the interface thread. Does nothing if the previous call is still working.
     */
    public void check(List<Server> servers) throws InterruptedException {
        if (!checking.compareAndSet(false, true)) {
            return;
        }
        try {
            for (Server server : servers) {
                check(server);
            }
        } finally {
            checking.set(false);
        }
    }

    private void check(Server server) throws InterruptedException {
        AutomaticBackups automatic = server.automaticBackups();
        if (!automatic.schedule().enabled()) {
            return;
        }
        Instant now = clock.instant();
        boolean running = server.process().state() == ServerState.RUNNING;
        boolean possible = server.process().savesOnRequest();
        if (running && !possible) {
            // It may come from another type of server that was in the same folder. No later backup would replace it.
            automatic.setResult(null);
        }
        if (server.isBusy() || !running || !possible) {
            try {
                updateLastAttempt(server, now);
            } catch (IOException e) {
                // No backup is due, so nothing has failed. The user sees the error if it is still there when one is.
            }
            return;
        }
        try {
            updateLastAttempt(server, now);
            // With the same time as the attempt below. Otherwise, a backup could seem to be older than its planned time.
            if (automatic.next(now, clock.getZone()).filter(next -> !now.isBefore(next)).isEmpty()) {
                return;
            }
            AutomaticBackups.Result result = WorldBackup.createAutomatic(server, clock);
            if (result != null) {
                automatic.setLastAttempt(new Attempt(now, null));
                automatic.setResult(result);
            }
        } catch (InterruptedException e) {
            throw e;
        } catch (Throwable e) {
            // Also errors such as OutOfMemoryError: without a record, the next check would try again at once.
            automatic.setLastAttempt(new Attempt(now, retryDelay));
            automatic.setResult(new AutomaticBackups.Result(now, null, e));
            LOG.warn(server.profile().logName() + ": the automatic backup failed", e);
        }
    }

    /** Also for servers that are not running, because the interface shows when their next backup is planned. */
    private void updateLastAttempt(Server server, Instant now) throws IOException {
        AutomaticBackups automatic = server.automaticBackups();
        Attempt last = automatic.lastAttempt();
        if (last == null || last.time() == null) {
            // Looks again if there was none, because the folder of a stopped server may have been missing.
            automatic.setLastAttempt(
                    new Attempt(Backups.lastAutomatic(server.profile().directoryPath(), clock), null));
        } else if (last.time().isAfter(now.plus(AutomaticBackups.CLOCK_CORRECTION))) {
            // The clock was set back. Waiting for the old time could take years.
            automatic.setLastAttempt(new Attempt(now, last.retryDelay()));
        }
    }

}
