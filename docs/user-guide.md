# User guide

- [Create a server](#create-a-server)
- [Add a server you already have](#add-a-server-you-already-have)
- [Start and stop](#start-and-stop)
- [Dashboard](#dashboard)
- [Invite players](#invite-players)
- [Console and players](#console-and-players)
- [World and rules](#world-and-rules)
- [Launch settings](#launch-settings)
- [Remove or delete a server](#remove-or-delete-a-server)
- [Backups](#backups)
- [Mods](#mods)
- [Add mods from your client](#add-mods-from-your-client)
- [Application menu](#application-menu)
- [New versions](#new-versions)
- [Where your data is](#where-your-data-is)
- [Portable version](#portable-version)
- [Solve problems](#solve-problems)

## Create a server

1. Click **New server**.
2. Enter a name and choose the server type:
   - **Vanilla** is the official server from Mojang.
   - **Paper** supports plugins. It comes from [PaperMC](https://papermc.io).
   - **Folia** is a version of Paper for servers with many players spread over the world. It also comes from PaperMC.
     Many Paper plugins [do not work with it](#folia).
   - **Purpur** is based on Paper, has more settings, and also supports plugins. It comes from
     [PurpurMC](https://purpurmc.org).
   - **Fabric** supports mods. It comes from [FabricMC](https://fabricmc.net).
   - **Quilt** is a mod loader similar to Fabric. It comes from [QuiltMC](https://quiltmc.org).
   - **Forge** supports mods. It comes from [Minecraft Forge](https://files.minecraftforge.net).
   - **NeoForge** supports mods. It comes from [NeoForged](https://neoforged.net).
3. Choose a version. At first, the list only has stable versions. To see others, turn on the switch below the list:
   - For Vanilla, Fabric, and Quilt, it adds snapshots. For Vanilla, it also adds very old versions.
   - For Paper and Folia, it adds versions that only have experimental builds, such as a Minecraft version that was just
     released. Experimental builds can damage worlds, so make a backup first.
   - For Purpur, it adds versions that are newer than the one Purpur currently recommends. They are experimental too, so
     make a backup first.
   - For Forge, it adds versions without a recommended build. Spawnkeeper then installs the latest build.
   - For NeoForge, it adds versions that only have beta builds. Beta builds can have more errors, so make a
     backup first.
4. Choose where to create it. Spawnkeeper makes a new folder there with the name of the server.
5. Click **Download and create**.

Spawnkeeper downloads the server directly from Mojang, PaperMC, PurpurMC, FabricMC, QuiltMC, Forge, or NeoForged. It
compares all files except those of Fabric with the checksum that their authors publish. For Paper, Folia, and NeoForge,
it chooses the newest stable build of the version. For Purpur, it chooses the newest successful build.

Fabric servers are different in two ways:

- Fabric does not publish a checksum for the server file. Spawnkeeper only checks that the file is complete and is for
  the version you chose.
- The file is a small launcher. When you start the server for the first time, it downloads Minecraft from Mojang and the
  Fabric libraries, so you need an internet connection. The first start can take longer.

Quilt, Forge, and NeoForge servers need an installation, which can take several minutes for Forge and NeoForge:

- Spawnkeeper downloads the official installer and runs it. The installer downloads the libraries of the mod loader, so
  you need an internet connection. Minecraft comes from Mojang.
- To stop the installation, click **Cancel**. If you cancel or the installation fails, Spawnkeeper deletes the files of
  the unfinished server and does not add it to the list.
- For Quilt, you can choose Minecraft 1.14.4 and later. Spawnkeeper installs the newest stable version of the Quilt
  loader.
- For Forge, you can choose Minecraft 1.17.1 and later. For NeoForge, you can choose 1.20.2 and later. NeoForge for
  1.20.1 runs the same mods as Forge, so create a Forge server instead. For other versions, run the installer
  yourself and [add the server](#forge-and-neoforge).

<a id="folia"></a>Folia servers have two limits:

- Folia runs parts of the world at the same time, so it only loads plugins whose authors marked them as compatible.
- Folia does not have the command that saves the world on request. Therefore, Spawnkeeper cannot back up a Folia server
  while it is running, and [automatic backups](#automatic-backups) do not work. Stop the server, then
  [make a backup](#backups).

If there is no connection or the download stops, click **Try again**.

If the version needs a newer Java than the one Spawnkeeper uses, a message tells you which one to install. Then choose
it in **Launch settings**.

The new server gets the first free port, starting from 25565, that no other server in the list uses. Players add a port
other than 25565 to the address, for example `192.168.1.5:25566`. The dashboard shows
[the whole address](#invite-players) and copies it.

## Add a server you already have

Click **Add existing** and choose the server's `.jar` file. The files stay where they are.

Servers that start from one `.jar` file should work, including Vanilla, Paper, Folia, Purpur, Fabric, and Quilt. For
Quilt, choose `quilt-server-launch.jar`, not `server.jar`, which is Minecraft without Quilt.

### Forge and NeoForge

Spawnkeeper can [create a Forge or NeoForge server](#create-a-server) for you. To add another one,
install it with the official installer first, and choose the file it creates:

- **Minecraft 1.17 and later:** choose `run.sh` or `run.bat`. Both work the same on Windows and Linux.
- **Older versions of Forge:** choose the `.jar` file whose name starts with `forge-`, but not the installer.

Spawnkeeper does not run the script. It only reads which version is installed and starts Java itself, so changes that you
made to the script, such as another Java, do not apply. Set them in **Launch settings**.

Options for Java in `user_jvm_args.txt` still apply, except the memory: Spawnkeeper takes it over when you add the server,
and then only **Launch settings** counts. If an option is in both places, **Launch settings** wins.

## Start and stop

The buttons next to the server name show only icons. Point to a button to see its name.

- **Start** asks you to accept the [Minecraft EULA](https://aka.ms/MinecraftEULA) the first time.
  If a server that is already running uses the same port, Spawnkeeper names it and asks before starting. **Restart**
  checks this too.
- **Stop** lets the server save the world and close.
- **Force stop** appears while the server is stopping. Use it only if the server hangs: world changes since the last
  save are lost.

If you close Spawnkeeper while servers are running, it offers to stop them first. Servers do not keep running without
it. If a world is being backed up or restored, or a server is being deleted, Spawnkeeper finishes that before it closes.

### Menu of a server

To use a server without selecting it first, right-click it in the list. With the keyboard, press the context menu key or
Shift+F10 to open the menu of the selected server. The menu contains the actions of the **Server** menu, and **Open**,
which shows the dashboard or a tab of the server. Actions that are not possible now are gray.

An action always applies to the server you clicked, and selects it. If the server you were working on has unsaved
changes, Spawnkeeper asks about them first. If you then choose **Keep editing**, nothing happens to either server.

## Dashboard

![The dashboard of a running server with its charts](images/dashboard.png)

Two buttons next to the state of the server switch between its two panes:

- **Dashboard** shows the statistics of the server.
- **Manage** shows the tabs: **Console**, **World & rules**, **Launch settings**, **Backups**, and **Mods**.

With the keyboard, press Ctrl+0 for the dashboard, and Ctrl+1 to Ctrl+5 for a tab. Actions that need a tab, such as
**Start**, which shows the console, open it by themselves.

While the selected server runs, the dashboard updates about once a second. A dash means that the server is stopped or
that the value is not available.

| Card | What it shows |
|---|---|
| Players | The players online, and how many can play at the same time. |
| Uptime | The time since the server started. |
| Port | The port from **World & rules**. While the server runs, this is the port it was started with, even if you changed the setting since. |
| Address for players | What players enter in Minecraft to join. See [Invite players](#invite-players). |
| CPU | The share of the whole processor that the server uses. If the processor has 8 threads, a server that keeps one of them busy shows about 12.5%. |
| Memory | The memory the server uses now, and the **Maximum memory** from **Launch settings**. Java also needs memory outside this limit, so the first number can be higher. |
| Network | The download (↓) and upload (↑) speed of the whole computer, not only of the server. Other programs count too, but players on the same computer do not. |

The groups below the cards show details. Most of them are also known while the server is stopped:

| Group | What it shows |
|---|---|
| Status | When the server was last started, how often it has crashed, and how often it was restarted automatically. Spawnkeeper counts from its own start, so these values are a dash until you start the server. |
| Server | The type, the Minecraft version, and the version of the Java program from **Launch settings**. Spawnkeeper reads them from the files of the server and of Java. Not every file contains them: for example, Paper and Purpur cannot be told apart before Minecraft 1.18. |
| Storage | The size of all worlds, of the `backups` folder, and of the whole folder of the server, which includes both. **Free disk space** is what is left on the disk with that folder. |
| Backups | The time of the last backup, whether it was successful, and when the next automatic one is planned. If an automatic backup has failed, the **Backups** tab shows the reason. |

The groups **Server**, **Storage**, and **Backups** read the files again when you open the dashboard, after a backup, and
then about once a minute. Large worlds can take a while, and until then the sizes are a dash. Spawnkeeper does not follow
links to other folders: if a world or the `backups` folder is a link, its size stays unknown.

The charts below the groups show the values of the cards over time:

- They begin when the server starts, and go back up to one hour. Spawnkeeper records all running servers, not only the
  selected one.
- Point to a chart to see the value at that time.
- A gap means that the server was stopped or that the value was not available.
- The dashed line in the memory chart is the **Maximum memory** from **Launch settings**.
- **Highest since the start** is the highest value since the server last started. It stays until the next start.

The charts are not saved, so they start again when you close Spawnkeeper.

## Invite players

1. Open the dashboard. **Address for players** shows the address of the server.
2. Click the button next to it to copy the address, and send it to the players.
3. In Minecraft, players enter it under **Multiplayer** > **Add Server** or **Direct Connection**.

The address contains the port only if it is not 25565, because Minecraft uses that one by default.

The list offers all addresses of your computer that can be useful:

| Address | Who can use it |
|---|---|
| For example `192.168.1.5`, with the name of a network adapter | Players in the same network, such as your Wi-Fi at home. |
| `localhost` | Only you, on the computer that runs the server. |

If your computer has several network addresses, the first one is most likely the right one. Addresses of a VPN or of
virtual machines come after it. If players use the same VPN as you, choose its address.

If `server-ip` is set in **World & rules**, the server only accepts players at that address, so the list shows no
others. A changed address or port counts after a restart, so the dashboard shows the previous one until then. Spawnkeeper
does not see a port that is set in **Server arguments**.

### Play over the internet

An address from the list only works in the same network. For players in other places:

1. Set up port forwarding in your router: it must send the server's port (TCP) to your computer.
2. Allow Java or the port in the firewall of your computer.
3. Find out the public address of your internet connection, for example on the status page of your router. Send it to
   the players, and add the port if it is not 25565, for example `203.0.113.5:25566`.

Spawnkeeper does not do this for you and does not ask any service for your public address. Some internet providers
share one public address between several customers, and then port forwarding does not work.

Anyone who knows a public address can try to join. Keep `online-mode` on and use a whitelist.

## Console and players

Type a command and press Enter. A leading `/` is optional. Press the up and down arrow keys to repeat earlier commands.

The console shows the last 5,000 lines. To copy some, select them and press Ctrl+C. The complete log is in the `logs`
folder of the server, or in `server.log` for Minecraft 1.6 and earlier.

The parts of a line have different colors, so the message is easy to find:

| Part | Color |
|---|---|
| Time, thread, and source | Gray |
| Level | Blue for `INFO`, purple for `DEBUG` and other details, yellow for `WARN`, and red for `ERROR` and `FATAL` |
| Message | The normal text color. In a warning or an error, it has the color of the level. |
| Your commands | Green |

The lines of a stack trace have the color of the warning or error they belong to. Only the start of a line decides its
colors, so players cannot imitate errors in the chat. Lines in an unknown format are normal text. Copied and saved lines
are plain text without colors.

The buttons on the left side of the console, and the menu that opens when you right-click it, have more actions:

- **Find in console** (Ctrl+F) marks a text in all lines that contain it. Press Enter or F3 to go to the next line,
  and Shift+Enter or Shift+F3 to go to the previous one. Uppercase and lowercase letters are the same. Press Esc to
  close the search.
- **Only warnings and errors** hides all other lines, also your commands and the answers to them. Lines that belong to
  an error, such as the rest of a stack trace, stay visible. Turn it off to see all lines again. If you select a line
  first, it stays in view, so you can read what happened before it. The search only finds lines that are not hidden.
- **Copy all lines** and **Save as file** include the lines that are hidden. The output can contain IP addresses and
  names of players, so check it before you share it.
- **Open logs folder** shows the complete log files. The folder does not exist before the first start, and Minecraft
  1.6 and earlier do not have it.
- **Go to end** appears when you have scrolled up. It returns to the newest line.

To see only new lines, for example before you test a mod, select **Clear console** (the eraser button on the left side
of the console), or right-click the console and choose it there. This removes the lines from Spawnkeeper only. The log
files of the server are kept.

Long lines continue on the next row. To show each line in one row and scroll sideways instead, turn off **Wrap lines**
(the arrow button on the left side of the console). The choice applies to all servers and stays after a restart. A
wrapped line is still copied as one line.

The console follows new lines while it shows the newest one. If you scroll up to read older lines, it stays there.
Select **Go to end**, scroll back, or send a command to follow new lines again. A line that you found also stays in view
until you do this or close the search.

Before Minecraft 1.6, a player whom you kick or ban stays in the list until the server stops or they join and leave
again.

Right-click a player to kick or ban them, or to make them an operator.

## World and rules

![The World and rules tab with the main server settings](images/properties.png)

This tab edits the `server.properties` file. The main settings are at the top, and all others are below. Use
**Find a setting** to search.

Spawnkeeper checks these settings when you change them and save:

| Setting | Allowed values |
|---|---|
| Port (`server-port`) | 1 to 65535 |
| Maximum players (`max-players`) | 0 to 2147483647 |
| View distance (`view-distance`) | 2 to 32 chunks |

If you select or add another server, change the language, remove the server, or close the window before you save,
Spawnkeeper asks whether to save the changes, discard them, or keep editing. This also applies to **Launch settings**.
If the changes cannot be saved, the form stays open. Switching between the tabs or to the dashboard
keeps your changes.

If a value is wrong, Spawnkeeper marks it, explains what is allowed, and saves nothing until you correct it. Other
settings are saved without a check.

Changes apply when the server starts, so restart it if it is running. A new server shows only the main settings until
its first start, because the server creates the rest itself.

## Launch settings

![The Launch settings tab with memory, Java, and restart options](images/settings.png)

| Setting | What it does |
|---|---|
| Starting memory, Maximum memory | How much memory the server gets, in megabytes. Leave some for your system and the game. |
| Server file | The `.jar` file to run. To update a server, back up the world, put the new file in the server's folder, and choose it here. For Forge and NeoForge, this is `run.sh` or `run.bat`: run the new installer in the same folder, and Spawnkeeper starts the new version. |
| Java program | The Java that runs this server. Leave it empty to use the same one as Spawnkeeper. |
| Java arguments | Additional options for Java, for example `-XX:+UseZGC` or `-Dname=value`. Set the memory with the two settings above, not here. |
| Server arguments | Additional options for the server, for example `--port 25566`. |
| Restart automatically after a crash | Restarts up to 3 times in a row. The count starts again after 10 minutes without a crash. You can [change both numbers](#technical-settings). |
| Skip the 20-second wait | Starts an outdated server version without its warning delay. |
| Show the server's own window | Opens the window that Minecraft servers include. |

Separate arguments with spaces. If an argument contains spaces, put double quotes around it: `"-Dname=two words"`. Single
quotes and backslashes have no special meaning, and an argument cannot contain a double quote. No shell is involved, so
variables such as `%PATH%` or `$HOME` are not replaced.

**Create start script** saves a `.cmd` or `.sh` file that starts the server without Spawnkeeper. The script contains
the current settings and folder, so create it again if you change them.

## Remove or delete a server

**Remove from list** in **Launch settings** or in the [menu of the server](#menu-of-a-server) only removes the server
from Spawnkeeper. Its files stay on your computer.

To delete a server completely, stop it and click **Delete with files**, the red trash can at the end of the buttons next
to the server name. You can also choose **Delete with files** in the [menu of the server](#menu-of-a-server), or
**Server** > **Delete with files** in the application menu. Spawnkeeper shows the full path of the folder and asks
first. This deletes the worlds and the backups in the folder permanently: they do not go to the recycle bin or trash.
Copy the backups you need to another place before.

- **Other files stay.** Spawnkeeper deletes only what it recognizes as server files, such as worlds, plugins, mods, and
  logs. If the folder contains anything else, the confirmation lists what will be deleted and what will stay. If it
  does not, the folder is deleted too.
- **Start scripts:** `run.sh` and `run.bat` are only deleted if they start Forge or NeoForge. Scripts you wrote yourself
  and downloaded installers stay.
- **Links are not followed.** A symbolic link in the folder is deleted, but not the files it points to.
- **Some folders are refused:** a folder that contains another server from the list, that is itself a link, or that is
  also used for other things, such as your home folder, `Downloads`, a whole drive, or the folder of the game.
- **The server must not be in use,** by a backup or by another program.

If some files cannot be deleted, a message says so and the server stays in the list. The files that were already deleted
cannot be brought back. Close the programs that use the rest and try again.

## Backups

![The Backups tab with one backup](images/backups.png)

**Back up now** saves the world as a `.zip` file in the server's `backups` folder. It also works while the server is
running, but if the server stops or crashes meanwhile, no backup is made. If a [Folia](#folia) server is running, a
message asks you to stop it first. A backup contains
the Overworld, the Nether, and the End, but not plugins, mods, or settings.

To restore a backup, stop the server, select the backup, and click **Restore**. Then choose what happens to the current
world, including its Nether and End:

- **Keep the current world** moves it to a `before-restore-...` folder inside `backups`. This is always selected first.
- **Overwrite the current world** deletes it permanently, after you confirm it once more. Use this if you do not need the
  world and want to save space. It only works with a complete backup that contains the current world and nothing else.

In both cases, the backup is extracted before the current world is touched, so the disk needs enough free space for both
worlds. If the restore fails, the current world stays. If an overwritten world cannot be deleted completely, the backup
is still restored, and the rest stays in the list as a `before-restore-...` folder that you can delete later.

The world folder can be a link, for example to another disk, and can contain links:

- A backup contains the files that the links lead to. If a link is broken, or leads to a folder that contains the world
  or its backups, no backup is made, and a message names the link.
- A restore puts a normal folder in the server's folder, not on the other disk. Only the link moves to the
  `before-restore-...` folder, and the files it leads to stay where they are. To return to the previous world, move the
  link back. A link with a relative path does not work until then. If you overwrite the world, only the link is deleted.

The tab shows the size of each backup and of all of them together. It also lists the `before-restore-...` folders, which
can take up as much space as the world itself. Spawnkeeper cannot restore them. To return to a previous world, stop the
server and move the world folders back in the file manager.

To free up space, select a backup or a `before-restore-...` folder and click **Delete**. This also works while the server
is running. The files are deleted permanently and do not go to the recycle bin or trash, so make sure that you no longer
need the world: a `before-restore-...` folder may contain its only copy.

- **Links are not followed.** A link in the folder is deleted, but not the files it leads to. Their size is not counted.
- **A world in use is kept.** If you made the server use a world inside a `before-restore-...` folder, that folder cannot
  be deleted.
- **If some files cannot be deleted,** a message names one of them. The rest is already gone, so do not use what is left
  as a world. Close the programs that use the files and try again.

All backups are on the same disk as the server, so copy important ones to another disk.

### Automatic backups

Automatic backups are off until you choose under **Automatic backups** when they are made:

- **At an interval:** every few hours. The first backup is made soon after you choose this.
- **Every day** at a set time, in steps of half an hour. The first backup is made when this time comes next.
- **Every week** at a set time, on the days you select.

**Automatic backups to keep** sets how many of them stay. All settings apply at once, and the tab shows when the next
backup is planned.

- **When they are made.** Spawnkeeper must be open and the server must be running. If the server is starting, stopping,
  or busy with other backup work, the backup waits.
- **Stopped servers are skipped,** because their world does not change. If a backup became due while the server was
  stopped or Spawnkeeper was closed, one backup is made soon after the server runs again, however many were missed. This
  is the same for set times, so a backup planned for the night can be made during the day. After that, the set times
  apply again.
- **Set times use the clock of your computer.** When daylight saving time begins or ends, there is still exactly one
  backup on each planned day. If the clocks skip the set time, the backup is made up to an hour later than usual.
- **Old ones are deleted** permanently, but only after a new backup has succeeded, so there must be space for one more.
  Only automatic backups are deleted, never those you made yourself or `before-restore-...` folders. If you turn
  automatic backups off, the existing ones stay.
- **To keep an automatic backup for good,** rename its file, for example to `before the update.zip`. Automatic backups
  are the files named `auto-`, the date, and the time, so do not give such a name to your own files.
- **Folia is not supported,** because a running [Folia](#folia) server cannot save its world on request. The
  **Backups** tab says so. A schedule that was already set does nothing and causes no errors. You can turn it off,
  or keep it for another type of server in the same folder.
- **If a backup fails,** the list of servers shows "backup problem", and the **Backups** tab shows the reason until a
  backup succeeds. Spawnkeeper tries again after an hour, unless you [change this time](#technical-settings).

## Mods

The **Mods** tab installs, updates, and removes mods from [Modrinth](https://modrinth.com). It works with Fabric,
Quilt, Forge, and NeoForge servers, both those that you create in Spawnkeeper and those that you add with **Add
existing**.

On a Quilt server, Spawnkeeper offers mods for Quilt and for Fabric, because Quilt can load both:

- Most mods for Fabric work with Quilt, but not all. If the server does not start after you add one, remove it again.
- If a mod has a release for Quilt, Spawnkeeper installs that one, even if there is a newer one only for Fabric.
- Many mods need **Fabric API**, which also works with Quilt. For older versions of Minecraft, Quilt has a replacement,
  **Quilted Fabric API**, and a few mods need exactly that one. The server does not start with both, so Spawnkeeper
  never installs them together. If a mod needs the replacement, the plan shows that it replaces Fabric API. The same
  applies to **Fabric Language Kotlin** and **Quilt Kotlin Libraries**.

On a NeoForge server, Spawnkeeper only offers mods that their authors marked for NeoForge, not those for Forge. NeoForge
for Minecraft 1.20.1 is different: it runs mods for Forge, so Spawnkeeper offers those. For test versions of NeoForge
that are made for snapshots of Minecraft, it cannot determine the Minecraft version and does not install mods.

Spawnkeeper reads the mod loader and the Minecraft version from the server file that is chosen in **Launch settings**.
If it cannot determine them for certain, it says so and does not install anything. The server file must be the one that
the installer created. For Quilt, this is `quilt-server-launch.jar`. For Forge and NeoForge, it is `run.sh` or
`run.bat`, or for older versions of Forge the `.jar` file whose name starts with `forge-`.

1. Stop the server and back up its world. Backups do not contain mods.
2. Click **Add mods**, search, and select one or more mods. The list contains only mods that have a version for your
   server.
3. Click **Continue** and check the changes. Mods that the chosen ones require are added.
4. Click **Install**. Spawnkeeper downloads all files and checks that they are not damaged before it changes the server.

Spawnkeeper prefers releases over test versions. If an update is available, the mod shows it, and the button with the
arrow installs it. **Update all** installs all of them. The previous file is deleted.

Spawnkeeper finds required mods in the information on Modrinth, which authors sometimes leave incomplete. If the server
does not start and its console names a missing mod, install that one too. Many mods for Fabric need **Fabric API**.

You can also copy files to the `mods` folder yourself. To recognize them, Spawnkeeper sends their checksums to
Modrinth, but not the files or their names. Mods that Modrinth does not know are shown with their file name, and are not
updated.

### Copy mods to your client

To join a server with mods, your own game usually needs some of them too, in the same versions.

1. Install the mod loader of the server, Fabric, Quilt, Forge, or NeoForge, for the same Minecraft version in your
   launcher, and close the game. Spawnkeeper does not do this for you and does not check it.
2. In the **Mods** tab, click **Copy to client** and choose the client. Spawnkeeper suggests clients with mods in the
   usual places. For others, click **Browse** and choose the game folder.
3. Check the list. Nothing changes until you click **Apply**.

| Group | What it means |
|---|---|
| Needed to join the server | Selected for you, together with the mods that they require |
| Optional | Work without the client. Select them if you want them in the game too. |
| Not known if the client needs them | Modrinth does not say it, or does not know the mod. See the page of the mod. |
| Skipped | Only the server needs them |

If the client has another version of a mod, or another file with the same name, it is not selected. If you select it, the
old file moves to a `mods-replaced-...` folder next to `mods`. Spawnkeeper never deletes mods of the client, and does not
remove those that you have removed from the server.

## Add mods from your client

If you already play with mods, Spawnkeeper can copy the ones that the server needs too. The server must have a mod
loader, such as Fabric. An official Mojang server ignores mods. A Quilt server can also use mods for Fabric.

1. Stop the server, open the application menu, and choose **Server** > **Add mods from a client**.
2. Choose the folder of your Minecraft client. Spawnkeeper suggests the usual places of the official launcher, Prism
   Launcher, MultiMC, the Modrinth App, and CurseForge. For others, click **Browse** and choose the game folder or its
   `mods` folder.
3. Check the selection, and click **Copy to server**.

| Group | What it contains |
|---|---|
| Needed on both client and server | Selected at first, except mods that are in several files or made for another mod loader |
| Server only | Mods that only do something on a server |
| Client only | For example, maps or graphics mods. The server does not need them. |
| Unknown | Mods that do not clearly say where they are needed. This is common for Forge and NeoForge. Look at the description of the mod if you are not sure. |
| Already on the server | These are skipped, also if the version is different |
| Damaged files | Files that Spawnkeeper cannot read |

The groups show what the mods say about themselves, which is not always right. Mods that the selected ones need are added
by themselves, and the window tells you if one is missing. It also warns you if the Minecraft version or mod loader of the
client and the server are different or could not be detected.

Spawnkeeper never changes the client folder, and never replaces mods on the server. It does not copy the settings of the
mods, which are usually in the `config` folder.

## Application menu

The button in the upper-left corner of the window opens the application menu.

| Menu | What it contains |
|---|---|
| File | Create or add a server, save the changes in the open tab, and exit |
| Edit | Undo, redo, cut, copy, paste, and select all, for text fields and the console, and the search in the console |
| View | The dashboard, the tabs, and full screen |
| Server | Start, stop, back up, remove, or delete the selected server, and more |
| Window | Minimize and maximize |
| Language | The available languages |
| Theme | The look of Spawnkeeper: **System**, **Light**, or **Dark** |
| Help | This guide, keyboard shortcuts, releases, the check for new versions, problem reports, third-party software, and a description of Spawnkeeper with its version |

| Shortcut | Action |
|---|---|
| Ctrl+N | Create a server |
| Ctrl+O | Add an existing server |
| Ctrl+S | Save the changes in the open tab |
| Ctrl+F | Find a text in the console |
| F3, Shift+F3 | Go to the next or previous line with the text |
| Ctrl+0 | Open the dashboard |
| Ctrl+1 to Ctrl+5 | Open a tab |
| F1 | Show and change the shortcuts |
| F11 | Full screen |
| Ctrl+Q | Exit |

To change a shortcut, choose **Help** > **Keyboard shortcuts**, click the shortcut, and press the new keys. You can also
give one to actions that have none, such as **Start**. The shortcuts for editing text, such as Ctrl+C, cannot be
changed.

Changing the language does not affect running servers.

### Theme

Spawnkeeper is dark until you choose another look in the **Theme** menu:

- **System** is light or dark like your operating system, and changes together with it. On Linux, this depends on the GTK
  theme. If your desktop is dark but Spawnkeeper is light, choose **Dark**.
- **Light** is easier to read in bright light.
- **Dark** is the look that Spawnkeeper had before it had themes.

The theme changes at once. Unsaved changes stay in their fields, and running servers are not affected.

## New versions

When Spawnkeeper starts, it asks GitHub whether a newer version was released. If so, a link to it appears below the list
of servers. Spawnkeeper never downloads or installs a new version by itself. Without an internet connection, nothing
happens.

The check is on by default because only the latest version gets security fixes, and you would not learn about them
otherwise. The request contains no information about you, your computer, your servers, or your version of Spawnkeeper.
As with any website, GitHub sees your IP address.

To turn the check off, open the application menu and clear **Help** > **Check for new versions**. Spawnkeeper then does
not contact GitHub at all, unless you open a link. This choice is saved together with the language. **Help** > **About
Spawnkeeper** shows the version you have.

## Where your data is

| Data | Installed version | Portable version |
|---|---|---|
| List of servers, language, theme, and shortcuts | `.spawnkeeper` in your home folder | `data` in the Spawnkeeper folder |
| Log files of Spawnkeeper | `.spawnkeeper` in your home folder | `data` in the Spawnkeeper folder |
| New servers, unless you choose another place | `Spawnkeeper` in your home folder | `servers` in the Spawnkeeper folder |
| Backups | `backups` in the folder of each server | `backups` in the folder of each server |
| Technical settings, if you create the file | `.spawnkeeper` in your home folder | `data` in the Spawnkeeper folder |
| Settings of automatic backups | `.spawnkeeper` in your home folder | `data` in the Spawnkeeper folder |

Only one copy of Spawnkeeper can use the same data at a time. The installed version and portable versions in different
folders have separate data, so they can be open together.

Some network drives do not support this check. If your data is on one, do not open Spawnkeeper twice.

## Technical settings

Some values that rarely need a change are not in the window. To change them:

1. In the folder with the list of servers, shown in [Where your data is](#where-your-data-is), create a text file with
   the name `spawnkeeper.properties`.
2. Add a line for each value you want to change, for example `backup.save-timeout-seconds=300`.
3. Restart Spawnkeeper.

| Setting | Default | Meaning |
|---|---|---|
| `service.mojang.url` | Mojang's version list | Address of the list of Minecraft versions |
| `service.paper.url` | `https://fill.papermc.io/` | Address of the PaperMC downloads service, for Paper and Folia |
| `service.purpur.url` | `https://api.purpurmc.org/` | Address of the Purpur downloads API |
| `service.fabric.url` | `https://meta.fabricmc.net/` | Address of Fabric Meta |
| `service.quilt.url` | `https://meta.quiltmc.org/` | Address of Quilt Meta |
| `service.forge.url` | `https://maven.minecraftforge.net/` | Address of the Maven repository of Forge |
| `service.forge-promotions.url` | Forge's list of promoted builds | Address of the list of recommended Forge builds |
| `service.neoforge.url` | `https://maven.neoforged.net/releases/` | Address of the Maven repository of NeoForge |
| `service.modrinth.url` | `https://api.modrinth.com/v2/` | Address where mods are searched |
| `service.releases.url` | Releases on GitHub | Address of the list of Spawnkeeper versions |
| `download.stall-timeout-seconds` | 30 | How long a download may receive no data before it is stopped |
| `release-check.timeout-seconds` | 15 | How long the search for a new version of Spawnkeeper may take |
| `backup.save-timeout-seconds` | 60 | How long a running server may take to save its world before a backup |
| `backup.retry-delay-minutes` | 60 | Time between a failed automatic backup and the next attempt |
| `server.automatic-restarts` | 3 | How often in a row a crashed server is restarted, if this is turned on for the server |
| `server.stable-uptime-minutes` | 10 | After how many minutes without a crash this count starts again |
| `console.lines` | 5000 | How many lines the console shows |
| `usage.interval-millis` | 1000 | Time between two measurements of the resource usage |
| `folder.open-timeout-seconds` | 10 | How long to wait on Linux for the program that opens a folder |
| `log.file-size-kb` | 1024 | Size of one log file |
| `log.files` | 2 | Number of log files |
| `log.level` | `INFO` | The lowest level that is written to the log file: `ERROR`, `WARN`, `INFO`, or `DEBUG`. `DEBUG` writes the most |

If a name is wrong or a value cannot be used, Spawnkeeper uses the default and writes a warning to its log file. The
[default file](../src/main/resources/spawnkeeper.properties) shows which values are allowed.

**Only enter addresses you trust.** The services decide which server files are downloaded, and these programs run on
your computer. Addresses must start with `https://`. Mod files always come from Modrinth's own file server.

## Portable version

The portable version runs without installation and keeps its data in its own folder.

1. Download the file with `portable` in its name and extract it to a place where you can create files. Do not start it
   from inside the archive.
2. In the `Spawnkeeper` folder, start `Spawnkeeper.exe` on Windows, or `bin/Spawnkeeper` on Linux. Linux also needs
   GTK 3, which most desktop systems include.

**Move it.** Close Spawnkeeper and move the whole `Spawnkeeper` folder. Servers and Java programs inside that folder keep
working, also when the drive letter changes. Those in other places stay where they are. Start scripts contain the full
path, so create them again. The folder works only on the operating system it was made for.

**Update it.** Close Spawnkeeper, extract the new version to another place, and move the `data` and `servers` folders from
the old version to the new one, along with anything else you added.

The portable version does not see the servers of an installed version. Click **Add existing** to add them, but do not run
the same server from both at once.

## Solve problems

**Report a problem.** Spawnkeeper writes what it does and unexpected errors to `spawnkeeper.0.log`. Older messages are
in `spawnkeeper.1.log`. [Where your data is](#where-your-data-is) shows the folder. Each file can grow to about 1 MB,
and the oldest messages are then deleted. Add the part about the problem to your
[report](https://github.com/justedlev/spawnkeeper/issues/new/choose), but check it for private data first, because
reports are public. Spawnkeeper leaves out console commands, server output, player names, IP addresses, server names,
and folders, but lines from older versions can contain folder names, which often include your user name.

Each line shows the time, the level, the process ID, the thread, the part of Spawnkeeper, and the message:

```text
2026-01-15T12:00:00.123+02:00  INFO 12345 --- [           main] i.g.j.s.SpawnkeeperApplication           : Spawnkeeper started
```

A server appears as `Server` with 8 characters, for example `Server 3f2a9c1e`. To find out which one it is, search for
these characters in `servers.json` in the same folder. The `id` of the server begins with them.

**"This server needs a newer version of Java."** Install the version the server needs, then choose its `java` program
(`java.exe` on Windows) in **Launch settings**.

**An old server crashes right after it starts.** Old Minecraft versions may not work with a new Java. Install an older
Java, for example Java 8 for Minecraft 1.16 and earlier, and choose it in **Launch settings**.

**"Failed to bind to port" in the console.** Another program or server already uses this port. Stop it, or change the
port in **World & rules**. Every server that runs at the same time needs its own port. Spawnkeeper warns only about
servers that it runs itself, not about other programs.

**Friends cannot connect over the internet.** Your router must forward the server's port to your computer, and your
firewall must allow it. Spawnkeeper does not set this up. See [Play over the internet](#play-over-the-internet).

**"The server did not confirm that the world was saved."** The server took longer than 60 seconds to save. Try again
later, stop the server and back it up then, or [allow more time](#technical-settings). Servers older than Minecraft
1.5.2, and CraftBukkit for 1.6 and earlier, do not confirm it reliably. Always stop them before a backup.

**Spawnkeeper could not read its saved data.** One of the files in the `.spawnkeeper` folder, or in `data` for the
portable version, is damaged. Move `servers.json`, `backups.json`, and `settings.json` out of that folder, start Spawnkeeper, and add
your servers again. Your worlds are not affected.

**Spawnkeeper is already open.** Another copy uses the same data. Look for its window, also on other desktops. A copy that
is still stopping its servers counts as open. If there is no window, end the Spawnkeeper process in Task Manager on
Windows or the system monitor on Linux, or restart the computer. You do not need to delete any file.

**Spawnkeeper cannot save its data in this folder.** The portable version is in a protected place, such as
`Program Files` or a read-only drive. Move its folder to a place where you can create files. For the installed version,
check that your user account can change the `.spawnkeeper` folder and the `spawnkeeper.lock` file in it.
