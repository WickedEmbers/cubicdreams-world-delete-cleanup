# CubicDreams - World Delete Cleanup: guide

Everything about version 1.2.2, for players and for anyone who wants to build or change the mod. The short version is in the [readme](README.md), and the history is in the [changelog](CHANGELOG.md).

## Please choose carefully

**Be careful: this mod deletes files for good.** It has many safety checks, but no test can cover every computer and every mod. In theory, it could still offer something you want to keep.

- Look at every ticked line before you press **Remove ticked**, and hover over it to see exactly which files it means.
- Untick whatever you aren't sure about. The list can include your backups of that world.
- Removed files don't go to the recycle bin and can't be brought back. If something matters to you, copy it somewhere safe first.

## Purpose

When you delete a singleplayer world from the in-game world list, Minecraft removes `saves/<world>/` but leaves behind files that other mods keep for that world in other folders. This mod notices the delete and opens a screen that lists those leftovers, all **ticked**, so one click on **Remove ticked** clears everything.

The same screen has a second section, **Other leftovers (not ticked)**. It lists data from worlds deleted earlier and from servers you joined. Nothing there is ticked, so nobody deletes it by accident.

## How it works

1. **Before the delete:** a mixin on Minecraft's `LevelStorageSource.LevelStorageAccess.deleteLevel()` copies `level.dat` and the data packs for the re-roll, and reads three names from the world:
   - its folder name;
   - its display name from `level.dat`;
   - its FTB Teams ID from `ftbteams/ftbteams.snbt`.
   Each mod names its files after one of these.
2. **After the delete:** if Minecraft's delete threw an error, or the folder still exists, the mod does nothing. Otherwise it looks for these as soon as the world list is back on screen, which is right away:

| Mod | What it left | Where | Named after |
|---|---|---|---|
| Extreme Sound Muffler 3.57 and 4.07 | anchors | `ESM/<display name>/` | display name (ESM's own `FileUtil.findAvailableName` rule) |
| FTB Chunks 2101.1.25 | map and waypoints | `local/ftbchunks/data/<ID>/` | FTB Teams ID stored inside the world |
| JEI 19.76.1.484 | bookmarks, lookup history | `config/jei/world/local/<folder>/` | folder name, with characters such as dots replaced by `_` |
| Simple Backups 4.0.30 | backup zips | `<outputPath>/<folder>/` (for example `simplebackups/`) | folder name; `outputPath` and `createSubDirs` are read from `config/simplebackups-common.toml` |
| Minecraft | Edit World > Make Backup zips | `backups/<date>_<folder>.zip` | folder name |

   JourneyMap 6.0.11 is not on this list because it already adds its own **Delete JourneyMap World Data** checkbox (ticked by default) to the delete confirmation. This was tested to work alongside it. If you untick that checkbox, the map is listed here under the deleted world, unticked, with "(kept by JourneyMap)".

3. **Never ticked by default.** The rule: if it isn't certain that something belongs only to the deleted world, it isn't ticked, and the line says why in orange.
   - "(shared with …)": another existing world uses it too. This happens with a *copied* world, which keeps the same display name and FTB ID, and with two folder names that become the same file name.
   - "(another world may use it)": a world in `saves/` can't be read, or `saves/` itself can't.
   - "(outside this game folder)": the folder really lies elsewhere, so another copy of the game may use it too.
   - "(the world was only a link)": the entry in `saves/` was a link, so the world itself still exists somewhere else.
   - "(kept by JourneyMap)": you unticked JourneyMap's own checkbox.
   - Every item in "Other leftovers":
     - ESM folders with no matching world, including `ServerWorld`, which ESM shares between all servers;
     - FTB Chunks map folders whose ID belongs to no existing world (a deleted world, or a server you joined);
     - JEI folders for missing worlds or for servers;
     - JourneyMap `sp` folders with no world, and all `mp` (server) folders;
     - Simple Backups folders with no world;
     - vanilla backups of worlds that no longer exist.
4. **Safety:**
   - Every folder and link in `saves/` counts as an existing world, also with a damaged `level.dat`. Names that Windows or macOS may treat as one count as the same name: "Foo" and "foo", and accented letters stored in two ways.
   - `date_Foo (1).zip` is a backup of "Foo (1)", not of "Foo". Only two backups of "Foo" made within the same second look like that too. If such a file could belong to a world that still exists, it isn't listed at all.
   - When you press the button, everything is looked up again. Only what you saw and ticked is removed, and only if nothing about it changed.
   - Only things that lie directly in a mod's own folder can be removed. This is checked when listing and again right before deleting.
   - Links are removed, never followed. This includes Windows junctions.
   - A folder is only offered if it is in the mod's folder under that very name. Windows also answers to short names such as `LONGWO~1`, which could lead to another world's folder.
   - A Simple Backups folder is only offered if it contains nothing but `.zip` files. Files that Finder and Explorer add by themselves (`.DS_Store`, `desktop.ini`, `Thumbs.db`) don't count.
   - The mod refuses a Simple Backups `outputPath` that is the game folder, a parent of it, or anything in or above `saves/` or `config/`.
   - Every removed path is written to `logs/latest.log` as `Removed <path> (<name>)`.
   - **What it can't know:** if you had an earlier world with exactly the same folder name, its backups look the same as those of the world you deleted now. Hover over the line to see the dates before you remove them.
5. **The list on its own:** Mods > World Delete Cleanup > **Config** opens the "Other leftovers" list without deleting anything. Inside a world, it only says to leave the world first.

6. **Your last world:** when the world list is empty, Minecraft opens "Create New World" by itself and loads every data pack first, which takes long in a large modpack. Right after a delete, the mod leaves that step out, so the cleanup comes first and you return to the empty world list. Opening the empty list later still leads to "Create New World", as always.

Hover over a line to see its exact path(s) and when it was last changed.

### Re-roll

Tick **Re-roll: make this world again with a new seed**. The buttons change to **Remove ticked and re-roll** and **Keep files and re-roll**. Both make the world again and open it. Escape leaves the screen without making a world. The tick is off every time.

| Stays the same | New | Not carried over |
|---|---|---|
| name, game mode, difficulty, hardcore, commands, game rules, world type, structures, bonus chest, data packs | the seed, always random | everything inside the old world, a locked difficulty, and settings files that mods keep in the world's `serverconfig/` folder |

- Game rules and difficulty are taken as they were when you deleted the world, not as they were when you made it.
- Making the world takes as long as making any world, because Minecraft loads all data packs for it.
- The new world gets the same folder name as the old one.
- **The new world only starts after a finished cleanup.** If something ticked can't be removed, the screen stays open, says so in red, and lists what is left. No world is made until it is gone, or you untick it, or you choose **Keep files and re-roll**.

  ![An unfinished cleanup: no new world yet](screenshots/5-unfinished.png)

- Hardcore worlds stay hardcore, and you start alive.
- As with Minecraft's "Re-Create", a world whose default game mode was set to adventure or spectator is made in survival.
- With **Keep files and re-roll**, files that are named after the folder (JEI bookmarks, Simple Backups) are picked up by the new world. The same goes for JourneyMap's map if you unticked JourneyMap's own checkbox: it would show the old terrain.
- If the old world's settings can't be read, the tick isn't offered. If Minecraft can't make the world again, it shows its own message, and nothing is created.

**Not covered:** worlds deleted outside the game (the launcher's own world list, a file manager). Their leftovers show up later under "Other leftovers". Other players' computers aren't covered either: when someone joins your world, their copy of the map stays on their machine. They can clear it from their own "Other leftovers" list.

## Dependencies and environment

- Minecraft **1.21.1**, NeoForge **21.1.268** (ATM10 8.8). The metadata allows NeoForge 21.1.200 or newer on 1.21.1; this version was only tested on 21.1.268.
- Client only. It needs nothing on a server and does nothing on one.
- No other mod is required. Each mod in the table is optional: if its folder isn't there, nothing is listed for it.
- Build: OpenJDK 21 (tested with 21.0.13), Gradle wrapper 9.2.1, ModDevGradle plugin 2.0.148. Gradle downloads Minecraft and NeoForge on the first build.
- **Keep a local copy** of the jar and the source. Nothing here depends on a download staying online, except rebuilding from source.

## Setup

1. Back up the instance (or at least `minecraft/mods/`).
2. Copy `cubicdreams_world_delete_cleanup-1.21.1-1.2.2.jar` into the instance's `minecraft/mods/` folder.
3. Start the game. **Mods** should list "World Delete Cleanup 1.2.2".

**System changes:** only the jar file. The mod creates no config file and no folder. It only deletes what you tick, and it writes log lines. During a delete it keeps a copy of `level.dat` and the data packs in your system's temporary folder (`world-delete-cleanup-...`), which is removed when the cleanup screen closes.

**Undo:** delete the jar from `mods/`. No restart is needed beyond restarting the game, and nothing is left behind.

## Usage

- **Delete a world as usual:** Singleplayer > select the world > Delete > Delete. The "World Delete Cleanup" screen opens with that world's leftovers ticked. Click **Remove ticked**, or **Keep everything** to leave them.
- If the world left nothing behind, the screen says so and still offers the re-roll.
- **Re-roll:** tick the box under the list, then click either button.
- **Old leftovers:** tick lines in "Other leftovers" only when you're sure. Hover to check the path and date first.
- **Any time:** Mods > World Delete Cleanup > Config shows only the "Other leftovers" list.
- A toast confirms "Removed N item(s), size", or reports how many files failed. Details are in the log.

**First test in your game (recommended):** create a throwaway world, play a minute, quit to the menu, then delete it. Check that `simplebackups/<name>`, `config/jei/world/local/<name>`, `ESM/<name>` and the new folder under `local/ftbchunks/data/` are gone, and that the files of your other worlds are still there.

## Technical notes

- **Built against:** Minecraft 1.21.1, NeoForge 21.1.268, ModDevGradle 2.0.148, Gradle 9.2.1, Java 21. Mod id `cubicdreams_world_delete_cleanup`, package `cubicdreams.worlddeletecleanup`.
- **Files:**
  - `WorldDeleteCleanup` (entry point, client tick wait, config screen factory);
  - `mixin/LevelStorageAccessMixin` (around `deleteLevel`);
  - `mixin/WorldSelectionListMixin` (leaves out `CreateWorldScreen.openFresh` in `loadLevels` while a cleanup is waiting);
  - `mixin/WorldOpenFlowsMixin` (no "experimental settings" question during a re-roll) `mixin/CreateWorldScreenAccessor` (presses "Create New World") and `mixin/WorldCreationUiStateAccessor` (sets the folder name);
  - `Reroll` (the temporary copy, and making the world again with Minecraft's `recreateWorldData` and `createFromExisting`, then an empty seed);
  - `WorldInfo` (reads folder name, `level.dat` LevelName and FTB ID; the regex is `^\s*id:\s*"<uuid>"`, and `ftbteams.snbt` starts with `{ id: "…", extra: {}, … }`);
  - `Leftovers` (all paths, scanning, deleting, safety checks);
  - `CleanupScreen` (list UI);
  - `assets/.../lang/en_us.json`.
- **Verified by reading the bytecode of each version:**
  - ESM: `DataManager.getWorldName()` is `FileUtil.findAvailableName(Path.of(""), levelName.strip(), "")`, and `"ServerWorld"` on servers.
  - FTB Chunks: `MapManager` uses `local/ftbchunks/data/<FTBTeamsAPI TeamManager.getId()>`.
  - JEI: `ServerConfigPathUtil` uses `config/jei/world/local/<PathUtil.sanitizePathName(levelId)>`.
  - Simple Backups: `outputPath` and `createSubDirs` give `<outputPath>/<levelId>/<levelId>_<date>.zip`.
  - Vanilla: `LevelStorageAccess.makeWorldBackup()` writes `backups/<yyyy-MM-dd_HH-mm-ss>_<levelId>.zip` via `FileUtil.findAvailableName`, which adds ` (1)` if the file already exists.
  - JourneyMap: has `DeleteWorldConfirmScreen` with its own checkbox, default on. Its folder is the world folder with `[^\w\s\p{L}]+` replaced by `~`.
- **Test jars of 1.0.0 (SHA-256):**
  - ExtremeSoundMuffler-3.57_NeoForge-1.21 `25c8af2a…aa89613`
  - SimpleBackups-1.21-4.0.30 `0c322781…29ec`
  - architectury-13.0.12-neoforge `aa558d88…3ac0`
  - ftb-chunks-neoforge-2101.1.24 `4fd56993…0a1f`
  - ftb-library-neoforge-2101.1.39 `ca64bd1b…9a95`
  - ftb-teams-neoforge-2101.1.12 `b3f33436…aed2`
  - jei-1.21.1-neoforge-19.70.0.469 `9ab82d9b…dc33`
  - journeymap-neoforge-1.21.1-6.0.9 `9bd77345…2fde`
  - Sources: Modrinth and maven.ftb.dev.
- **Test jars of 1.2.0 to 1.2.2** (the files of ATM10 8.8): ExtremeSoundMuffler 4.07, SimpleBackups 4.0.30, architectury 13.0.12, ftb-chunks 2101.1.25, ftb-library 2101.1.41, ftb-teams 2101.1.12, jei 19.76.1.484 (needs mezz_config 0.7.5), journeymap 6.0.11.
- **Rebuild:** run `./gradlew build --no-configuration-cache` (set `org.gradle.parallel=false` if Maven Central rate-limits). The jar lands in `build/libs/`.
- **Safety tests:** `./gradlew test` (part of `build`; Linux, Windows and macOS) runs `src/test/`. `FakeGame` builds game folders the way Minecraft and the mods do, and remembers which world each file belongs to without using the mod's own code. `DeletionSafetyTest` then deletes worlds, presses "Remove ticked" and compares every file. `WindowsAndMacTest` covers junctions, short names, upper and lower case, accents, read-only and hidden files. They only touch temporary folders.
- **Smoke test:** the source contains `smoketest/`, with `WdcSmokeTest.java`, its `neoforge.mods.toml` and a build snippet.
  1. Run `bash smoketest/prepare.sh <new folder>`. It copies the project there with the smoke test in it, and downloads the 9 other mods from `smoketest/mods.txt` with their checksums.
  2. In that folder, run `./gradlew runClient --no-configuration-cache` (on a Linux computer without a screen: `xvfb-run -a ./gradlew ...`).
  3. Look for the `[SMOKE]` lines and `RESULT ALL PASS`. Use a new folder for every run.
  With `WDC_FROM=D` it starts at the re-roll part, and with `WDC_FROM=F` at the hardcore part. Phases F and G make a file impossible to delete: with `chattr` on Linux (needs root), with `chflags` on macOS, and by keeping it open on Windows. `WDC_NORMAL=1` uses normal terrain, and `WDC_HOLD=1` leaves the game open at the end; both are meant for a run inside a modpack.
  The disconnect must call `mc.level.disconnect()` before `mc.disconnect(...)`, or the client hangs.
- **Tests on Windows and macOS without owning one:** GitHub > Actions > "Windows and Mac tests" > Run workflow. In a private repository this uses the account's free monthly allowance, and Macs use the most of it. On Windows the game runs with Mesa's software graphics. The virtual Macs have no graphics card either, so `smoketest/software-graphics-mac.m` lets the test use Apple's software graphics. Branches that start with `os-check` run the safety tests, `game-check` the real game, and `game-check-mac` the real game on the Mac only.
- **On upgrades:**
  - If ESM, FTB Chunks, JEI or Simple Backups change how they name folders, re-check the table above.
  - The mixin target is vanilla. Re-check it on any Minecraft version change; the mod is pinned to `[1.21.1]`.
- **Ideas not built:** a "Select all" for old leftovers; showing worlds deleted outside the game directly after a delete in the launcher.
