package cubicdreams.worlddeletecleanup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** What works differently on Windows and macOS: junctions, short names, upper and lower case, accents, read-only and hidden files. */
class WindowsAndMacTest {
    private static final String D1 = "2026-01-01_10-00-00";
    /** The same visible name, stored in two ways. Macs treat both as one file name. */
    private static final String ONE = "Caf\u00e9", TWO = "Cafe\u0301";
    @TempDir Path tmp;
    FakeGame g;

    @BeforeEach void setUp() throws IOException { g = new FakeGame(tmp.resolve("game")); }

    private static Leftovers.Item item(Leftovers l, String key) {
        return l.forDeleted().stream().filter(i -> i.key().equals(key)).findFirst().orElse(null);
    }

    private void backupFolder(String line) throws IOException { Files.writeString(g.p("config/simplebackups-common.toml"), line + "\n"); }

    // ---------- Windows ----------

    private final List<Path> junctions = new java.util.ArrayList<>();

    /** The test framework can't clean up junctions by itself. */
    @AfterEach void removeJunctions() throws IOException { for (Path p : junctions) Files.deleteIfExists(p); }

    private void junction(Path link, Path target) throws Exception {
        junctions.add(link);
        assertEquals(0, Locks.run("cmd", "/c", "mklink", "/J", link.toString(), target.toString()));
    }

    private Path precious() throws IOException {
        Path p = Files.createDirectories(tmp.resolve("precious"));
        Files.writeString(p.resolve("keep.zip"), "keep");
        return p;
    }

    @Test @EnabledOnOs(OS.WINDOWS) void junctionsAreRemovedAndNeverFollowed() throws Exception {
        Path precious = precious();
        g.world("Foo", "Foo", null);
        g.play("Foo", "Foo", null);
        junction(g.p("ESM/Foo/link"), precious);
        FakeGame.remove(g.p("config/jei/world/local/Foo"));
        junction(g.p("config/jei/world/local/Foo"), precious);
        Files.createDirectories(g.p("simplebackups"));
        junction(g.p("simplebackups/Foo"), precious);
        assertTrue(g.pressRemove(g.delete("Foo")).clean());
        assertTrue(Files.exists(precious.resolve("keep.zip")));
        for (String s : List.of("ESM/Foo", "config/jei/world/local/Foo", "simplebackups/Foo")) assertTrue(Files.notExists(g.p(s), LinkOption.NOFOLLOW_LINKS), s);
    }

    @Test @EnabledOnOs(OS.WINDOWS) void modFolderThatIsAJunctionIsNotTicked() throws Exception {
        Path shared = Files.createDirectories(tmp.resolve("shared-esm"));
        junction(g.p("ESM"), shared);
        g.world("Foo", "Foo", null);
        g.play("Foo", "Foo", null);
        WorldInfo info = g.delete("Foo");
        assertEquals(Leftovers.OUTSIDE, item(g.scan(info), "esm").note());
        g.pressRemove(info);
        assertTrue(Files.exists(shared.resolve("Foo/anchors.dat")));
    }

    @Test @EnabledOnOs(OS.WINDOWS) void worldBehindAJunctionCountsAsExisting() throws Exception {
        g.world("Foo", "Foo", null);
        g.play("Foo", "Foo", null);
        Path elsewhere = Files.createDirectories(tmp.resolve("drive/World"));
        FakeGame.levelDat(elsewhere.resolve("level.dat"), "Foo");
        junction(g.p("saves/Linked"), elsewhere);
        assertTrue(WorldInfo.read(g.p("saves/Linked")).linked());
        assertEquals("Linked", item(g.scan(g.delete("Foo")), "esm").sharedWith());
    }

    @Test @EnabledOnOs(OS.WINDOWS) void junctionToAMissingDriveMakesItUnsure() throws Exception {
        g.world("Foo", "Foo", FakeGame.uuid(1));
        g.play("Foo", "Foo", FakeGame.uuid(1));
        Path elsewhere = Files.createDirectories(tmp.resolve("unplugged"));
        junction(g.p("saves/Linked"), elsewhere);
        Files.delete(elsewhere);
        Leftovers l = g.scan(g.delete("Foo"));
        assertEquals(Leftovers.UNSURE, item(l, "esm").note());
        assertEquals(Leftovers.UNSURE, item(l, "ftbchunks").note());
    }

    @Test @EnabledOnOs(OS.WINDOWS) void shortNamesDontReachAnotherWorldsFolder() throws Exception {
        g.world("LongWorldName", "LongWorldName", null);
        g.play("LongWorldName", "LongWorldName", null, D1);
        String alias = "LONGWO~1"; // Windows' own second name for the folder "LongWorldName"
        Assumptions.assumeTrue(Files.exists(g.p("simplebackups").resolve(alias)), "this drive has no short names");
        WorldInfo info = new WorldInfo(alias, alias, null, false, false, false);
        assertEquals(List.of(), g.scan(info).forDeleted());
        g.pressRemove(info);
        assertTrue(Files.exists(g.p("simplebackups/LongWorldName/LongWorldName_" + D1 + ".zip")));
        assertTrue(Files.exists(g.p("ESM/LongWorldName/anchors.dat")));
    }

    @Test @EnabledOnOs(OS.WINDOWS) void trailingDotsDontReachTheWholeBackupFolder() throws Exception {
        g.world("Bar", "Bar", null);
        g.play("Bar", "Bar", null, D1);
        for (String n : List.of("...", "Bar.", "Bar ", " ", "*", "a:b", "NUL")) {
            WorldInfo info = new WorldInfo(n, null, null, false, false, false);
            assertNull(item(g.scan(info), "simplebackups"), n);
            g.pressRemove(info);
        }
        assertTrue(Files.exists(g.p("simplebackups/Bar/Bar_" + D1 + ".zip")));
    }

    @Test @EnabledOnOs(OS.WINDOWS) void backupFolderOnWindowsIsRead() throws Exception {
        Path other = Files.createDirectories(tmp.resolve("my backups"));
        backupFolder("outputPath = \"" + FakeGame.toml(other) + "\"");
        assertEquals(other.toRealPath(), g.dirs().sb().toRealPath());
        backupFolder("outputPath = '" + other + "'"); // the other way to write text in TOML
        assertEquals(other.toRealPath(), g.dirs().sb().toRealPath());
        for (String bad : List.of("\"C:\\\\\"", "'C:\\'", "\"C:\"", "\"\\\\\"", "'saves\\Foo'")) {
            backupFolder("outputPath = " + bad);
            assertNull(g.dirs().sb(), bad);
        }
    }

    @Test @EnabledOnOs(OS.WINDOWS) void readOnlyFilesInTheTemporaryCopyAreRemoved() throws Exception {
        Path w = g.world("Foo", "Foo", null);
        Files.createDirectories(w.resolve("datapacks"));
        Files.writeString(w.resolve("datapacks/pack.zip"), "zip");
        Files.setAttribute(w.resolve("datapacks/pack.zip"), "dos:readonly", true);
        List<Path> before = copies();
        Reroll r = Reroll.remember(w);
        assertNotNull(r);
        r.forget();
        assertEquals(before, copies());
        assertTrue(Files.exists(w.resolve("datapacks/pack.zip")));
    }

    private static List<Path> copies() throws IOException {
        try (Stream<Path> s = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            return s.filter(p -> p.getFileName().toString().startsWith("world-delete-cleanup-")).sorted().toList();
        }
    }

    // ---------- names that are one file for Windows or macOS ----------

    @Test @EnabledOnOs({OS.WINDOWS, OS.MAC}) void leftoverInOtherCaseIsListedOnce() throws Exception {
        g.world("Foo", "Foo", null);
        g.write(g.p("ESM/foo/anchors.dat"), "Foo");
        g.write(g.p("simplebackups/FOO/FOO_" + D1 + ".zip"), "Foo");
        WorldInfo info = g.delete("Foo");
        Leftovers l = g.scan(info);
        assertTrue(item(l, "esm").defaultOn());
        assertEquals(List.of(), l.orphans());
        assertTrue(g.pressRemove(info).clean());
        assertFalse(Files.exists(g.p("ESM/foo")));
    }

    @Test @EnabledOnOs({OS.WINDOWS, OS.MAC}) void dangerousBackupFoldersInOtherCaseAreRefused() throws Exception {
        for (String out : List.of("Saves", "SAVES/Foo", "CONFIG", "../GAME", "../GAME/SAVES")) {
            Files.createDirectories(g.p("saves/Foo"));
            backupFolder("outputPath = \"" + out + "\"");
            assertNull(g.dirs().sb(), out);
        }
    }

    @Test void otherCaseOfAWorldInUseIsNeverTicked() throws Exception {
        for (String[] pair : new String[][] {{"Foo", "FOO"}, {"\u039f\u03a3", "\u03bf\u03c3"}, {"\u039f\u03a3", "\u03bf\u03c2"}, {"\u00dcn\u00ef", "\u00fcN\u00cf"}}) {
            g = new FakeGame(Files.createTempDirectory(tmp, "case"));
            g.world("One", pair[0], null);
            g.world("Two", pair[1], null);
            g.write(g.p("ESM").resolve(pair[0]).resolve("anchors.dat"), "One");
            Leftovers l = g.scan(g.delete("One"));
            assertEquals("Two", item(l, "esm").sharedWith(), pair[0]);
        }
    }

    @Test void accentsStoredInTwoWaysAreOneName() throws Exception {
        g.world("One", ONE, null);
        g.world("Two", TWO, null);
        g.write(g.p("ESM").resolve(ONE).resolve("anchors.dat"), "One");
        WorldInfo info = g.delete("One");
        assertEquals("Two", item(g.scan(info), "esm").sharedWith());
        g.pressRemove(info);
        assertTrue(Files.exists(g.p("ESM").resolve(ONE).resolve("anchors.dat")));
    }

    @Test void worldWithAccentsIsCleanedCompletely() throws Exception {
        for (String n : List.of(ONE, TWO)) {
            g = new FakeGame(Files.createTempDirectory(tmp, "accent"));
            g.world(n, n, null);
            g.play(n, n, null, D1);
            g.world("Other", "Other", null);
            g.play("Other", "Other", null, D1);
            WorldInfo info = g.delete(n);
            Leftovers l = g.scan(info);
            assertEquals(4, FakeGame.ticked(l).size());
            assertEquals(List.of(), l.orphans());
            assertTrue(g.pressRemove(info).clean());
            assertEquals(4, FakeGame.snapshot(g.dir).keySet().stream().filter(f -> f.contains("Other") && !f.startsWith("saves")).count());
        }
    }

    // ---------- files the system adds by itself ----------

    @Test void filesTheSystemAddsDontHideABackupFolder() throws Exception {
        g.world("Foo", "Foo", null);
        g.play("Foo", "Foo", null, D1);
        for (String f : List.of(".DS_Store", "desktop.ini", "Thumbs.db", "._Foo_" + D1 + ".zip")) Files.writeString(g.p("simplebackups/Foo").resolve(f), "x");
        Files.writeString(g.p("simplebackups/.DS_Store"), "x");
        Files.writeString(g.p("backups/.DS_Store"), "x");
        Files.writeString(g.p("saves/.DS_Store"), "x");
        WorldInfo info = g.delete("Foo");
        assertTrue(item(g.scan(info), "simplebackups").defaultOn());
        assertTrue(g.pressRemove(info).clean());
        assertTrue(Files.exists(g.p("simplebackups/.DS_Store")));
        assertTrue(Files.exists(g.p("backups/.DS_Store")));
    }

    @Test @EnabledOnOs({OS.WINDOWS, OS.MAC}) void realPathsAreWrittenTheWayTheyAreStored() throws Exception {
        // The checks against a wrong backup folder depend on this.
        assertEquals("saves", g.p("SAVES").toRealPath().getFileName().toString());
    }
}
