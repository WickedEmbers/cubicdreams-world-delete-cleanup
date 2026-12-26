package cubicdreams.worlddeletecleanup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.FileUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** Tries to make the mod delete something it shouldn't. */
@DisabledOnOs(value = {OS.WINDOWS, OS.MAC}, disabledReason = "uses links and folder names that need a Linux file system")
class DeletionSafetyTest {
    private static final String D1 = "2026-01-01_10-00-00", D2 = "2026-01-02_11-30-00", D3 = "2026-02-03_12-00-59";
    @TempDir Path tmp;
    FakeGame g;

    @BeforeEach void setUp() throws IOException { g = new FakeGame(tmp.resolve("game")); }

    private void make(String folder, String name, int ftb, String... dates) throws IOException {
        g.world(folder, name, FakeGame.uuid(ftb));
        g.play(folder, name, FakeGame.uuid(ftb), dates);
    }

    /** Deletes the world, presses "Remove ticked", and returns the files that went away outside saves/. */
    private Set<String> deleteAndClean(String folder) throws IOException {
        WorldInfo info = g.delete(folder);
        Map<String, String> before = FakeGame.snapshot(g.dir);
        g.pressRemove(info);
        Map<String, String> after = FakeGame.snapshot(g.dir);
        after.forEach((f, c) -> assertEquals(c, before.get(f), f));
        Set<String> gone = new TreeSet<>(before.keySet());
        gone.removeAll(after.keySet());
        return gone;
    }

    private Leftovers.Item item(Leftovers l, String key) {
        return l.forDeleted().stream().filter(i -> i.key().equals(key)).findFirst().orElse(null);
    }

    private static Set<String> all(String folder, String name, int ftb, String... dates) {
        Set<String> s = new TreeSet<>(List.of("ESM/" + name + "/anchors.dat", "local/ftbchunks/data/" + FakeGame.uuid(ftb) + "/minecraft_overworld/0,0.png",
                "config/jei/world/local/" + folder + "/bookmarks.ini"));
        for (String d : dates) { s.add("simplebackups/" + folder + "/" + folder + "_" + d + ".zip"); s.add("backups/" + d + "_" + folder + ".zip"); }
        return s;
    }

    @Test void removesExactlyTheDeletedWorldsFiles() throws IOException {
        make("Foo", "Foo", 1, D1, D2);
        make("Bar", "Bar", 2, D1, D3);
        assertEquals(all("Foo", "Foo", 1, D1, D2), deleteAndClean("Foo"));
    }

    @Test void similarNamesStay() throws IOException {
        for (String n : List.of("Foo (1)", "Foo (2)", "Foo 2", "Foo_2", "Foo_" + D1, "FooBar", "My Foo", "2026-01-01_10-00-00_Foo", "foo")) {
            make(n, n, 100 + n.hashCode() % 90, D1, D2);
        }
        make("Foo", "Foo", 1, D3);
        Set<String> expected = all("Foo", "Foo", 1, D3);
        expected.removeIf(f -> !f.startsWith("local/")); // "foo" exists too, and some systems don't tell the two apart
        assertEquals(expected, deleteAndClean("Foo"));
    }

    @Test void numberedWorldKeepsItsBackupsWhenThePlainOneIsDeleted() throws IOException {
        make("Foo", "Foo", 1, D1);
        make("Foo (1)", "Foo (1)", 2, D2, D3);
        assertEquals(all("Foo", "Foo", 1, D1), deleteAndClean("Foo"));
    }

    @Test void plainWorldKeepsItsBackupsWhenTheNumberedOneIsDeleted() throws IOException {
        make("Foo", "Foo", 1, D1);
        make("Foo (1)", "Foo (1)", 2, D2, D3);
        assertEquals(all("Foo (1)", "Foo (1)", 2, D2, D3), deleteAndClean("Foo (1)"));
    }

    @Test void twoBackupsWithinOneSecondAreNotMistakenForAnotherWorlds() throws IOException {
        make("Foo", "Foo", 1, D1);
        g.write(g.p("backups/" + D1 + "_Foo (1).zip"), "Foo"); // the second backup of Foo in the same second
        make("Foo (1)", "Foo (1)", 2, D2);
        assertFalse(deleteAndClean("Foo (1)").contains("backups/" + D1 + "_Foo (1).zip"));
        assertTrue(g.scan(null).orphans().stream().noneMatch(i -> i.key().equals("backups.old")));
    }

    @Test void copiedWorldKeepsWhatItShares() throws IOException {
        make("Foo", "Foo", 1, D1);
        g.world("Foo copy", "Foo", FakeGame.uuid(1)); // a copy keeps the name and the FTB id
        WorldInfo info = g.delete("Foo");
        Leftovers l = g.scan(info);
        assertEquals("Foo copy", item(l, "esm").sharedWith());
        assertEquals("Foo copy", item(l, "ftbchunks").sharedWith());
        g.pressRemove(info);
        assertTrue(Files.exists(g.p("ESM/Foo/anchors.dat")));
        assertTrue(Files.exists(g.p("local/ftbchunks/data/" + FakeGame.uuid(1))));
        assertFalse(Files.exists(g.p("simplebackups/Foo")));
    }

    @Test void namesThatBecomeTheSameFileNameAreShared() throws IOException {
        make("Sky 1.0", "Sky 1.0", 1, D1); // a downloaded map can have a dot in its folder name
        make("Sky 1_0", "Sky 1_0", 2, D2);
        Set<String> gone = deleteAndClean("Sky 1.0");
        assertEquals(Set.of("local/ftbchunks/data/" + FakeGame.uuid(1) + "/minecraft_overworld/0,0.png", "simplebackups/Sky 1.0/Sky 1_0_" + D1 + ".zip"), gone);
    }

    @Test void existingWorldWithADotIsNotCalledALeftover() throws IOException {
        make("Sky 1.0", "Sky 1.0", 1, D1);
        g.write(g.p("journeymap/data/sp/Sky 1~0/x.png"), "Sky 1.0");
        assertEquals(List.of(), g.scan(null).orphans());
    }

    @Test void flatSimpleBackupsOfLongerNamesStay() throws IOException {
        g.flat();
        make("Foo", "Foo", 1, D1);
        make("Foo_" + D1, "Other", 2, D2);
        make("Foo (1)", "Third", 3, D3);
        Set<String> gone = deleteAndClean("Foo");
        gone.removeIf(f -> !f.startsWith("simplebackups"));
        assertEquals(Set.of("simplebackups/Foo_" + D1 + ".zip"), gone);
    }

    @Test void nothingIsTickedWhenTheSavesFolderCannotBeRead() throws IOException {
        make("Foo", "Foo", 1, D1);
        WorldInfo info = g.delete("Foo");
        Leftovers.Dirs ok = g.dirs();
        Files.delete(g.p("saves"));
        Files.writeString(g.p("saves"), "not a folder");
        Leftovers l = Leftovers.scan(ok, info);
        assertEquals(5, l.forDeleted().size());
        assertEquals(List.of(), FakeGame.ticked(l));
        assertEquals(List.of(), l.orphans());
    }

    @Test void worldWithADamagedLevelDatMayStillOwnTheName() throws IOException {
        make("Foo", "Foo", 1, D1);
        Path w = g.world("Damaged", "Foo", FakeGame.uuid(1));
        Files.writeString(w.resolve("level.dat"), "broken");
        Files.writeString(w.resolve("ftbteams/ftbteams.snbt"), "broken");
        WorldInfo info = g.delete("Foo");
        assertEquals(Leftovers.UNSURE, item(g.scan(info), "esm").note());
        assertEquals(Leftovers.UNSURE, item(g.scan(info), "ftbchunks").note());
        g.pressRemove(info);
        assertTrue(Files.exists(g.p("ESM/Foo/anchors.dat")));
        assertTrue(Files.exists(g.p("local/ftbchunks/data/" + FakeGame.uuid(1))));
    }

    @Test void nameComesFromTheOldLevelDatIfNeeded() throws IOException {
        make("Foo", "Foo", 1, D1);
        Path w = g.world("Second", "Foo", null);
        Files.move(w.resolve("level.dat"), w.resolve("level.dat_old"));
        assertEquals("Second", item(g.scan(g.delete("Foo")), "esm").sharedWith());
    }

    @Test void linkedWorldsCountAsExisting() throws IOException {
        make("Foo", "Foo", 1, D1);
        Path elsewhere = Files.createDirectories(tmp.resolve("drive/World"));
        FakeGame.levelDat(elsewhere.resolve("level.dat"), "Foo");
        Files.createSymbolicLink(g.p("saves/Linked"), elsewhere);
        assertEquals("Linked", item(g.scan(g.delete("Foo")), "esm").sharedWith());
    }

    @Test void linkToAMissingDriveMakesItUnsure() throws IOException {
        make("Foo", "Foo", 1, D1);
        Files.createSymbolicLink(g.p("saves/Linked"), tmp.resolve("unplugged/World"));
        Leftovers l = g.scan(g.delete("Foo"));
        assertEquals(Leftovers.UNSURE, item(l, "esm").note());
        assertEquals(Leftovers.UNSURE, item(l, "ftbchunks").note());
        assertTrue(item(l, "jei").defaultOn());
    }

    @Test void deletingOnlyALinkToAWorldTicksNothing() throws IOException {
        Path elsewhere = Files.createDirectories(tmp.resolve("drive/World"));
        FakeGame.levelDat(elsewhere.resolve("level.dat"), "Foo");
        Files.createSymbolicLink(g.p("saves/Foo"), elsewhere);
        g.play("Foo", "Foo", null, D1);
        WorldInfo info = g.delete("Foo");
        assertTrue(info.linked());
        assertEquals(List.of(), FakeGame.ticked(g.scan(info)));
        assertTrue(Files.exists(elsewhere.resolve("level.dat")));
    }

    @Test void linksAreRemovedAndNeverFollowed() throws IOException {
        make("Foo", "Foo", 1);
        Path precious = tmp.resolve("precious");
        Files.createDirectories(precious);
        Files.writeString(precious.resolve("keep.txt"), "keep");
        Files.createSymbolicLink(g.p("ESM/Foo/link"), precious);
        FakeGame.remove(g.p("config/jei/world/local/Foo"));
        Files.createSymbolicLink(g.p("config/jei/world/local/Foo"), precious);
        assertTrue(g.pressRemove(g.delete("Foo")).clean());
        assertTrue(Files.exists(precious.resolve("keep.txt")));
        assertFalse(Files.exists(g.p("ESM/Foo")));
    }

    @Test void foldersOutsideTheGameAreNotTicked() throws IOException {
        Path shared = Files.createDirectories(tmp.resolve("shared-backups"));
        Files.writeString(g.p("config/simplebackups-common.toml"), "outputPath = \"" + shared + "\"\n");
        Path esm = Files.createDirectories(tmp.resolve("shared-esm"));
        Files.createSymbolicLink(g.p("ESM"), esm);
        make("Foo", "Foo", 1);
        g.write(shared.resolve("Foo/Foo_" + D1 + ".zip"), "Foo of another copy of the game");
        WorldInfo info = g.delete("Foo");
        Leftovers l = g.scan(info);
        assertEquals(Leftovers.OUTSIDE, item(l, "simplebackups").note());
        assertEquals(Leftovers.OUTSIDE, item(l, "esm").note());
        g.pressRemove(info);
        assertTrue(Files.exists(shared.resolve("Foo/Foo_" + D1 + ".zip")));
        assertTrue(Files.exists(esm.resolve("Foo/anchors.dat")));
    }

    @Test void dangerousBackupFoldersAreRefused() throws IOException {
        Files.createSymbolicLink(tmp.resolve("alias"), g.p("saves"));
        for (String out : List.of("", ".", "..", "/", "saves", "saves/Foo", "config", "config/jei", tmp.toString(), g.dir.toString(), tmp.resolve("alias").toString())) {
            Files.writeString(g.p("config/simplebackups-common.toml"), "outputPath = \"" + out + "\"\n");
            assertNull(g.dirs().sb(), out);
        }
        Files.writeString(g.p("config/simplebackups-common.toml"), "outputPath = \"simplebackups\"\n");
        assertNotNull(g.dirs().sb());
    }

    @Test void backupFolderWithOtherFilesIsNotOffered() throws IOException {
        make("Foo", "Foo", 1, D1);
        Files.writeString(g.p("simplebackups/Foo/notes.txt"), "mine");
        assertNull(item(g.scan(g.delete("Foo")), "simplebackups"));
    }

    @Test void onlyThingsDirectlyInAModsFolderCanBeDeleted() {
        Path root = g.p("ESM");
        assertTrue(Leftovers.inside(root, root.resolve("Foo")));
        for (Path bad : List.of(root, g.dir, root.resolve(".."), root.resolve("../saves"), root.resolve("Foo/deeper"), root.resolve("."), Path.of("/")))
            assertFalse(Leftovers.inside(root, bad), bad.toString());
    }

    @Test void oddFolderNamesNeverLeaveTheModsFolder() throws IOException {
        for (String n : List.of("..", ".", "", "a/b", "..\\x", "...", " ", "CON", "-rf", "*", "$(x)", "~")) {
            WorldInfo info = new WorldInfo(n, n, null, false, false, false);
            for (Leftovers.Item i : g.scan(info).forDeleted()) for (Path p : i.paths()) assertTrue(Leftovers.inside(i.root(), p));
        }
        g.write(g.p("ESM/anchors.dat"), "x");
        g.write(g.p("simplebackups/other/x.zip"), "x");
        assertEquals(List.of(), g.scan(new WorldInfo("..", "..", null, false, false, false)).forDeleted());
        assertEquals(List.of(), g.scan(new WorldInfo(".", " ", null, false, false, false)).forDeleted());
    }

    @Test void serverDataIsNeverTicked() throws IOException {
        g.write(g.p("ESM/ServerWorld/anchors.dat"), "servers");
        g.write(g.p("journeymap/data/mp/server/x.png"), "servers");
        g.write(g.p("config/jei/world/server/s/bookmarks.ini"), "servers");
        g.world("ServerWorld", "ServerWorld", null);
        assertEquals(Set.of(), deleteAndClean("ServerWorld"));
    }

    @Test void olderLeftoversAreListedButNotTicked() throws IOException {
        g.play("Old", "Old", FakeGame.uuid(9), D1);
        g.write(g.p("journeymap/data/sp/Old/x.png"), "Old");
        make("Foo", "Foo", 1, D1);
        WorldInfo info = g.delete("Foo");
        Leftovers l = g.scan(info);
        assertEquals(6, l.orphans().size());
        assertTrue(l.orphans().stream().noneMatch(Leftovers.Item::defaultOn));
        g.pressRemove(info);
        assertTrue(Files.exists(g.p("simplebackups/Old/Old_" + D1 + ".zip")));
    }

    @Test void mapKeptInJourneyMapIsShownButNotTicked() throws IOException {
        make("Foo", "Foo", 1);
        g.write(g.p("journeymap/data/sp/Foo/x.png"), "Foo");
        Leftovers l = g.scan(g.delete("Foo"));
        assertEquals(Leftovers.MAP_KEPT, item(l, "journeymap").note());
        assertFalse(item(l, "journeymap").defaultOn());
        assertTrue(l.orphans().stream().noneMatch(i -> i.key().startsWith("journeymap")));
    }

    // ---------- between opening the list and pressing the button ----------

    @Test void worldThatAppearsWhileTheListIsOpenKeepsItsFiles() throws IOException {
        make("Foo", "Foo", 1, D1);
        WorldInfo info = g.delete("Foo");
        List<Leftovers.Item> chosen = FakeGame.ticked(g.scan(info));
        assertEquals(5, chosen.size());
        g.world("Foo", "Foo", FakeGame.uuid(1)); // for example restored from a backup in a file manager
        Map<String, String> before = FakeGame.snapshot(g.dir);
        Leftovers.Result r = Leftovers.clean(g.dirs(), info, chosen);
        assertEquals(before, FakeGame.snapshot(g.dir));
        assertFalse(r.clean());
    }

    @Test void backupMadeWhileTheListIsOpenStays() throws IOException {
        make("Foo", "Foo", 1, D1);
        WorldInfo info = g.delete("Foo");
        List<Leftovers.Item> chosen = FakeGame.ticked(g.scan(info));
        g.write(g.p("backups/" + D2 + "_Foo.zip"), "new");
        Leftovers.Result r = Leftovers.clean(g.dirs(), info, chosen);
        assertTrue(Files.exists(g.p("backups/" + D2 + "_Foo.zip")));
        assertFalse(Files.exists(g.p("backups/" + D1 + "_Foo.zip")));
        assertFalse(r.clean()); // not clean, so no new world yet
    }

    @Test void unfinishedCleanupIsReportedAndCanBeRepeated() throws IOException {
        make("Foo", "Foo", 1, D1);
        make("Bar", "Bar", 2, D1);
        WorldInfo info = g.delete("Foo");
        Path stuck = g.p("ESM/Foo/anchors.dat");
        if (!immutable(stuck, true)) return; // needs a Linux file system with file flags
        try {
            Leftovers.Result r = g.pressRemove(info);
            assertEquals(List.of("esm"), r.remaining().stream().map(Leftovers.Item::key).toList());
            assertEquals(List.of("esm"), r.now().forDeleted().stream().map(Leftovers.Item::key).toList());
        } finally {
            immutable(stuck, false);
        }
        assertTrue(g.pressRemove(info).clean());
        assertFalse(Files.exists(g.p("ESM/Foo")));
        assertTrue(Files.exists(g.p("ESM/Bar/anchors.dat")));
    }

    private static boolean immutable(Path p, boolean on) {
        try {
            return new ProcessBuilder("chattr", on ? "+i" : "-i", p.toString()).start().waitFor() == 0;
        } catch (IOException | InterruptedException e) {
            return false;
        }
    }

    // ---------- many random game folders ----------

    @Test void randomWorldsNeverLoseAnything() throws IOException {
        String[] names = {"Foo", "foo", "Foo (1)", "Foo (2)", "Foo.1", "Foo_1", "Foo 1", "Foo (1) (1)", "FooBar", "New World", "New World (1)", "ServerWorld",
                "Foo_" + D1, D1 + "_Foo", "Ünï", "a~b", "a-b", "a.b", "(1)", "Foo (10)"};
        String[] dates = {D1, D2, D3};
        int removed = 0;
        for (int seed = 0; seed < 1500; seed++) {
            Random r = new Random(seed);
            g = new FakeGame(tmp.resolve("r" + seed));
            if (r.nextInt(3) == 0) g.flat();
            List<String> living = new ArrayList<>();
            Set<String> used = new HashSet<>();
            int count = 2 + r.nextInt(7);
            for (int i = 0; i < count; i++) {
                String folder = names[r.nextInt(names.length)];
                if (!used.add(folder)) continue;
                String name = r.nextInt(3) == 0 ? names[r.nextInt(names.length)] : folder;
                String ftb = r.nextInt(5) == 0 ? null : FakeGame.uuid(r.nextInt(5) == 0 ? 0 : i + 1);
                List<String> ds = new ArrayList<>();
                for (String d : dates) for (int k = r.nextInt(3); k > 0; k--) ds.add(d); // also two in the same second
                g.play(folder, name, ftb, ds.toArray(new String[0]));
                if (r.nextInt(4) == 0) continue; // deleted long ago, outside the game
                g.world(folder, name, ftb);
                living.add(folder);
            }
            if (living.isEmpty()) continue;
            String victim = living.remove(r.nextInt(living.size()));
            Set<Path> livingFiles = new HashSet<>();
            g.owners.forEach((f, o) -> { if (o.stream().anyMatch(living::contains)) livingFiles.add(f); });

            WorldInfo info = g.delete(victim);
            Map<String, String> before = FakeGame.snapshot(g.dir);
            assertTrue(g.scan(info).orphans().stream().noneMatch(Leftovers.Item::defaultOn));
            Leftovers.Result result = g.pressRemove(info);
            Map<String, String> after = FakeGame.snapshot(g.dir);

            assertTrue(result.clean(), "seed " + seed);
            for (Path f : livingFiles) assertTrue(Files.exists(f), "seed " + seed + ": deleting " + victim + " removed " + f + " of " + g.owners.get(f));
            // Older leftovers of other names aren't touched either, unless both names give the same file name.
            for (String f : before.keySet()) if (!after.containsKey(f)) {
                removed++;
                Set<String> o = g.owners.get(g.dir.resolve(f));
                assertNotNull(o, "seed " + seed + ": removed " + f);
                boolean mine = o.contains(victim) || f.startsWith("ESM/") || o.stream().anyMatch(x -> FileUtil.sanitizeName(x).equals(FileUtil.sanitizeName(victim)))
                        || sameSecond(o, victim);
                assertTrue(mine, "seed " + seed + ": deleting " + victim + " removed " + f + " of " + o);
            }
            // "Old leftovers" never lists anything a living world uses.
            for (Leftovers.Item i : result.now().orphans()) for (Path p : i.paths()) for (Path f : livingFiles)
                assertFalse(f.startsWith(p), "seed " + seed + ": listed " + p + " as old, but it belongs to " + g.owners.get(f));
            FakeGame.remove(g.dir);
        }
        assertTrue(removed > 3000, "the test has to remove something to mean anything: " + removed);
    }

    /** "date_Foo (1).zip" can be the second backup of a "Foo" that is gone too. Nobody can tell those two apart. */
    private static boolean sameSecond(Set<String> owners, String victim) {
        String base = FileUtil.sanitizeName(victim).replaceFirst("( \\(\\d+\\))+$", "");
        return owners.stream().anyMatch(o -> FileUtil.sanitizeName(o).replaceFirst("( \\(\\d+\\))+$", "").equals(base));
    }
}
