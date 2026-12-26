# Spawnkeeper: agent instructions

Spawnkeeper is a JavaFX desktop application for Windows and Linux that manages Minecraft servers. It is a single-module
Maven project.

Read these before larger changes, and update them when the behavior they describe changes:

- [Development guide](docs/development.md): packages, how the main parts work, and how to add texts or languages.
- [Release guide](docs/releasing.md): versions, workflows, and installers.
- [User guide](docs/user-guide.md): what the application does, from the user's side.

## Commands

Use the Maven Wrapper (`mvnw.cmd` on Windows). There is no separate linter or formatter.

```bash
./mvnw -B verify                          # Full check, the same as in CI
./mvnw -B test -Dtest=ServerProcessTest   # One test class
```

To run the application, use a separate home folder. Otherwise it reads and changes the user's real server list in
`~/.spawnkeeper`:

```bash
./mvnw clean package && java -Duser.home=/tmp/spawnkeeper-test -jar target/spawnkeeper-*.jar
```

The entry point is `SpawnkeeperLauncher`. JavaFX refuses to start `SpawnkeeperApplication` from the class path.

## Code rules

- **Java 25.** Do not use newer language features or APIs, even if your JDK is newer. CI builds with JDK 25.
- **Windows and Linux.** Code and tests must work on both, including paths, line endings, and file locking.
- **JavaFX stays in the interface.** Only the package `ui` and `SpawnkeeperApplication` may use it.
- **Threads.** Run slow work through `Background`. Server threads never touch the interface; `MainController` polls
  their state instead. `ServerProcess` must stay thread-safe.
- **Errors.** Throw `UserException` with a text key for problems the user can solve. Let other exceptions reach the
  interface, which shows them with `Texts.describe`.
- **Texts.** Never hardcode text shown in the interface. Add each key to both `messages.properties` and
  `messages_ru.properties`, with the same placeholders.
- **Controllers** receive their services through a constructor that takes `UiContext`.
- **Functional style.** Return `Optional` for "nothing found", and use streams for loops that only filter, map, or
  collect. Write `Optional` and Vavr's `Try` as one chain of methods, with each step as its own `map` or `filter`, not
  nested in `of` or split by `isPresent` and `get`. Use Vavr only for the `Try` pattern in the [development
  guide](docs/development.md#code-style), and Lombok for constructors and accessors without logic. Never hide an
  exception in a `Try`, `Optional`, or stream. Keep loops and `try`/`catch` where work must stop at the first error or
  be undone.
- **Comments** explain why, not what. Match the style of the surrounding code.

## Protect user data

Mistakes here can destroy a player's world or server list:

- Save application data and configuration files through `SafeFiles`, so an interrupted write does not damage them.
- Get data locations from `AppStorage`, not from `user.home`. The portable version keeps its data in its own folder.
- Back up and restore through `WorldBackup`, not `Backups` directly. It reserves the server and coordinates saving.
- Change other files of a stopped server, such as mods, inside `Server.whileStopped`.
- If saved data cannot be read, stop with an error. Continuing with an empty list would overwrite it.
- Patterns in `LogEvents` must not match chat messages, or players could fake server events.

## Tests

- Add or update tests when behavior changes. They use JUnit and must not need the internet or a real Minecraft server.
- Use `FakeServer` for server processes, a local web server for downloads, and `@TempDir` for files.
- `InterfaceTest` covers the main paths of the interface in English and Russian. Extend it when you change them. It does
  not check how the window looks or most dialogs, so check such changes by hand in both languages, or say that you did
  not.

## Do not change

- **Version numbers and `CHANGELOG.md`.** release-please updates them, including the versions between the
  `x-release-please` markers in `README.md` and `docs/development.md`. Keep the markers.
- **`--win-upgrade-uuid`** in `packaging/build-installer.sh`. Windows uses it to replace the previous version.
- **The MaterialFX workarounds**, unless you have checked that the problem is gone. The development guide explains why
  the application uses the standard `ComboBox` and imports the stylesheet directly.

## Commits and pull requests

- Use [Conventional Commits](https://www.conventionalcommits.org) for commits and pull request titles. The title becomes
  the changelog line and decides the next version, so write it for users: `fix: keep the console open after a restart`.
- Target `develop`, not the default branch `main`, and fill in the
  [pull request template](.github/PULL_REQUEST_TEMPLATE.md). Pull requests are merged with a squash,
  except between `develop` and `main`, which need a merge commit.
- If a pull request is related to an issue, reference the issue in the commit messages too, not only in the pull request
  description. At the end of the message, before any `Co-Authored-By` lines, add `Closes: #56` if the pull request
  resolves the issue, or `Refs: #56` if it is only related. GitHub closes the issue when the commit reaches `main`.
