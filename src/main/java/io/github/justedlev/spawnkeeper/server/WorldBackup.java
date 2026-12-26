package io.github.justedlev.spawnkeeper.server;

import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.AppLog;
import io.github.justedlev.spawnkeeper.files.Backups;
import io.github.justedlev.spawnkeeper.model.BackupSchedule;
import lombok.AccessLevel;
import lombok.CustomLog;
import lombok.NoArgsConstructor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/** Creates, restores, and deletes backups in coordination with the server process. */
@CustomLog
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class WorldBackup {

    @FunctionalInterface
    private interface Copy {
        Path create(Path serverDirectory) throws IOException, UserException;
    }

    /** Backs up the world. A running server is told to pause automatic saving meanwhile. */
    public static Path create(Server server) throws IOException, UserException, InterruptedException {
        server.process().reserve(false);
        try {
            Path backup = server.process().state().isActive()
                    ? createRunning(server, Backups::create)
                    : Backups.create(server.profile().directoryPath());
            LOG.info(server.profile().logName() + ": created the backup " + Backups.logName(backup));
            return backup;
        } catch (Throwable e) {
            logFailure(server, "the backup failed", e);
            throw e;
        } finally {
            server.process().release();
        }
    }

    /**
     * Backs up the world of a running server for its schedule, and then deletes the automatic backups that are too many.
     *
     * @return the result, or null if there is no backup because the server is busy or not running
     */
    static AutomaticBackups.Result createAutomatic(Server server, Clock clock)
            throws IOException, UserException, InterruptedException {
        ServerProcess process = server.process();
        if (!process.reserveRunning()) {
            return null;
        }
        AutomaticBackups automatic = server.automaticBackups();
        automatic.setWorking(true);
        try {
            Path created;
            try {
                created = createRunning(server,
                        directory -> Backups.createAutomatic(directory, LocalDateTime.now(clock)));
            } catch (IOException | UserException e) {
                // A server that was stopped meanwhile is not a problem. It is backed up when it runs again.
                if (process.state() != ServerState.RUNNING) {
                    return null;
                }
                throw e;
            }
            LOG.info(server.profile().logName() + ": created the automatic backup " + Backups.logName(created));
            Throwable error = null;
            // The user may have changed the schedule meanwhile, for example to keep more backups.
            BackupSchedule schedule = automatic.schedule();
            if (schedule.enabled()) {
                try {
                    int deleted = Backups.deleteOldAutomatic(server.profile().directoryPath(), created,
                            schedule.keep());
                    if (deleted > 0) {
                        LOG.info(server.profile().logName() + ": deleted old automatic backups: " + deleted);
                    }
                } catch (IOException | UserException e) {
                    LOG.warn(server.profile().logName() + ": old automatic backups were not deleted", e);
                    error = e;
                }
            }
            return new AutomaticBackups.Result(clock.instant(), created, error);
        } finally {
            automatic.setWorking(false);
            process.release();
        }
    }

    private static Path createRunning(Server server, Copy copy)
            throws IOException, UserException, InterruptedException {
        ServerProcess process = server.process();
        ServerState state = process.state();
        // Copying without a confirmation could save a half-written world.
        if (state != ServerState.STOPPING && !process.savesOnRequest()) {
            throw new UserException("error.backup.folia");
        }
        if (state != ServerState.RUNNING) {
            throw new UserException("error.backup.busy");
        }
        process.send("save-off");
        try {
            if (!process.save(server.configuration().saveTimeout())) {
                throw new UserException("error.backup.save");
            }
            Path backup = copy.create(server.profile().directoryPath());
            // A server that stops writes to the world, so the copied files may not belong together.
            if (process.state() != ServerState.RUNNING) {
                Files.delete(backup);
                throw new UserException("error.backup.interrupted");
            }
            return backup;
        } finally {
            process.send("save-on");
        }
    }

    /** Replaces the world with a backup, and keeps the current world in the folder with the backups. */
    public static void restore(Server server, Path backup) throws IOException, UserException {
        server.process().reserve(true);
        try {
            Backups.restore(server.profile().directoryPath(), backup);
            LOG.info(server.profile().logName() + ": restored the backup " + Backups.logName(backup));
        } catch (Throwable e) {
            logFailure(server, "the backup was not restored", e);
            throw e;
        } finally {
            server.process().release();
        }
    }

    /**
     * Replaces the world with a backup, and then permanently deletes the current world.
     *
     * @return what could not be deleted of the replaced world. The backup is restored in any case.
     */
    public static List<Path> restoreAndDeleteCurrent(Server server, Path backup) throws IOException, UserException {
        server.process().reserve(true);
        try {
            List<Path> left = Backups.restoreAndDeleteCurrent(server.profile().directoryPath(), backup);
            LOG.info(server.profile().logName() + ": restored the backup " + Backups.logName(backup)
                    + " without keeping the replaced world");
            if (!left.isEmpty()) {
                LOG.warn(server.profile().logName() + ": files of the replaced world that were not deleted: "
                        + left.size());
            }
            return left;
        } catch (Throwable e) {
            logFailure(server, "the backup was not restored", e);
            throw e;
        } finally {
            server.process().release();
        }
    }

    /** Deletes a backup permanently. The server can be running, because it does not use its backups. */
    public static void delete(Server server, Path backup) throws IOException, UserException {
        server.process().reserve(false);
        try {
            Backups.delete(server.profile().directoryPath(), backup);
            LOG.info(server.profile().logName() + ": deleted the backup " + Backups.logName(backup));
        } catch (Throwable e) {
            logFailure(server, "the backup was not deleted", e);
            throw e;
        } finally {
            server.process().release();
        }
    }

    /** Only in one line, because the interface shows the error, which logs its stack trace. */
    private static void logFailure(Server server, String message, Throwable error) {
        LOG.warn(server.profile().logName() + ": " + message + ": " + AppLog.reason(error));
    }

}
