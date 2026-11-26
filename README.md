# CubicDreams - World Delete Cleanup

*A small dream from the CubicDreams collection, by WickedEmbers. Made with AI tools, for fun, and free for the community.*

Version 1.0.0, 2026-11-26. A small client-side NeoForge mod for Minecraft 1.21.1 (ATM10 8.6).

## Purpose

When you delete a singleplayer world from the in-game world list, Minecraft removes `saves/<world>/` but leaves behind files that other mods keep for that world in other folders. This mod notices the delete and opens a screen that lists those leftovers, all **ticked**, so one click on **Remove ticked** clears everything.

The same screen has a second section, **Other leftovers (not ticked)**. It lists data from worlds deleted earlier and from servers you joined. Nothing there is ticked, so nobody deletes it by accident.

## How it works

1. **Before the delete:** a mixin on Minecraft's `LevelStorageSource.LevelStorageAccess.deleteLevel()` reads three names from the world:
   - its folder name;
   - its display name from `level.dat`;
   - its FTB Teams ID from `ftbteams/ftbteams.snbt`.
   Each mod names its files after one of these.
2. **After the delete:** if Minecraft's delete threw an error, or the folder still exists, the mod does nothing. Otherwise it waits until the world list is back on screen, then looks for:

| Mod | What it left | Where | Named after |
|---|---|---|---|
| Extreme Sound Muffler 3.57 | anchors | `ESM/<display name>/` | display name (ESM's own `FileUtil.findAvailableName` rule) |
| FTB Chunks 2101.1.24 | map and waypoints | `local/ftbchunks/data/<ID>/` | FTB Teams ID stored inside the world |
| JEI 19.70.0.469 | bookmarks, lookup history | `config/jei/world/local/<folder>/` | folder name |
| Simple Backups 4.0.30 | backup zips | `<outputPath>/<folder>/` (for example `simplebackups/`) | folder name; `outputPath` and `createSubDirs` are read from `config/simplebackups-common.toml` |
| Minecraft | Edit World > Make Backup zips | `backups/<date>_<folder>.zip` | folder name |

   JourneyMap 6.0.9 is not on this list because it already adds its own **Delete JourneyMap World Data** checkbox (ticked by default) to the delete confirmation. This was tested to work alongside it.

3. **Never ticked by default:**
   - An item that another existing world also uses. This happens with a *copied* world, which keeps the same display name and FTB ID. The item is marked "(shared with …)" in orange.
   - Every item in "Other leftovers":
     - ESM folders with no matching world, including `ServerWorld`, which ESM shares between all servers;
     - FTB Chunks map folders whose ID belongs to no existing world (a deleted world, or a server you joined);
     - JEI folders for missing worlds or for servers;
     - JourneyMap `sp` folders with no world, and all `mp` (server) folders;
     - Simple Backups folders with no world;
     - vanilla backups of worlds that no longer exist.
4. **Safety:**
   - Every path is checked twice (when listed and right before deleting) to lie inside its mod's own folder.
   - Symbolic links are removed, never followed.
   - A Simple Backups folder is only offered if it contains nothing but `.zip` files.
   - The mod refuses a Simple Backups `outputPath` that is the game folder, a parent of it, `saves/` or `config/`.
   - Every removed path is written to `logs/latest.log` as `Removed <path> (<size>)`.
5. **The list on its own:** Mods > World Delete Cleanup > **Config** opens the "Other leftovers" list without deleting anything. Inside a world, it only says to leave the world first.

Hover over a line to see its exact path(s) and when it was last changed.

**Not covered:** worlds deleted outside the game (the launcher's own world list, a file manager). Their leftovers show up later under "Other leftovers". Other players' computers aren't covered either: when someone joins your world, their copy of the map stays on their machine. They can clear it from their own "Other leftovers" list.

## Dependencies and environment

- Minecraft **1.21.1**, NeoForge **21.1.266** (ATM10 8.6). The metadata allows NeoForge 21.1.200 or newer on 1.21.1; it was only tested on 21.1.266.
- Client only. It needs nothing on a server and does nothing on one.
- No other mod is required. Each mod in the table is optional: if its folder isn't there, nothing is listed for it.
- Build: OpenJDK 21 (tested with 21.0.13), Gradle wrapper 9.2.1, ModDevGradle plugin 2.0.148. Gradle downloads Minecraft and NeoForge on the first build.
- **Keep a local copy** of the jar and the source. Nothing here depends on a download staying online, except rebuilding from source.

## Setup

1. Back up the instance (or at least `minecraft/mods/`).
2. Copy `cubicdreams_world_delete_cleanup-1.21.1-1.0.0.jar` into the instance's `minecraft/mods/` folder.
3. Start the game. **Mods** should list "World Delete Cleanup 1.0.0".

**System changes:** only the jar file. The mod creates no config file and no folder. It only deletes what you tick, and it writes log lines.

**Undo:** delete the jar from `mods/`. No restart is needed beyond restarting the game, and nothing is left behind.

## Usage

- **Delete a world as usual:** Singleplayer > select the world > Delete > Delete. The "World Delete Cleanup" screen opens with that world's leftovers ticked. Click **Remove ticked**, or **Keep everything** to leave them.
- If the world left nothing behind, no screen appears.
- **Old leftovers:** tick lines in "Other leftovers" only when you're sure. Hover to check the path and date first.
- **Any time:** Mods > World Delete Cleanup > Config shows only the "Other leftovers" list.
- A toast confirms "Removed N item(s), size", or reports how many files failed. Details are in the log.

**First test in your game (recommended):** create a throwaway world, play a minute, quit to the menu, then delete it. Check that `simplebackups/<name>`, `config/jei/world/local/<name>`, `ESM/<name>` and the new folder under `local/ftbchunks/data/` are gone, and that the files of your other worlds are still there.

## Changelog

### 1.0.0 (2026-11-26)
- First version.
- **Approach:** a client mod rather than a script. A mod knows exactly which world was deleted. A script could only guess from "orphaned" folders, and would remove map data from worlds of other players, or data copied in before its world.
- **UI:**
  - One screen after the delete, rather than adding checkboxes to the confirm screen. JourneyMap already replaces that confirm screen, and two mods replacing it would conflict.
  - Leftovers of the deleted world are ticked by default.
  - Orphans are listed but never ticked (data could be deleted by accident).
- **Rejected:**
  - Hooking the world list's own delete method. The lower-level `deleteLevel` hook works whichever confirm screen is used.
  - Guessing FTB Chunks folders after the fact: the ID is only readable while the world still exists.
  - A setting to skip the screen: not needed.
- **Tested** (headless client, NeoForge 21.1.266, with the exact ATM10 8.6 jars listed in the Technical notes). The test created real worlds, went through the real delete button and JourneyMap's confirm screen, and ran three phases:
  - **Phase 1:** delete a world while a copy of it exists. JEI, Simple Backups and vanilla backups were removed. The ESM and FTB Chunks folders were kept, unticked and marked shared.
  - **Phase 2:** delete the copy. ESM and FTB Chunks were then ticked and removed.
  - **Phase 3:** open the list from the Mods screen. Only orphans appeared, none ticked. Ticking one removed only that one.
  - Every phase checked that a second world's files stayed untouched. **All 37 checks passed.**

## Technical notes

- **Built against:** Minecraft 1.21.1, NeoForge 21.1.266, ModDevGradle 2.0.148, Gradle 9.2.1, Java 21. Mod id `cubicdreams_world_delete_cleanup`, package `cubicdreams.worlddeletecleanup`.
- **Files:**
  - `WorldDeleteCleanup` (entry point, client tick wait, config screen factory);
  - `mixin/LevelStorageAccessMixin` (HEAD and RETURN of `deleteLevel`);
  - `WorldInfo` (reads folder name, `level.dat` LevelName and FTB ID; the regex is `^\s*id:\s*"<uuid>"`, and `ftbteams.snbt` starts with `{ id: "…", extra: {}, … }`);
  - `Leftovers` (all paths, scanning, deleting, safety checks);
  - `CleanupScreen` (list UI);
  - `assets/.../lang/en_us.json`.
- **Verified by reading the bytecode of each version:**
  - ESM: `DataManager.getWorldName()` is `FileUtil.findAvailableName(Path.of(""), levelName.strip(), "")`, and `"ServerWorld"` on servers.
  - FTB Chunks: `MapManager` uses `local/ftbchunks/data/<FTBTeamsAPI TeamManager.getId()>`.
  - JEI: `ServerConfigPathUtil` uses `config/jei/world/local/<levelId>`.
  - Simple Backups: `outputPath` and `createSubDirs` give `<outputPath>/<levelId>/<levelId>_<date>.zip`.
  - Vanilla: `LevelStorageAccess.makeWorldBackup()` writes `backups/<yyyy-MM-dd_HH-mm-ss>_<levelId>.zip` via `FileUtil.findAvailableName`, which may add ` (n)`.
  - JourneyMap: has `DeleteWorldConfirmScreen` with its own checkbox, default on.
- **Test jars (SHA-256):**
  - ExtremeSoundMuffler-3.57_NeoForge-1.21 `25c8af2a…aa89613`
  - SimpleBackups-1.21-4.0.30 `0c322781…29ec`
  - architectury-13.0.12-neoforge `aa558d88…3ac0`
  - ftb-chunks-neoforge-2101.1.24 `4fd56993…0a1f`
  - ftb-library-neoforge-2101.1.39 `ca64bd1b…9a95`
  - ftb-teams-neoforge-2101.1.12 `b3f33436…aed2`
  - jei-1.21.1-neoforge-19.70.0.469 `9ab82d9b…dc33`
  - journeymap-neoforge-1.21.1-6.0.9 `9bd77345…2fde`
  - Sources: Modrinth and maven.ftb.dev.
- **Rebuild:** run `./gradlew build --no-configuration-cache` (set `org.gradle.parallel=false` if Maven Central rate-limits). The jar lands in `build/libs/`.
- **Smoke test:** the source contains `smoketest/`, with `WdcSmokeTest.java`, its `neoforge.mods.toml` and a build snippet.
  1. Copy the project.
  2. Add the snippet to `build.gradle`.
  3. Put the 8 test jars in `libs/`.
  4. Run `xvfb-run -a ./gradlew runClient --no-configuration-cache`.
  5. Look for the `[SMOKE]` lines and `RESULT ALL PASS`. Delete `run/saves`, `run/ESM`, `run/local`, `run/journeymap`, `run/simplebackups`, `run/backups` and `run/config/jei` before a re-run.
  The disconnect must call `mc.level.disconnect()` before `mc.disconnect(...)`, or the client hangs.
- **On upgrades:**
  - If ESM, FTB Chunks, JEI or Simple Backups change how they name folders, re-check the table above.
  - The mixin target is vanilla. Re-check it on any Minecraft version change; the mod is pinned to `[1.21.1]`.
- **Ideas not built:** a "Select all" for old leftovers; showing worlds deleted outside the game directly after a delete in the launcher.

## License
LGPL-3.0-or-later. The texts are in `COPYING.LESSER` and `COPYING`.

---

This mod was dreamed up and shaped by me, first for my own world and the friends I play with. It's a passion project, and I want to share it with the world in the hope that someone finds some joy in it.

I made it with AI tools, which did much of the heavy lifting: most of the code, textures and texts come from them. The direction and the play-testing are mine, and so are most of the ideas.

This mod is made purely for entertainment. If you recognize your own work in here, please tell me in an [issue on GitHub](https://github.com/WickedEmbers/cubicdreams-world-delete-cleanup/issues), and I'll credit or remove it.

Free and open under LGPL 3.0: use it, change it, carry it on, and keep it open for others.

– WickedEmbers

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.
