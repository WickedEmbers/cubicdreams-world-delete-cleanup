# CubicDreams - World Delete Cleanup

*A small dream from the CubicDreams collection, by WickedEmbers. Made with AI tools, for fun, and free for the community.*

When you delete a world, this mod helps you clean up what other mods left behind. If you were only looking for a nicer world, it can make the same world again with a new seed. For Minecraft 1.21.1 (NeoForge).

![One world, re-rolled three times](screenshots/1-re-roll.png)
*One world, re-rolled three times. The name and all settings stay the same.*

## What it does

Minecraft deletes the world's own folder, but maps, bookmarks and backups that other mods keep elsewhere stay on your disk. After you delete a world, this mod shows a list of those leftovers. You choose what goes with **Remove ticked**, or leave everything alone with **Keep everything**.

- **It knows about:** Extreme Sound Muffler, FTB Chunks maps, JEI bookmarks, Simple Backups, and Minecraft's own backups.
- **When in doubt, it leaves things alone.** Anything another world might use too isn't ticked.
- **Re-roll:** tick **Re-roll: make this world again with a new seed**, and the new world opens once the cleanup is finished, with the same name and settings. Hardcore works too.
- Leftovers from worlds you deleted earlier and from servers you joined are listed too, but never ticked for you.

The details are in the [guide](GUIDE.md).

## Please choose carefully

**Be careful: this mod deletes files for good.** It has many safety checks, but no test can cover every computer and every mod. In theory, it could still offer something you want to keep.

- Look at every ticked line before you press **Remove ticked**, and hover over it to see exactly which files it means.
- Untick whatever you aren't sure about. The list can include your backups of that world.
- Removed files don't go to the recycle bin and can't be brought back. If something matters to you, copy it somewhere safe first.

## Pictures

![The cleanup screen after deleting a world](screenshots/2-cleanup.png)
*What was left behind. You choose what goes with the world.*

![The re-roll is ticked](screenshots/3-one-tick.png)
*Roll again: one tick, and the new world opens right after the cleanup.*

![Two lines are marked as shared with another world and not ticked](screenshots/4-shared.png)
*When in doubt, it leaves things alone. What another world uses too isn't ticked.*

![A cleanup that could not finish](screenshots/5-unfinished.png)
*Clean first: if something can't be removed, the new world waits.*

## Install

1. You need Minecraft 1.21.1 with NeoForge 21.1.200 or a newer 21.1 version (tested with 21.1.268).
2. Download the newest file from [Releases](https://github.com/WickedEmbers/cubicdreams-world-delete-cleanup/releases/latest) and put it in your `mods` folder.
3. Only your own game needs it. A server doesn't.

You can add or remove it at any time.

## Questions and bugs

Please open an [issue on GitHub](https://github.com/WickedEmbers/cubicdreams-world-delete-cleanup/issues). Everything there is public, so leave out private details.

## Build it yourself

You need Java 21. Run `./gradlew build`; the mod file appears in `build/libs/`. More is in the [guide](GUIDE.md).

## License

LGPL-3.0-or-later. The texts are in `COPYING.LESSER` and `COPYING`.

---

This mod was dreamed up and shaped by me, first for my own world and the friends I play with. It's a passion project, and I want to share it with the world in the hope that someone finds some joy in it.

I made it with AI tools, which did much of the heavy lifting: most of the code, textures and texts come from them. The direction and the play-testing are mine, and so are most of the ideas.

This mod is made purely for entertainment. If you recognize your own work in here, please tell me in an [issue on GitHub](https://github.com/WickedEmbers/cubicdreams-world-delete-cleanup/issues), and I'll credit or remove it.

Free and open under LGPL 3.0: use it, change it, carry it on, and keep it open for others.

– WickedEmbers

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.
