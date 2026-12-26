# Development guide

## Set up

You need JDK 25 or later, because JavaFX 27 does not support older versions.

The project includes the Maven Wrapper, which downloads the right Maven version on the first build. On Windows, use
`mvnw.cmd` instead of `./mvnw`.

<!-- x-release-please-start-version -->
```bash
./mvnw package
java -jar target/spawnkeeper-1.1.0.jar
```
<!-- x-release-please-end -->

`./mvnw package` also copies the dependencies to `target/lib`. JavaFX libraries contain native code, so a build only runs
on the operating system it was made on.

To start the application from an IDE, run `SpawnkeeperLauncher`, not `SpawnkeeperApplication`. JavaFX refuses to start
an `Application` class from the class path.

IntelliJ IDEA finds the shared run configuration `Spawnkeeper` in `.idea/runConfigurations`. It uses `target/test-home`
as the home folder, so it does not touch your own servers. `./mvnw clean` deletes that folder, including the servers in
it.

To keep test data away from your own servers, use another home folder:

<!-- x-release-please-start-version -->
```bash
java -Duser.home=/tmp/spawnkeeper-test -jar target/spawnkeeper-1.1.0.jar
```
<!-- x-release-please-end -->

## Structure

All packages are inside `io.github.justedlev.spawnkeeper`:

| Package | Responsibility |
|---|---|
| The package itself | The start of the application, `Configuration`, and `UserException` |
| `model` | `ServerProfile`: the saved settings of a server and their validation. `Arguments` splits custom arguments, and `NeoForgeVersion` derives the Minecraft version of NeoForge |
| `server` | Server processes, log parsing, the list of servers, and backups of running servers |
| `files` | Reading and writing files: application data, `server.properties`, `eula.txt`, scripts, backups, and deleting a server |
| `download` | Version lists, server downloads, and running the installers of Quilt, Forge, and NeoForge |
| `mods.catalog` | Finding mods on Modrinth, installing them on a server, and copying them to a client |
| `mods.local` | Reading mod files of clients and servers, and copying mods to a server |
| `ui` | JavaFX controllers and dialogs |

Only `ui` and `SpawnkeeperApplication` use JavaFX. The layouts and styles are in `src/main/resources/gui`,
and the texts are in `src/main/resources/i18n`.

## Technical settings

`Configuration` contains the technical settings, such as time limits and the addresses of the services. The defaults and
the explanation of each value are in `src/main/resources/spawnkeeper.properties`. A file with the same name in the data
folder can change single values. It is only read, never written.

Classes receive `Configuration`, or the values they need, through their constructor. A wrong value or an unknown name
must not prevent the start: the default is used, and `AppLog` gets a warning. The warning does not contain the value,
because an address can include a password and log files are shared.

To add a setting, add it to the file, to `Configuration`, to the test of the defaults, and to the table in the
[user guide](user-guide.md#technical-settings). Do not make a value configurable if changing it can lose data or
weaken a check. For example, these stay in the code: the number of backups to keep if the saved number is damaged, the host that
mod files may come from, checksums, limits for archives, and the `User-Agent`.

## Code style

The code uses a functional style where it makes the code clearer, not everywhere. The
[cheat sheet](../.claude/skills/spawnkeeper-java-style/SKILL.md) has the short form, which Claude Code also loads as a
skill. Update both together.

**Optional.** A method returns `Optional` if it may find nothing. Fields, parameters, and record components do not use
it: they can be null, and their comment says so. Use the result as one chain of methods, from the source to the final
value: `filter` and `map` for the steps, then `orElse`, `orElseThrow`, or `ifPresentOrElse`. Do not store it in a
variable only to call `isPresent` and `get`, unless the next step throws a checked exception. For a simple condition
without an `Optional`, use `if`.

**Streams.** They replace loops that only filter, map, or collect. Keep a loop if its body throws a checked exception,
stops early to report a problem, or tracks several values. Close streams over files, such as those of `Files.list`.
`Collectors.toMap` fails if a key appears twice, for example when a server has two copies of the same mod.

**Chains.** A chain that does not fit on one line has every operation on its own line. The source, such as
`mods.stream()`, stays on the first one. Calls around a lambda with a block, such as `.map(entry -> {`, may stay
together.

**Records.** If the header of a record does not fit on one line, every component has its own line:

```java
public record CopyPlan(
        List<ModFile> selected,
        List<ModFile> dependencies,
        Map<String, Set<String>> missing,
        Set<String> conflicts
) {
```

**Lombok.** `@NoArgsConstructor(access = AccessLevel.PRIVATE)` is for classes with only static methods, and
`@RequiredArgsConstructor` for constructors that only assign fields. `@Getter` creates accessors with names like those
of records, such as `title()`, because of `lombok.config`. That file also forbids `@SneakyThrows`. Do not use
`@UtilityClass`: Lombok advises against it, because it breaks static imports. Data classes are records. Lombok is only
needed to compile, so it is not part of the application. It prints a warning about `sun.misc.Unsafe`
during the build. IntelliJ IDEA supports it without a plugin, and other editors may need one.

**Vavr.** Only `Try` is used, and only to replace one type of exception with a default value. Write it as a chain of
methods with one operation per line, except inside a lambda. `of` contains only the first call that can fail. Every
further step is a `map`, or a `mapTry` if it throws a checked exception:

```java
return Try.of(() -> Path.of(path))
        .map(Files::isRegularFile)
        .recover(InvalidPathException.class, e -> false)
        .get();
```

If the result may be missing, turn it into an `Optional` inside the chain and continue with its methods:

```java
return Try.of(() -> KeyCombination.valueOf(name))
        .map(Optional::of)
        .recover(IllegalArgumentException.class, e -> Optional.empty())
        .get();
```

`recover` names the expected exception, and `get` throws every other one again, as `catch (IOException e)` would. Do not
use `getOrElse`, `getOrNull`, `toJavaOptional`, or `toJavaStream`, which hide all of them. Only `BackupSchedule` does,
because the application must start even if these settings are damaged. `Try.withResources` closes what it opens. The
compiler does not check the exceptions inside a `Try`, so use `try`/`catch` for several types of exceptions, and if the
caller has to handle an error.

**Exceptions to this style.** Saving, copying, deleting, backing up, and restoring files must stop at the first error or
undo their work, so this code has plain loops and `try`/`catch`. The same applies to classes that several threads use,
such as `ServerProcess`.

## Forge and NeoForge servers

Since Minecraft 1.17, these servers start from argument files in `libraries`. The profile
contains the name of the installer's `run` script as `jarName`. `ForgeFiles` reads the installed version from it at every
start, because an update replaces the script but keeps the files of the old version. `LaunchCommand` then starts Java
directly with `user_jvm_args.txt`, the settings of the application, and the argument file, in this order, because Java
uses the last value of a repeated option. The script itself never runs: **Force stop** would end only the script.

## How it works

**Ports.** `ServerProcess` remembers the `ServerAddress` it was started with, because `server.properties` may change
while the server runs. `ServerPorts` compares it with the file of the server that is about to start. A conflict is
only a warning: programs such as proxies do not use `server.properties`, so the port in it can be wrong. Automatic
restarts are not checked.

**Addresses for players.** `LocalNetwork` lists the addresses of the computer, and its comment on `sort` explains which
one comes first. To learn the default connection, it asks the system for a route, which sends nothing. `PlayerAddress`
combines the list with the `ServerAddress` and writes the text that players enter. Listing the adapters can be slow, so
`OverviewController` repeats it in the background every few seconds while the dashboard is visible.

**Processes.** `ServerProcess` starts a server and reads its output on a separate thread. The state changes when known
lines appear in the log, such as `Done (4.1s)! For help`. `LogEvents` contains these patterns. They must not match chat
messages, or players could fake them.

Minecraft 1.6 and earlier use a different format, `2013-10-01 12:00:00 [INFO] `, and partly different messages. They do
not log players who are kicked or banned before 1.6, so these stay in the list until they join and leave again.

Before Minecraft 1.5.2, a server confirms a save while it may still be writing. CraftBukkit for 1.6 and earlier logs the
same message, and nothing shows that its writing has ended. `LogEvents` ignores these confirmations, so a backup of such
a running server fails instead of being incomplete.

**Window updates.** Server threads never touch the interface. `MainController` reads the state of the servers five
times a second, so a server that logs a lot cannot slow the window down.

**Dashboard and tabs.** The dashboard, `overview.fxml`, and the tabs are in the same place, and only one of them is
visible. A tab stays selected while the dashboard hides it, so `MainController` opens tabs with `openTab` and checks them
with `isOpen` instead of using the selection of the `TabPane` directly.

**Resource usage.** `UsageMonitor` measures all running servers regularly, by default once a second, on its own thread,
so the charts have no gaps after switching to another server. The results are in the `UsageHistory` of each server, which
keeps one hour in memory, and the window only reads them. The monitor belongs to `SpawnkeeperApplication`, not to the
window, so the history survives a change of the language. `UsageReader` gets the counters from
[OSHI](https://github.com/oshi/oshi), and
`UsageSample` calculates usage from two samples. Java can read the processor time of another process but not its memory,
and on Windows that needs native code, so a library is simpler than code for each system. Neither system has a simple
counter for the network traffic of one process, so the traffic is that of the whole computer and must be labeled that
way. Only physical adapters count, because the traffic of virtual ones also passes a physical one.

**Charts.** `UsageChart` draws its own lines, because the charts of JavaFX create several objects for each value. An hour
has more measurements than a chart has pixels, so `ChartLines` combines those that are close and keeps the highest one.
Charts are only updated while the dashboard is visible.

**Details on the dashboard.** `DetailsController` shows the groups of `details.fxml`, which is a part of `overview.fxml`.
What comes from files is read by `LatestValue` in the background: when the dashboard opens, after the server was busy, and
one minute after the previous reading has ended. It stops while the dashboard is hidden or the server is busy, because
Windows cannot delete files and folders that are being read. For the same reason, `FileTree.size` keeps only one folder
open at a time.

- `StorageUse` measures a server without following links. The size of a world that is a link is unknown, not zero.
- `ServerSoftware` adds the servers with plugins to what `ServerSetup.detectCertain` knows. To support another one based
  on Paper, add the name that its file has in `META-INF/versions.list`.
- `JavaVersion` reads the file `release` of a Java installation. It does not run the program, because opening the
  dashboard must not start anything.
- `ServerProcess` counts crashes and restarts only in memory.

Ticks per second (TPS) and the time per tick (MSPT) are missing on purpose. Only commands such as `tps` or `tick query`
tell them, and servers write each answer to the console and to `logs/latest.log`. Asking regularly would fill both.

**Slow work.** Downloads and backups run through `Background`, which returns results on the JavaFX thread.

**Server sources.** Each service that provides servers has its own class, which implements `ServerSource`:

- `VersionCatalog` uses Mojang's version manifest and checks the SHA-1 checksum.
- `PaperCatalog` uses the [PaperMC downloads service](https://docs.papermc.io/misc/downloads-service/) for Paper and
  Folia, which are two projects there, and checks the SHA-256 checksum. The service rejects requests whose `User-Agent`
  does not name the application and a contact address.
- `PurpurCatalog` uses the [Purpur downloads API](https://api.purpurmc.org/v2/purpur) and checks the MD5 checksum, the
  only one it provides. The version list only tells which version is current, so newer versions count as experimental.
  The experimental marks of the builds are not used, because they would take a request for each version. Therefore, a few
  old versions that only have experimental builds, such as 1.18, count as stable. The needed Java version comes from
  `VersionCatalog`.
- `FabricCatalog` uses [Fabric Meta](https://github.com/FabricMC/fabric-meta). The file is a launcher that starts with
  `java -jar` like the other servers, and downloads Minecraft into `.fabric/server` on the first start. Fabric publishes
  no checksum for it, so the class checks the archive and the Minecraft version inside. The needed Java version comes
  from `VersionCatalog`.
- `QuiltCatalog` uses [Quilt Meta](https://meta.quiltmc.org) for the Minecraft versions and the newest stable installer,
  whose SHA-256 checksum it checks. The installer chooses the newest stable Quilt loader itself. It could also download
  Minecraft, but it does not check that file, so `VersionCatalog` downloads `server.jar` instead. The server starts with
  `quilt-server-launch.jar`, which contains only the paths of the libraries and starts `server.jar`.
- `ForgeCatalog` uses the Maven repository of Forge and its list of recommended builds. It offers Minecraft 1.17 and
  later, because older installers create no run scripts. The needed Java version also comes from `VersionCatalog`.
- `NeoForgeCatalog` uses the Maven repository of NeoForge. `NeoForgeVersion` derives the Minecraft version from the
  number of a build, so builds for snapshots are left out. Minecraft 1.20.1 is not offered: NeoForge for it is another
  artifact, `net.neoforged:forge`, with other version numbers, and it runs the same mods as Forge. The needed Java
  version also comes from `VersionCatalog`.

**Installers.** `Installation` runs an installer with the Java of the application, and cleans up after it.
`QuiltCatalog` uses it directly. `ForgeCatalog` and `NeoForgeCatalog` use it through `MavenInstallers`, which reads the
versions of an artifact from `maven-metadata.xml` and checks the SHA-256 checksum of an installer, with different
repositories and artifacts.

- The installer does not report its progress, so `ServerSource.Progress.installing` only tells that it runs.
- Its temporary files are in the server's folder, because not every installer deletes them.
- Its output goes to a file. Reading it from the process would block, and then canceling would not stop the installer.
- An installation counts as successful only if the file that starts the server is there. For Forge and NeoForge,
  `ForgeFiles.installedServer` finds the run script and its argument file. The installer of Quilt ends with the exit
  code 0 even after a failure, but creates `quilt-server-launch.jar` only after it has downloaded all libraries.
- The installers of Forge and NeoForge run programs that can need the same Java as the server, so `MavenInstallers`
  refuses versions that need a newer Java. The installer of Quilt only downloads files and works with any of them.
- After a failure or a cancellation, everything in the server's folder is deleted. Therefore, the installation refuses
  a folder that is not empty. The deletion is repeated for a few seconds, because Windows can keep the files of an ended
  process in use for a moment.
- The end of the output is shown to the user but never logged, because it can contain private paths.

In tests, `FakeInstaller` imitates the installers.

**Downloads.** All sources and `ModCatalog` share `Downloader`. It stops a download when no data arrives for 30
seconds. It does not limit the total time, because slow connections are valid. Interrupting the thread cancels the download, and an unfinished file is deleted.

**Backups of a running server.** `WorldBackup` turns automatic saving off, asks the server to save, and waits for its
confirmation before it copies files. It turns saving on again even if the backup fails. If the server stops while files
are copied, the backup is discarded.

Folia has `save-off` and `save-on`, but leaves out `save-all` in all versions, and only writes everything when it stops.
Therefore, `WorldBackup` refuses to back up a running Folia server before it sends any command, `BackupScheduler` skips
it, and the interface says why. Do not wait for a fixed time instead, because the copied world could be half-written.
`ServerSoftware.savesOnRequest` recognizes Folia by the content of its file. `ServerProcess` remembers this at the start,
because the file can be replaced while the server runs. A server of an unknown type is treated like all others.

**Links in worlds.** `Backups` follows links when it creates a backup, so nothing is missing from the archive, and refuses
broken links and loops. A restore moves links without following them, because their targets are outside the server's
folder and may be used by something else. The restored world is therefore a normal folder.

**Overwriting the world.** `Backups.restoreAndDeleteCurrent` restores a backup in the same way: it extracts the backup,
moves the current world away, and puts the restored one in its place. Only then does it delete the old world, so a failure
before that brings the old world back. Keep this order. Because nothing can undo it, it also refuses archives that are
damaged or contain anything but the current world and its dimensions. `ZipInputStream` ends without an error at a
damaged entry, so the number of extracted entries is compared with the list at the end of the archive. Files that cannot
be deleted are returned and not thrown, because the restore was successful.

**Deleting backups.** `Backups.delete` accepts only what `Backups.list` shows: `.zip` files and `before-restore-...`
folders directly in the server's `backups` folder. It never follows links, including Windows junctions, which Java
reports as directories. It refuses a folder that contains the current world. `WorldBackup.delete` reserves the server
meanwhile. Listing measures whole folders, so it also runs through `Background`.

**Automatic backups.** Every 10 seconds, `SpawnkeeperApplication` lets `BackupScheduler` check in the background which
running servers are due. The time of the last backup comes from the file names, so it survives a restart of the
application. The name is also the mark: only names that match `auto-<date>_<time>.zip` exactly may be deleted
automatically, so never give such a name to anything else. `AutomaticBackups` holds the settings and the last result of
a server, which the window polls instead of opening dialogs. The settings are in `backups.json`, not in `servers.json`,
because an older version would remove them there.

`AutomaticBackups.next` returns when the next backup is planned, and is quick enough for the interface thread. A time
that has passed means that the backup is made as soon as the server runs. `BackupSchedule.nextAfter` calculates the set
times: the first one after the last backup, so several missed ones lead to a single backup. `since`, the time when the
user chose the set time, is saved too. Without it, choosing a time that has already passed today would count as a missed
backup. `BackupSchedule` replaces damaged values when it is read, because one bad value must not keep the application
from starting. A replacement never keeps fewer backups than the default, and never turns some days into every day.

**Reserved worlds.** During a backup or restore, `ServerProcess` is reserved. The server cannot be started or removed
from the list, and restarts wait until the work ends. Closing the window also waits, because an interrupted restore could
leave the server without its world.

**Deleting a server.** `ServerFiles` deletes only names it knows, because an added server can be in a folder with other
things. Add names there if servers begin to use new ones; anything unknown stays. Most names only count next to
`server.properties`, which is therefore deleted last. `ServerManager` refuses folders that contain another server or
that `AppStorage` protects, and checks everything again after the user has confirmed. The files do not go to the system
trash: Java does not support it on Linux, and on Windows it silently deletes what does not fit there, so the application
could not promise that a deletion can be undone. The deletion runs through `Background`, and the server is reserved
meanwhile, as during a backup.

**Errors.** Throw a `UserException` with a text key for problems the user can solve. Other exceptions are shown with
their technical message.

**Application log.** `AppLog` writes to `spawnkeeper.0.log` in the data folder and keeps one older file. Each class has
its own log, `AppLog.of(MyClass.class)`, so its name is in every line. `LogFormatter` writes the lines like the default
console pattern of [Spring Boot](https://docs.spring.io/spring-boot/reference/features/logging.html). It uses
`java.util.logging`, because the pattern alone does not justify a library.

- **Events.** Log the main events with `info`, and failures that Spawnkeeper handles with `warn`. Use `debug` for
  details that only help to find an error. The setting `log.level` decides what is written.
- **Errors.** `AppLog` logs uncaught exceptions, and `Texts.describe` logs every error it describes, so do not log the
  stack trace of an error that you also show. An error that is not shown needs `error`, or `warn` with a message. A
  `UserException` is logged as its text key, without a stack trace.
- **Private data.** Users attach this file to public reports. Never log passwords, console commands, server output,
  player names, IP addresses, server names, or paths. Use `ServerProfile.logName` for a server and `Backups.logName` for
  a backup, and only names from Modrinth for mods. The names of threads are in the file too. `LogFormatter` leaves out
  the messages of exceptions, except for a few that are known to be harmless.

**Files.** `SafeFiles` writes to a temporary file and then replaces the original, so an interrupted write does not
damage it.

**One copy per data folder.** `AppStorage.lock` locks `spawnkeeper.lock` in the data folder before any data is read, and
holds it until the process ends. A second copy with the same folder shows a message and exits. The operating system
releases the lock after a crash, so the file is never deleted. If the file system does not support locks, the
application starts without this protection.

**Portable version.** The launcher of the portable version sets `spawnkeeper.portable` to the application folder.
`AppStorage` then saves data there instead of the home folder, and saves paths inside that folder as relative paths. The
rest of the application only sees absolute paths. To try it from source, add
`-Dspawnkeeper.portable=/tmp/spawnkeeper-portable` to the `java` command.

**Opening folders.** `FolderOpener` starts the file manager: `explorer.exe` on Windows, and `xdg-open` or `gio` on
Linux. Use `UiContext.openDocument` only for web links, because on Windows JavaFX opens every address in the browser.

**Shortcuts.** Menu items in `main.fxml` have an `id` and, if needed, a default `accelerator`. `Shortcuts` applies the
user's changes, which are saved in `settings.json` by item `id`, so do not rename one. Each `id` needs a description:
`shortcut.<id>` in the text files.

**Console.** Each line is a cell of a `ListView`. Wrapped lines have different heights, which the list only estimates
until it shows them, so its position is not exact. `ConsoleScroll` corrects it after the layouts that follow a change. It
also remembers whether the console follows new lines. Call `beforeChange` before changing the lines or their heights, and
do not read the scroll bar to find out whether the end is shown. `ConsoleController` keeps all lines, and the list has
only those that the filter shows. `ConsoleLine` recognizes warnings, errors, and the lines that belong to them. Found
texts are marked behind the text of a cell, so marking does not change the height of a line.

`ConsoleLine` also finds the time, the source, and the level at the start of a line. `ConsoleText` shows these parts in
different colors, and `ConsoleLineSkin` puts it into the cell. The style class of the cell, such as `error`, decides the
colors in `style.css`. To support another format, add it to the patterns in `ConsoleLine`, which must never look behind
the start of a line. `LogEvents.clean` removes color codes (ANSI) before a line reaches the console.

**Checked settings.** `PropertyRules` contains the allowed ranges for known numbers in `server.properties`. The ranges
follow the Minecraft server's own code. `PropertiesController` checks only the settings that the user changed.

**Unsaved changes.** Call `UnsavedChanges.canLeave` before an action that loads another server into the forms or closes
them. The server in the forms is `selected()`, not the selection in the list, which changes before the user has answered.

**Menu of a server.** `ServerContextMenu` repeats the items of the **Server** menu in `main.fxml`, so add a new action
only there. If it is not always possible, add its rule to `MainController.rules`, which both menus use. The actions work
on the shown server. The context menu therefore shows the clicked server first, and stops if the user cancels.

**Third-party software.** Maven writes the runtime dependencies and their versions to `third-party.txt`. If you add a
library from a new group, add its license to `ThirdParty` and `NOTICE`. `ThirdPartyTest` fails until you do.

**New versions.** `ReleaseCheck`, in the package `download`, reads the list of releases from GitHub's public API. It
does not use the address of the latest release, because that one ignores prereleases, and beta versions are prereleases.
Only tags such as `v1.2.3` count. The request must not contain anything about the user or the computer. `ReleaseNotice`
checks once per start and ignores errors. A build that is not packaged has no version and does not check.

## Title bar

The main window and the dialogs draw their own title bar, so that it has the colors of the application. They use the
JavaFX style `StageStyle.EXTENDED`: the system still provides the window buttons, the shadow, resizing, and the snap
layouts of Windows 11. `TitleBars` sets this up.

- The title bar of the main window is a `HeaderBar` in `main.fxml` and contains the application menu.
- Dialogs get theirs from `Dialogs.style`, so every dialog must go through it. JavaFX shows no title text in this style,
  so the title bar contains a label.
- The window buttons do not follow the stylesheet. `Themes` tells `TitleBars` whether they are on a light or a dark title
  bar.
- Where the system does not support the style, windows keep the title bar of the system.

## Themes

`style.css` contains the shapes and sizes, but no colors. It uses variables, which each theme defines in its own file:
`theme-dark.css` and `theme-light.css`. `Themes` adds the file of the chosen theme to every window and replaces it when
the choice or the colors of the system change. Dialogs get it from `Dialogs.style`.

- Never write a fixed color in `style.css`. Add a variable to every theme instead. `ThemesTest` checks this, and that
  texts have enough contrast in each theme. If you write a text on a new background, add the pair to the test.
- Name a variable after its purpose, not its color. Buttons have variables of their own (`-sk-button`, `-sk-primary`, and
  so on), so a theme can change them without changing other areas.
- To add a theme, add its file, a value in `Theme` with a text `theme.<NAME>`, and its case in `Themes`. The name is
  saved in `settings.json`. A version that does not know it uses the dark theme.
- Popups, such as menus, get the stylesheets from the content of their window, not from its scene.

## Buttons

The buttons are [a design by Voxybuns](https://uiverse.io/Voxybuns/lucky-fireant-71), adapted to JavaFX. Keep the credit
in `style.css`. A button has two parts:

- **The base** is the control itself, with `-sk-button-base` as its color. It never moves, so nothing around it moves.
- **The face** is a `ButtonFace` with the style class `button-face`. `style.css` moves it with `-fx-translate-y`, and the
  text and the icon follow it. The space for its highest position is part of the button, so a container cannot cut it
  off.

`RaisedButtonSkin` adds the face. `style.css` sets this skin with `-fx-skin` for every `MFXButton` and for the standard
buttons of dialogs, so new buttons need no extra code. It replaces the skin of MaterialFX and therefore also its ripple
effect. `RaisedToggleButtonSkin` does the same for the toggle buttons of the console, which stay down while they are
selected.

Add the style class `primary` or `danger` to change the color of the face. The base is black in the light theme, as in
the original, but light in the dark theme, where black cannot be seen. `ButtonFaceTest` checks the positions and that
the layout stays in place.

## MaterialFX

Most controls come from [MaterialFX](https://github.com/palexdev/MaterialFX), with three exceptions to its usual setup:

- `style.css` imports the MaterialFX stylesheet directly. `UserAgentBuilder` unpacks themes into a shared temporary
  folder, which crashed the application when two copies started together.
- Dropdowns are the standard JavaFX `ComboBox`. `MFXComboBox` 11.17.0 opens almost empty on the first click.
- The settings in `PropertiesController` use the standard `TextField` with the style class `mfx-text-field`, so it looks
  the same. Creating one `MFXTextField` takes more than 10 ms, which made the form with dozens of settings open slowly.
  The few password fields are still `MFXPasswordField`, because it has a button that shows the password.

## Mods from the catalog

**Mods.** `ModTarget` is the loader and the Minecraft version that mods must fit. It uses `ServerSetup.detectCertain`,
which reads only the chosen server file and what it starts, and fails if they are not certain. `ServerSetup.detect` also
guesses from other files in the folder, which is only good enough for warnings. To support another loader, `ServerSetup`
must recognize it, and `ModTarget.SUPPORTED` must contain it. Its name in `Loader` must be the one that Modrinth uses.

**Quilt** also loads mods for Fabric. `ModTarget.loaderIds` therefore has two loaders for it, and versions made for
Quilt come first. An installed version for Quilt is only updated to another one for Quilt. Quilted Fabric API contains
Fabric API under the same id, and the loader refuses to start if both files are there. It also has no version for
Minecraft 26.1 and later. So the planner installs the library that a mod names, unless the server has the one of Quilt
already, and replaces the one of Fabric if a mod needs the one of Quilt. `QuiltLibraries` contains these pairs. Quilt
starts the official server from `server.jar` or the file named in `quilt-server-launcher.properties`, so `ServerSetup`
reads the Minecraft version there.

`ModCatalog` is the only class that talks to Modrinth. It treats the answers as untrusted: it checks ids, accepts files
only from Modrinth's own file server and with a SHA-512 checksum, and checks again that a version fits the server.
`InstallPlanner` adds dependencies without changing anything, so the interface can show the plan first. `ServerMods`
downloads to a temporary folder and reserves the server only for the final change. `ModFolder` makes that change, checks
the file names, and restores the previous files if a step fails.

There is no list of installed mods. They are recognized by their checksums, so files that the user adds or removes by
hand cannot get out of step. Modrinth requires a `User-Agent` that identifies the application, so ours is `Spawnkeeper`.
It contains nothing about the user. In tests, `FakeModrinth` imitates Modrinth on a local web server.

**Client sync.** `ClientSync` compares the mods of a server with a client folder and makes a plan. The interface lets
the user choose from it, and never selects a replacement by itself. Files that the server has are copied from there, so
both sides get the same version. Mods needed only in the game come from Modrinth.

## Mods from a client

`ClientScan` reads the mods of a client and compares them with the server, `CopyPlan` adds
required dependencies to the user's selection, and `ModCopy` copies the files. Everything works offline.

- Mods are untrusted. `ModReader` only reads their descriptions, never loads their code, and limits how much it unpacks,
  also for libraries packed inside a mod.
- Forge and NeoForge have no field for the side of a mod. `ModMetadata` uses the few clear hints, and all other mods are
  shown as unknown. Do not add guesses: a wrong one is worse than asking the user.
- `ServerSetup` and `ClientFolder` detect the mod loader and the Minecraft version. If one is not certain, it stays
  unknown and the user sees a warning.
- For Forge and NeoForge, `ServerSetup` first asks `ForgeFiles` for the version in the `run` script, also if the
  server's file is a `.jar` next to it. Without such a script, it uses the folders in `libraries`, but only if they
  contain a single version. The Minecraft version of NeoForge follows from its
  [version number](https://docs.neoforged.net/docs/gettingstarted/versioning), except for snapshots.
  `NeoForgeVersion` contains this rule.
- `ModCopy` runs inside `Server.whileStopped`, which reserves the server as during a restore. Use it for any other change
  to the files of a stopped server.
- `ModCopy` gives the files their final names only after all of them are copied, and removes them again if something
  fails. It never replaces a file.

`mods.toml` files are read with the TOML module of Jackson, which the application already uses for JSON. They contain
nested tables and multi-line texts, which are easy to get wrong in a parser of our own.

## Tests

```bash
./mvnw test
```

To run one class, use `./mvnw test -Dtest=ServerProcessTest`.

The tests need no internet connection and no Minecraft server. `FakeServer` imitates a server console and runs as a real
process, and `VersionCatalogTest` uses a local web server.

### Interface tests

`InterfaceTest` starts the real application with its data in a temporary home folder. It opens the dashboard and
every tab in English and Russian, selects a server, saves settings, and starts and stops a server. It does not check how
the window looks or most dialogs, so check changes to those by hand in both languages.

The tests open windows for a few seconds. On Linux, they need a display:

- To keep the windows off your screen, install Xvfb and run `xvfb-run -a ./mvnw test`.
- If `DISPLAY` is not set, the tests are skipped, and the output says why. If the variable `CI` is `true`, they fail
  instead, so that a workflow without a display is noticed.

JavaFX writes a copy of the icon font for each icon, so the tests need about 700 MB in the temporary folder. They delete
the copies at the end, but not if you stop them early. If icons fail to load, delete old `+JXF*` files there.

`TestWindow` finds controls by their `fx:id` and only while they are shown. When you add tests:

- Check behavior, not the layout or the text of buttons.
- Wait for a condition with the `await` methods. Never use a fixed delay.
- Open the window in a `try` block. Closing it stops the servers and fails the test if the interface threw an exception.

The helper uses only JavaFX and JUnit. [TestFX](https://github.com/TestFX/TestFX) adds mouse and keyboard control, but
these tests do not need it, and it would be another dependency to keep compatible with JavaFX and JUnit.

## Change texts

Add each text to every `messages*.properties` file. `TextsTest` fails if a key or a placeholder
such as `%s` is missing in one of them.

To add a language:

1. Copy `messages.properties` to `messages_<code>.properties` and translate it.
2. Run `./mvnw test`. `TextsTest` checks every language that has a file.

The language then appears in the menu by itself, and is selected on the first start if the system uses it.
