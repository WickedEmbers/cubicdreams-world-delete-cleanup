# CubicDreams - World Delete Cleanup: changelog

### 1.2.0 (2026-12-26)
- **New: re-roll.** Tick **Re-roll: make this world again with a new seed** on the cleanup screen. Both buttons then also make the world again: same name, game mode, difficulty, commands, game rules, world type, structures, bonus chest and data packs, but a new random seed. The tick is off every time, so a world is never made by accident.
- **The cleanup opens right away when you delete your last world.** Minecraft opens "Create New World" by itself when the world list is empty, and loads every data pack first. In a large modpack that took about half a minute, and only then the cleanup appeared. That step is now left out right after a delete. You come back to the empty world list instead.
- The screen now also opens when the world left nothing behind, so that you can re-roll it.
- Built and tested with NeoForge 21.1.268 and the mod versions of ATM10 8.8.
- **Choices:**
  - The re-roll uses Minecraft's own "Re-Create" code. That code needs the old world, so `level.dat` and the data packs are copied to a temporary folder just before the delete, and removed right after.
  - The copy is opened from that temporary folder. Putting it back in `saves/` was rejected, because a crash would leave a broken world in the list.
  - The "experimental settings" question is skipped for a re-roll, because the old world had the same settings.
- **Not carried over,** the same as with "Re-Create": the settings files that some mods keep inside a world (`serverconfig/`), and a locked difficulty.

### 1.1.0 (2026-12-23)
- Made ready for publishing: a new short readme, this mod's own guide, and the license texts. The game itself is unchanged from 1.0.0.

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
