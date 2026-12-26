package io.github.justedlev.spawnkeeper.server;

import io.github.justedlev.spawnkeeper.Configuration;
import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.AppLog;
import io.github.justedlev.spawnkeeper.files.AppStorage;
import io.github.justedlev.spawnkeeper.files.ServerFiles;
import io.github.justedlev.spawnkeeper.model.BackupSchedule;
import io.github.justedlev.spawnkeeper.model.ServerProfile;
import io.vavr.control.Try;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** The list of managed servers. Every change is saved immediately. All methods are thread-safe. */
public final class ServerManager {

    private static final AppLog LOG = AppLog.of(ServerManager.class);

    private final AppStorage storage;
    private final Configuration configuration;
    private final List<Server> servers = new CopyOnWriteArrayList<>();

    public ServerManager(AppStorage storage, Configuration configuration) throws IOException {
        this.storage = storage;
        this.configuration = configuration;
        var schedules = storage.loadBackupSchedules();
        for (ServerProfile profile : storage.loadServers()) {
            Server server = new Server(profile, configuration);
            BackupSchedule schedule = schedules.get(profile.id());
            server.automaticBackups().setSchedule(schedule == null ? BackupSchedule.OFF : schedule);
            servers.add(server);
        }
    }

    public List<Server> servers() {
        return List.copyOf(servers);
    }

    public synchronized Server add(ServerProfile profile) throws UserException, IOException {
        profile.validate();
        for (Server server : servers) {
            // Two servers in one directory would share, and corrupt, the same world.
            if (server.profile().directoryPath().equals(profile.directoryPath())) {
                throw new UserException("error.server.duplicate", server.profile().name());
            }
        }
        Server server = new Server(profile, configuration);
        servers.add(server);
        try {
            save();
        } catch (IOException e) {
            servers.remove(server);
            throw e;
        }
        LOG.info(profile.logName() + ": added to the list");
        return server;
    }

    public synchronized void update(Server server, ServerProfile profile) throws UserException, IOException {
        profile.validate();
        ServerProfile previous = server.profile();
        server.setProfile(profile);
        try {
            save();
        } catch (IOException e) {
            server.setProfile(previous);
            throw e;
        }
    }

    /** Changes the automatic backups of a server. Existing backups are not touched until the next one is made. */
    public void updateBackups(Server server, BackupSchedule schedule) throws IOException {
        AutomaticBackups automatic = server.automaticBackups();
        BackupSchedule previous = automatic.schedule();
        automatic.setSchedule(schedule);
        try {
            storage.saveBackupSchedules(AutomaticBackups.schedules(servers));
        } catch (IOException e) {
            automatic.setSchedule(previous);
            throw e;
        }
    }

    /** Removes the server from the list. Its files are not touched. */
    public void remove(Server server) throws UserException, IOException {
        if (server.process().state().isActive()) {
            throw new UserException("error.server.running");
        }
        // Never released after a successful removal, so a backup that is about to begin cannot use the folder.
        server.process().reserve(true);
        try {
            forget(server);
            LOG.info(server.profile().logName() + ": removed from the list, its files stay");
        } catch (IOException e) {
            server.process().release();
            throw e;
        }
    }

    /** Finds out which files {@link #delete} would delete. Fails if the folder is not safe to delete. */
    public ServerFiles.Contents inspectFiles(Server server) throws UserException, IOException {
        ServerFiles.Contents contents =
                ServerFiles.inspect(server.profile().directoryPath(), server.profile().jarName());
        for (Path folder : storage.protectedFolders()) {
            if (contents.folder().getParent() == null || realPath(folder).startsWith(contents.folder())) {
                throw new UserException("error.delete.folder", contents.folder());
            }
        }
        for (Server other : servers) {
            if (other != server && realPath(other.profile().directoryPath()).startsWith(contents.folder())) {
                throw new UserException("error.delete.shared", other.profile().name());
            }
        }
        return contents;
    }

    /**
     * Deletes the files of the server and removes it from the list. If some files cannot be deleted, it stays there.
     *
     * @param confirmed what the user has agreed to delete
     */
    public void delete(Server server, ServerFiles.Contents confirmed) throws UserException, IOException {
        if (server.process().state().isActive()) {
            throw new UserException("error.server.running");
        }
        server.process().reserve(true);
        boolean deleted = false;
        try {
            if (!inspectFiles(server).equals(confirmed)) {
                throw new UserException("error.delete.changed");
            }
            ServerFiles.delete(confirmed);
            forget(server);
            deleted = true;
            LOG.info(server.profile().logName() + ": deleted with its files");
        } catch (IOException | UserException | RuntimeException e) {
            LOG.warn(server.profile().logName() + ": not deleted: " + AppLog.reason(e));
            throw e;
        } finally {
            // As in remove, nothing may use the server afterwards.
            if (!deleted) {
                server.process().release();
            }
        }
    }

    private synchronized void forget(Server server) throws IOException {
        int index = servers.indexOf(server);
        servers.remove(server);
        try {
            save();
        } catch (IOException e) {
            servers.add(index, server);
            throw e;
        }
    }

    /** The path without symbolic links, so different paths of the same folder are equal. */
    private static Path realPath(Path path) {
        return Try.of(path::toRealPath)
                .recover(IOException.class, e -> path.toAbsolutePath().normalize())
                .get();
    }

    public boolean hasActiveServers() {
        return servers.stream().anyMatch(server -> server.process().state().isActive());
    }

    /** Whether any server is running, or its files are being backed up, restored, or deleted. */
    public boolean hasUnfinishedWork() {
        return hasActiveServers() || servers.stream().anyMatch(Server::isBusy);
    }

    /** Stops the servers, except those that are being backed up. Call it again to stop them afterwards. */
    public void stopIdle() {
        for (Server server : servers) {
            ServerState state = server.process().state();
            boolean backingUp = server.isBusy() && (state == ServerState.STARTING || state == ServerState.RUNNING);
            if (!backingUp) {
                server.process().stop();
            }
        }
    }

    public void stopAll() {
        servers.forEach(server -> server.process().stop());
    }

    public void killAll() {
        servers.forEach(server -> server.process().kill());
    }

    private void save() throws IOException {
        storage.saveServers(servers.stream().map(Server::profile).toList());
    }

}
