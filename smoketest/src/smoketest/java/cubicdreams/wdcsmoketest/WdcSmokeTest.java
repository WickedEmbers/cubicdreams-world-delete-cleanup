package cubicdreams.wdcsmoketest;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.LevelSummary;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/** Dev-only: drives the real world list delete flow with JEI, JourneyMap, FTB Chunks/Teams, ESM and Simple Backups loaded. */
@Mod("wdc_smoketest")
@EventBusSubscriber(modid = "wdc_smoketest", value = Dist.CLIENT)
public final class WdcSmokeTest {
    static int state = 0, ticks = 0, inWorld = 0;
    static final List<String> results = new ArrayList<>();
    static boolean allPass = true;
    static Path g;
    static String ftbDel, ftbKeep;

    static void check(String name, boolean ok, String detail) {
        allPass &= ok;
        results.add((ok ? "PASS " : "FAIL ") + name + " (" + detail + ")");
        System.out.println("[SMOKE] " + (ok ? "PASS " : "FAIL ") + name + " (" + detail + ")");
    }
    static void info(String s) { System.out.println("[SMOKE] INFO " + s); }
    static boolean ex(String rel) { return Files.exists(g.resolve(rel)); }
    static void touch(String rel) throws Exception { Path p = g.resolve(rel); Files.createDirectories(p.getParent()); Files.writeString(p, rel.startsWith("ESM") ? "[]" : "x".repeat(100)); } // ESM breaks off joining a world when its file isn't valid

    static void create(Minecraft mc, String id, String name) {
        mc.createWorldOpenFlows().createFreshLevel(id,
                new LevelSettings(name, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT),
                new WorldOptions(12345L, false, false), WorldPresets::createNormalWorldDimensions, new TitleScreen());
    }

    /** A world whose settings all differ from the defaults, to see that a re-roll keeps them. */
    static void createFlat(Minecraft mc, String id, String name) {
        GameRules rules = new GameRules();
        rules.getRule(GameRules.RULE_KEEPINVENTORY).set(true, null);
        mc.createWorldOpenFlows().createFreshLevel(id,
                new LevelSettings(name, GameType.CREATIVE, false, Difficulty.EASY, true, rules, WorldDataConfiguration.DEFAULT),
                new WorldOptions(12345L, false, true),
                r -> NORMAL ? WorldPresets.createNormalWorldDimensions(r) : r.registryOrThrow(net.minecraft.core.registries.Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), new TitleScreen());
    }

    // For a run inside a modpack: WDC_NORMAL=1 uses normal terrain, WDC_HOLD=1 leaves the game open at the end.
    static final boolean NORMAL = System.getenv("WDC_NORMAL") != null, HOLD = System.getenv("WDC_HOLD") != null;
    static int seen = -1;
    static long deleteMs;
    static boolean ticked;
    static List<String> tempBefore;

    static List<String> temp() throws Exception {
        try (Stream<Path> s = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            return s.map(p -> p.getFileName().toString()).filter(n -> n.startsWith("world-delete-cleanup-") || n.startsWith("mcworld-")).sorted().toList();
        }
    }

    static void prepareD() throws Exception {
        tempBefore = temp();
        Path pack = g.resolve("saves/KeepMe/datapacks/testpack");
        Files.createDirectories(pack.resolve("data/wdctest/function"));
        Files.writeString(pack.resolve("pack.mcmeta"), "{\"pack\":{\"pack_format\":48,\"description\":\"test\"}}");
        Files.writeString(pack.resolve("data/wdctest/function/hello.mcfunction"), "say hello");
        // A zipped one too: on Windows a zip that is still open can't be deleted, so the temporary copy would stay.
        try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(g.resolve("saves/KeepMe/datapacks/zipped.zip")))) {
            zip.putNextEntry(new java.util.zip.ZipEntry("pack.mcmeta"));
            zip.write("{\"pack\":{\"pack_format\":48,\"description\":\"zipped\"}}".getBytes());
            zip.putNextEntry(new java.util.zip.ZipEntry("data/wdctest/function/zipped.mcfunction"));
            zip.write("say zipped".getBytes());
        }
    }

    static void phaseD(Minecraft mc) throws Exception {
        info("--- Phase D: delete the last world and re-roll it; the delete took " + deleteMs + " ms, the screen came after " + seen + " ticks");
        check("D: cleanup opens right away", seen <= 3 && field(mc.screen.getClass(), "parent").get(mc.screen) instanceof SelectWorldScreen, seen + " ticks");
        Checkbox box = (Checkbox) field(mc.screen.getClass(), "rerollBox").get(mc.screen);
        check("D: re-roll offered, not ticked", box != null && !box.selected(), "");
        rows(mc.screen);
        box.onPress();
    }

    static void verifyD(Minecraft mc) throws Exception {
        var server = mc.getSingleplayerServer();
        var data = server.getWorldData();
        var options = data.worldGenOptions();
        check("D: same name", data.getLevelName().equals("Keep Me"), data.getLevelName());
        check("D: new seed", options.seed() != 12345L && options.seed() != 0, "" + options.seed());
        check("D: same mode, difficulty, commands", data.getGameType() == GameType.CREATIVE && data.getDifficulty() == Difficulty.EASY && data.isAllowCommands() && !data.isHardcore(), data.getGameType() + " " + data.getDifficulty());
        check("D: same game rules", data.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY), "");
        check("D: same structures and bonus chest", !options.generateStructures() && options.generateBonusChest(), "");
        check("D: same world type", server.overworld().isFlat() != NORMAL, "");
        check("D: same data packs", server.getPackRepository().getSelectedIds().containsAll(List.of("file/testpack", "file/zipped.zip"))
                && server.getFunctions().get(net.minecraft.resources.ResourceLocation.parse("wdctest:hello")).isPresent(), "" + server.getPackRepository().getSelectedIds());
        check("D: a fresh world", server.overworld().getGameTime() < 1000, "" + server.overworld().getGameTime());
        check("D: same folder name", ex("saves/KeepMe/level.dat") && !ex("saves/Keep Me"), "");
        check("D: no temporary files left", temp().equals(tempBefore), "" + temp());
    }

    static void verifyE(Minecraft mc) throws Exception {
        check("E: back at the empty world list", mc.screen instanceof SelectWorldScreen, "" + mc.screen);
        check("E: no world made", !ex("saves/KeepMe"), "");
        check("E: no temporary files left", temp().equals(tempBefore), "" + temp());
    }

    static boolean atTitle(Minecraft mc) { return mc.level == null && mc.getSingleplayerServer() == null && mc.screen instanceof TitleScreen; }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getOverlay() != null) return; // the game is still starting
        ticks++;
        inWorld = mc.player != null && mc.level != null && !(mc.screen instanceof net.minecraft.client.gui.screens.ReceivingLevelScreen) ? inWorld + 1 : 0;
        if (ticks % 200 == 0) info("heartbeat state=" + state + " screen=" + mc.screen);
        try {
            switch (state) {
                case 0 -> {
                    if (mc.screen != null && !(mc.screen instanceof TitleScreen) && ticks > 100) mc.setScreen(new TitleScreen());
                    if (mc.screen instanceof TitleScreen && ticks > 40) {
                        g = mc.gameDirectory.toPath().toAbsolutePath().normalize();
                        info("system " + System.getProperty("os.name") + " " + System.getProperty("os.version") + " " + System.getProperty("os.arch") + ", graphics " + com.mojang.blaze3d.platform.GlUtil.getRenderer() + " " + com.mojang.blaze3d.platform.GlUtil.getOpenGLVersion());
                        // Older leftovers (orphans) that must be listed but never ticked.
                        touch("config/jei/world/local/OldLookups/lookupHistory.json");
                        touch("ESM/OldWorld/anchors.dat");
                        touch("local/ftbchunks/data/11111111-2222-3333-4444-555555555555/dimensions.txt");
                        touch("journeymap/data/mp/someserver/waypoints/w.json");
                        touch("simplebackups/Retired/Retired_2026-01-01_00-00-00.zip");
                        touch("backups/2026-01-01_00-00-00_Retired.zip");
                        if (FROM.equals("F")) { tempBefore = temp(); state = 30; ticks = 0; return; } // from phase F on
                        createFlat(mc, "KeepMe", "Keep Me");
                        state = 1; ticks = 0;
                    }
                }
                case 1, 3 -> { if (inWorld > 200) { mc.level.disconnect(); mc.disconnect(new net.minecraft.client.gui.screens.GenericMessageScreen(Component.literal("saving"))); mc.setScreen(new TitleScreen()); state++; ticks = 0; } }
                case 2 -> { if (atTitle(mc) && ticks > 20 && FROM.equals("D")) { prepareD(); state = 16; ticks = 0; } // from phase D on
                    else if (atTitle(mc) && ticks > 20) { create(mc, "DeleteMe", "Delete Me"); state = 3; ticks = 0; } }
                case 4 -> { if (atTitle(mc) && ticks > 20) { prepare(mc); state = 5; ticks = 0; } }
                // Phase A: delete DeleteMe while DeleteMeCopy shares its FTB id and display name.
                case 5 -> { if (startDelete(mc, "DeleteMe")) { state = 6; ticks = 0; } }
                case 6 -> { if (confirmDelete(mc)) { state = 7; ticks = 0; } }
                case 7 -> { if (cleanupScreen(mc) != null && shot(mc, "after-delete.png")) { phaseA(mc); state = 8; ticks = 0; } else timeout("cleanup screen A") ; }
                case 8 -> { if (ticks > 10) { verifyA(); state = 9; ticks = 0; } }
                // Phase B: delete the copy, now the only user.
                case 9 -> { if (startDelete(mc, "DeleteMeCopy")) { state = 10; ticks = 0; } }
                case 10 -> { if (confirmDelete(mc)) { state = 11; ticks = 0; } }
                case 11 -> { if (cleanupScreen(mc) != null) { phaseB(mc); state = 12; ticks = 0; } else timeout("cleanup screen B"); }
                case 12 -> { if (ticks > 10) { verifyB(); state = 13; ticks = 0; } }
                // Phase C: Mods > Config opens the leftovers list on its own.
                case 13 -> { phaseC(mc); state = 14; ticks = 0; }
                case 14 -> { if (shot(mc, "mods-config.png")) { pressC(mc); state = 15; ticks = 0; } }
                case 15 -> { if (ticks > 10) { verifyC(); prepareD(); state = 16; ticks = 0; } }
                // Phase D: delete the only world left and make it again with a new seed.
                case 16 -> { if (startDelete(mc, "KeepMe")) { state = 17; ticks = 0; } }
                case 17 -> { long t = System.nanoTime(); if (confirmDelete(mc)) { deleteMs = (System.nanoTime() - t) / 1_000_000; state = 18; ticks = 0; } }
                case 18 -> { if (cleanupScreen(mc) != null) { if (seen < 0) seen = ticks; if (!ticked) { phaseD(mc); ticked = true; } if (shot(mc, "reroll.png")) { press(mc.screen, "cubicdreams_world_delete_cleanup.clean.reroll"); gone("D", "KeepMe", "Keep Me"); state = 19; ticks = 0; } } else timeout("cleanup screen D"); }
                case 19 -> { if (inWorld > 200) { verifyD(mc); state = 20; ticks = 0; } else if (ticks > 20000) timeout("the new world"); }
                case 20 -> { if (ticks > 20) { mc.level.disconnect(); mc.disconnect(new net.minecraft.client.gui.screens.GenericMessageScreen(Component.literal("saving"))); mc.setScreen(new TitleScreen()); state = 21; ticks = 0; } }
                // Phase E: delete it again without the tick. The empty world list stays; opening it anew works as always.
                case 21 -> { if (mc.level == null && mc.getSingleplayerServer() == null && ticks > 20 && startDelete(mc, "KeepMe")) { state = 22; ticks = 0; } }
                case 22 -> { if (confirmDelete(mc)) { state = 23; ticks = 0; } }
                case 23 -> { if (cleanupScreen(mc) != null) { press(mc.screen, "cubicdreams_world_delete_cleanup.keep"); state = 24; ticks = 0; } else timeout("cleanup screen E"); }
                case 24 -> { if (ticks > 40) { verifyE(mc); long t = System.nanoTime(); mc.setScreen(new SelectWorldScreen(new TitleScreen())); info("opening Create New World took " + (System.nanoTime() - t) / 1_000_000 + " ms"); state = 25; ticks = 0; } }
                case 25 -> { if (ticks > 5) { check("E: an empty world list opened anew still leads to Create New World", mc.screen instanceof net.minecraft.client.gui.screens.worldselection.CreateWorldScreen, "" + mc.screen); mc.setScreen(new TitleScreen()); state = 30; ticks = 0; } }

                // Phase F: a hardcore world in which the player died, next to a world with nearly the same name. First the cleanup can't finish.
                case 30 -> { if (atTitle(mc) && ticks > 20) { createHardcore(mc, "Hard", "Hard"); state = 31; ticks = 0; } }
                case 31, 33 -> { if (inWorld > 200) { leave(mc); state++; ticks = 0; } }
                case 32 -> { if (atTitle(mc) && ticks > 20) { createHardcore(mc, "Hard (1)", "Hard (1)"); state = 34; ticks = 0; } }
                case 34 -> { if (inWorld > 200) { var p = mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst(); mc.getSingleplayerServer().execute(p::kill); state = 35; ticks = 0; } }
                case 35 -> { if (ticks > 60) { info("after dying: dead=" + mc.player.isDeadOrDying() + " screen=" + mc.screen); check("F: the player died", mc.player.isDeadOrDying(), ""); leave(mc); state = 36; ticks = 0; } }
                case 36 -> { if (atTitle(mc) && ticks > 20) { prepareF(mc); state = 37; ticks = 0; } }
                case 37 -> { if (startDelete(mc, "Hard (1)")) { state = 38; ticks = 0; } }
                case 38 -> { if (confirmDelete(mc)) { state = 39; ticks = 0; } }
                case 39 -> { if (cleanupScreen(mc) != null) { phaseF(mc); state = 40; ticks = 0; } else timeout("cleanup screen F"); }
                case 40 -> { if (shot(mc, "not-clean.png")) { verifyNotClean(mc); state = 41; ticks = 0; } }
                case 41 -> { press(mc.screen, "cubicdreams_world_delete_cleanup.clean.reroll"); gone("F", "Hard (1)", "Hard (1)"); state = 42; ticks = 0; }
                case 42 -> { if (inWorld > 200) { verifyF(mc); state = 43; ticks = 0; } else if (ticks > 20000) timeout("the new hardcore world"); }
                case 43 -> { if (ticks > 20) { leave(mc); state = 44; ticks = 0; } }

                // Phase G: Minecraft can't delete the world completely, so nothing else is deleted and nothing is offered.
                case 44 -> { if (atTitle(mc) && ticks > 20) { prepareG(); state = 45; ticks = 0; } }
                case 45 -> { if (startDelete(mc, "Stuck")) { state = 46; ticks = 0; } }
                case 46 -> { if (confirmDelete(mc)) { state = 47; ticks = 0; } }
                case 47 -> { if (ticks > 80) { verifyG(mc); state = 48; ticks = 0; } }

                // Phase H: another world is deleted while the list is open, then "Keep files and re-roll" by itself.
                case 48 -> { if (startDelete(mc, "Hard (1)")) { state = 49; ticks = 0; } }
                case 49 -> { if (confirmDelete(mc)) { state = 50; ticks = 0; } }
                case 50 -> { if (cleanupScreen(mc) != null) { firstScreen = mc.screen; firstRows = rows(mc.screen).size(); try (var a = mc.getLevelSource().createAccess("Hard")) { a.deleteLevel(); } state = 51; ticks = 0; } else timeout("cleanup screen H"); }
                case 51 -> { if (ticks > 80) { check("H: the open list isn't replaced", mc.screen == firstScreen && rows(mc.screen).size() == firstRows, ""); press(mc.screen, "cubicdreams_world_delete_cleanup.keep"); state = 52; ticks = 0; } }
                case 52 -> { if (cleanupScreen(mc) != null && mc.screen != firstScreen) { phaseH(mc); state = 53; ticks = 0; } else timeout("second cleanup screen H"); }
                case 53 -> { if (inWorld > 200) { verifyH(mc); state = 54; ticks = 0; } else if (ticks > 20000) timeout("the new world H"); }
                case 54 -> { if (ticks > 20) { leave(mc); state = 55; ticks = 0; } }
                case 55 -> { if (atTitle(mc) && ticks > 20) { check("H: no temporary files left", temp().equals(tempBefore), "" + temp()); finish(mc); } }
                default -> {}
            }
        } catch (Throwable t) {
            System.out.println("[SMOKE] ERROR " + t);
            t.printStackTrace(System.out);
            allPass = false;
            finish(mc);
        }
    }

    // ---------- phases F to H ----------

    static final String FROM = System.getenv().getOrDefault("WDC_FROM", "A");
    static Screen firstScreen;
    static int firstRows;
    static Path stuck;
    static java.util.Map<String, String> neighbour;

    static void leave(Minecraft mc) {
        mc.level.disconnect();
        mc.disconnect(new net.minecraft.client.gui.screens.GenericMessageScreen(Component.literal("saving")));
        mc.setScreen(new TitleScreen());
    }

    static void createHardcore(Minecraft mc, String id, String name) {
        GameRules rules = new GameRules();
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
        mc.createWorldOpenFlows().createFreshLevel(id, new LevelSettings(name, GameType.SURVIVAL, true, Difficulty.HARD, false, rules, WorldDataConfiguration.DEFAULT),
                new WorldOptions(12345L, true, false),
                r -> NORMAL ? WorldPresets.createNormalWorldDimensions(r) : r.registryOrThrow(net.minecraft.core.registries.Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), new TitleScreen());
    }

    static java.io.RandomAccessFile open;

    /** Makes a file impossible to delete, or possible again. Linux needs root for it. On Windows the file is open, as if another program uses it. */
    static void immutable(Path p, boolean on) throws Exception {
        String os = System.getProperty("os.name");
        if (os.startsWith("Windows")) {
            if (on) open = new java.io.RandomAccessFile(p.toFile(), "rw"); else open.close();
            return;
        }
        String[] cmd = os.startsWith("Mac") ? new String[] {"chflags", on ? "uchg" : "nouchg", p.toString()} : new String[] {"chattr", on ? "+i" : "-i", p.toString()};
        int code = new ProcessBuilder(cmd).start().waitFor();
        if (code != 0) throw new IllegalStateException(cmd[0] + " doesn't work here: " + code);
    }

    static void leftovers(String id, String name) throws Exception {
        touch("ESM/" + name + "/anchors.dat");
        touch("config/jei/world/local/" + id + "/bookmarks.ini");
        touch("simplebackups/" + id + "/" + id + "_2026-11-26_00-00-00.zip");
        touch("backups/2026-11-26_00-00-" + (10 + id.length()) + "_" + id + ".zip"); // not two worlds in the same second
    }

    /** Every file outside saves/ that is named after this world, with its size. */
    static java.util.Map<String, String> filesOf(String id, String name) throws Exception {
        java.util.Map<String, String> m = new java.util.TreeMap<>();
        for (String d : List.of("ESM/" + name, "config/jei/world/local/" + id, "simplebackups/" + id, "saves/" + id)) {
            if (!ex(d)) continue;
            try (Stream<Path> s = Files.walk(g.resolve(d))) { for (Path p : s.filter(Files::isRegularFile).toList()) m.put(g.relativize(p).toString().replace('\\', '/'), "" + Files.size(p)); }
        }
        try (Stream<Path> s = Files.list(g.resolve("backups"))) { s.filter(p -> p.getFileName().toString().matches(".{19}_\\Q" + id + "\\E\\.zip")).forEach(p -> m.put(p.getFileName().toString(), "" + p.toFile().length())); }
        return m;
    }

    /** Called right after pressing the button: the new world has just been started, and nothing of the old one may be left. */
    static void gone(String phase, String id, String name) throws Exception {
        var left = filesOf(id, name).keySet().stream().filter(f -> !f.startsWith("saves/")).toList();
        check(phase + ": everything ticked is gone before the new world starts", left.isEmpty(), "" + left);
    }

    static void prepareF(Minecraft mc) throws Exception {
        leftovers("Hard (1)", "Hard (1)");
        leftovers("Hard", "Hard");
        try (var a = mc.getLevelSource().createAccess("Hard (1)")) { a.makeWorldBackup(); }
        neighbour = filesOf("Hard", "Hard");
        stuck = g.resolve("ESM/Hard (1)/anchors.dat");
        immutable(stuck, true);
    }

    static void phaseF(Minecraft mc) throws Exception {
        info("--- Phase F: hardcore world with a dead player, cleanup that can't finish");
        List<RowView> r = rows(mc.screen);
        for (String k : List.of("esm", "jei", "simplebackups", "backups")) expect(r, k, "Hard (1)", true);
        check("F: nothing of the world \"Hard\" offered", r.stream().noneMatch(v -> v.arg.equals("Hard")), "");
        // Changing the window size builds the list again; what the player ticked has to stay.
        find(r, "jei", "Hard (1)").box.onPress();
        RowView old = r.stream().filter(v -> v.key.equals("esm.old")).findFirst().orElseThrow();
        old.box.onPress();
        ((Checkbox) field(mc.screen.getClass(), "rerollBox").get(mc.screen)).onPress();
        int w = mc.screen.width, h = mc.screen.height;
        mc.screen.resize(mc, w - 60, h - 20);
        mc.screen.resize(mc, w, h);
        List<RowView> r2 = rows(mc.screen);
        check("F: resizing keeps the ticks", !find(r2, "jei", "Hard (1)").on && find(r2, "esm.old", old.arg).on && find(r2, "backups", "Hard (1)").on
                && ((Checkbox) field(mc.screen.getClass(), "rerollBox").get(mc.screen)).selected(), "");
        find(r2, "jei", "Hard (1)").box.onPress();
        find(r2, "esm.old", old.arg).box.onPress();
        press(mc.screen, "cubicdreams_world_delete_cleanup.clean.reroll");
    }

    static void verifyNotClean(Minecraft mc) throws Exception {
        check("F: cleanup not finished, so no new world", cleanupScreen(mc) != null && mc.level == null && mc.getSingleplayerServer() == null && !ex("saves/Hard (1)"), "" + mc.screen);
        List<RowView> r = rows(mc.screen);
        check("F: only what is left is listed, still ticked", r.stream().filter(v -> !v.key.contains(".")).map(v -> v.key + v.on).toList().equals(List.of("esmtrue")), "");
        check("F: re-roll still ticked", ((Checkbox) field(mc.screen.getClass(), "rerollBox").get(mc.screen)).selected(), "");
        immutable(stuck, false);
    }

    static void verifyF(Minecraft mc) throws Exception {
        var server = mc.getSingleplayerServer();
        var data = server.getWorldData();
        check("F: still hardcore", data.isHardcore() && data.getDifficulty() == Difficulty.HARD && data.getGameType() == GameType.SURVIVAL && !data.isAllowCommands() && mc.level.getLevelData().isHardcore(),
                data.isHardcore() + " " + data.getDifficulty() + " " + data.getGameType());
        check("F: same name and folder", data.getLevelName().equals("Hard (1)") && ex("saves/Hard (1)/level.dat") && !ex("saves/Hard (1) (1)"), data.getLevelName());
        check("F: new seed", data.worldGenOptions().seed() != 12345L, "" + data.worldGenOptions().seed());
        check("F: same game rules and structures", !data.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT) && data.worldGenOptions().generateStructures(), "");
        var p = server.getPlayerList().getPlayers().getFirst();
        check("F: the player is alive again and not a spectator", p.isAlive() && p.gameMode.getGameModeForPlayer() == GameType.SURVIVAL && p.getStats().getValue(net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.DEATHS)) == 0, "" + p.gameMode.getGameModeForPlayer());
        check("F: the world \"Hard\" is untouched", filesOf("Hard", "Hard").equals(neighbour) && !neighbour.isEmpty(), neighbour.size() + " files");
    }

    static void prepareG() throws Exception {
        Path w = g.resolve("saves/Stuck");
        Files.createDirectories(w);
        Files.copy(g.resolve("saves/Hard/level.dat"), w.resolve("level.dat"));
        leftovers("Stuck", "Hard");
        stuck = w.resolve("aaa-stuck.txt");
        Files.writeString(stuck, "x");
        immutable(stuck, true);
        neighbour = filesOf("Hard", "Hard");
    }

    static void verifyG(Minecraft mc) throws Exception {
        check("G: no cleanup after a failed delete", cleanupScreen(mc) == null && ex("saves/Stuck/aaa-stuck.txt"), "" + mc.screen);
        check("G: its other files are still there", ex("config/jei/world/local/Stuck/bookmarks.ini") && ex("simplebackups/Stuck") && ex("backups/2026-11-26_00-00-15_Stuck.zip"), "");
        check("G: the world \"Hard\" is untouched", filesOf("Hard", "Hard").equals(neighbour), "");
        check("G: no temporary files left", temp().equals(tempBefore), "" + temp());
        immutable(stuck, false);
        try (Stream<Path> s = Files.walk(g.resolve("saves/Stuck"))) { for (Path p : s.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(p); }
        leftovers("Hard (1)", "Hard (1)");
        mc.setScreen(new TitleScreen());
    }

    static void phaseH(Minecraft mc) throws Exception {
        info("--- Phase H: keep files and re-roll");
        check("H: the first list kept everything", ex("ESM/Hard (1)/anchors.dat") && ex("simplebackups/Hard (1)") && !ex("saves/Hard (1)"), "");
        List<RowView> r = rows(mc.screen);
        expect(r, "simplebackups", "Hard", true);
        ((Checkbox) field(mc.screen.getClass(), "rerollBox").get(mc.screen)).onPress();
        neighbour = filesOf("Hard", "Hard");
        press(mc.screen, "cubicdreams_world_delete_cleanup.keep.reroll");
    }

    static void verifyH(Minecraft mc) throws Exception {
        var data = mc.getSingleplayerServer().getWorldData();
        check("H: hardcore world made again", data.isHardcore() && data.getLevelName().equals("Hard") && data.worldGenOptions().seed() != 12345L && ex("saves/Hard/level.dat"), data.getLevelName() + " " + data.worldGenOptions().seed());
        var now = filesOf("Hard", "Hard");
        check("H: all files kept", !neighbour.isEmpty() && neighbour.entrySet().stream().allMatch(e -> e.getValue().equals(now.get(e.getKey())) || e.getKey().contains("jei")), neighbour.keySet() + "");
    }

    static void timeout(String what) { if (ticks > 400) { check(what + " appeared", false, "timed out, screen=" + Minecraft.getInstance().screen); finish(Minecraft.getInstance()); } }

    static void finish(Minecraft mc) {
        System.out.println("[SMOKE] RESULT " + (allPass ? "ALL PASS" : "SOME FAILED"));
        state = 99;
        if (!HOLD) mc.stop();
    }

    static void prepare(Minecraft mc) throws Exception {
        Path del = g.resolve("saves/DeleteMe"), keep = g.resolve("saves/KeepMe");
        Path snbt = del.resolve("ftbteams/ftbteams.snbt");
        info("ftbteams.snbt head: " + (Files.exists(snbt) ? Files.readString(snbt).lines().limit(4).toList() : "missing"));
        ftbDel = cubicdreams.worlddeletecleanup.WorldInfo.read(del).ftbId();
        ftbKeep = cubicdreams.worlddeletecleanup.WorldInfo.read(keep).ftbId();
        check("FTB id read from world", ftbDel != null && ftbKeep != null && !ftbDel.equals(ftbKeep), "del=" + ftbDel + " keep=" + ftbKeep);
        try (Stream<Path> s = Files.list(g.resolve("local/ftbchunks/data"))) { info("ftbchunks data dirs: " + s.map(p -> p.getFileName().toString()).toList()); }
        info("made by the real mods: jei DeleteMe=" + ex("config/jei/world/local/DeleteMe") + ", ftbchunks DeleteMe=" + ex("local/ftbchunks/data/" + ftbDel)
                + ", journeymap sp DeleteMe=" + ex("journeymap/data/sp/DeleteMe") + ", ESM 'Delete Me'=" + ex("ESM/Delete Me") + ", simplebackups DeleteMe=" + ex("simplebackups/DeleteMe"));
        check("FTB Chunks made its map folder for DeleteMe", ex("local/ftbchunks/data/" + ftbDel), ftbDel);
        check("JourneyMap made its folder for DeleteMe", ex("journeymap/data/sp/DeleteMe"), "");
        // Fill in what a short session doesn't create (ESM writes anchors only when you set some; Simple Backups waits 5 min).
        if (!ex("config/jei/world/local/DeleteMe")) touch("config/jei/world/local/DeleteMe/lookupHistory.json");
        if (!ex("config/jei/world/local/KeepMe")) touch("config/jei/world/local/KeepMe/lookupHistory.json");
        touch("ESM/Delete Me/anchors.dat");
        touch("ESM/Keep Me/anchors.dat");
        touch("simplebackups/DeleteMe/DeleteMe_2026-11-26_00-00-00.zip");
        touch("simplebackups/KeepMe/KeepMe_2026-11-26_00-00-00.zip");
        // Real vanilla backups.
        LevelStorageSource src = mc.getLevelSource();
        for (String id : List.of("DeleteMe", "KeepMe")) try (var a = src.createAccess(id)) { a.makeWorldBackup(); }
        // A copy of DeleteMe: same display name and same FTB id.
        Path copy = g.resolve("saves/DeleteMeCopy");
        Files.createDirectories(copy.resolve("ftbteams"));
        Files.copy(del.resolve("level.dat"), copy.resolve("level.dat"));
        Files.copy(snbt, copy.resolve("ftbteams/ftbteams.snbt"));
    }

    static boolean startDelete(Minecraft mc, String id) throws Exception {
        if (!(mc.screen instanceof SelectWorldScreen)) { if (ticks > 5) mc.setScreen(new SelectWorldScreen(new TitleScreen())); return false; }
        WorldSelectionList list = (WorldSelectionList) field(SelectWorldScreen.class, "list").get(mc.screen);
        for (Object e : list.children()) {
            if (e instanceof WorldSelectionList.WorldListEntry w && ((LevelSummary) field(WorldSelectionList.WorldListEntry.class, "summary").get(w)).getLevelId().equals(id)) {
                w.deleteWorld();
                info("delete pressed for " + id + ", confirm screen=" + mc.screen.getClass().getName());
                return true;
            }
        }
        if (ticks > 200) { check("world " + id + " in list", false, "not found"); finish(mc); }
        return false;
    }

    static boolean confirmDelete(Minecraft mc) {
        if (ticks < 5) return false;
        String del = Component.translatable("selectWorld.deleteButton").getString();
        List<String> seen = new ArrayList<>();
        for (GuiEventListener l : mc.screen.children()) {
            if (l instanceof Checkbox c) seen.add("[checkbox " + c.getMessage().getString() + "=" + c.selected() + "]");
            else if (l instanceof AbstractButton b) {
                seen.add(b.getMessage().getString());
                if (b.getMessage().getString().equals(del)) { info("confirm screen widgets: " + seen); b.onPress(); return true; }
            }
        }
        check("Delete button found on confirm screen", false, mc.screen.getClass().getName() + " " + seen);
        finish(mc);
        return false;
    }

    record RowView(Object row, String key, String arg, boolean on, String shared, Checkbox box) {}

    static Screen cleanupScreen(Minecraft mc) {
        return mc.screen != null && mc.screen.getClass().getSimpleName().equals("CleanupScreen") ? mc.screen : null;
    }

    static List<RowView> rows(Screen s) throws Exception {
        List<RowView> out = new ArrayList<>();
        for (Object r : (List<?>) field(s.getClass(), "rows").get(s)) {
            Object item = field(r.getClass(), "item").get(r);
            Checkbox box = (Checkbox) field(r.getClass(), "box").get(r);
            out.add(new RowView(r, (String) call(item, "key"), (String) call(item, "arg"), box.selected(), (String) call(item, "sharedWith"), box));
        }
        out.forEach(v -> info("row " + v.key + " '" + v.arg + "' ticked=" + v.on + (v.shared != null ? " shared=" + v.shared : "")));
        return out;
    }

    static RowView find(List<RowView> rows, String key, String arg) {
        return rows.stream().filter(r -> r.key.equals(key) && (arg == null || r.arg.equals(arg))).findFirst().orElse(null);
    }

    static void expect(List<RowView> rows, String key, String arg, boolean on) {
        RowView r = find(rows, key, arg);
        check("row " + key + " " + arg + (on ? " ticked" : " unticked"), r != null && r.on == on, r == null ? "missing" : "ticked=" + r.on);
    }

    static void press(Screen s, String langKey) {
        String text = Component.translatable(langKey).getString();
        for (GuiEventListener l : s.children()) if (l instanceof AbstractButton b && b.getMessage().getString().equals(text)) { b.onPress(); return; }
        check("button " + text, false, "not found");
    }

    static void phaseA(Minecraft mc) throws Exception {
        info("--- Phase A: delete DeleteMe (copy shares FTB id and name)");
        check("JourneyMap's own checkbox removed its folder", !ex("journeymap/data/sp/DeleteMe"), "");
        List<RowView> r = rows(cleanupScreen(mc));
        expect(r, "esm", "Delete Me", false);
        check("ESM marked shared with the copy", "DeleteMeCopy".equals(find(r, "esm", "Delete Me") == null ? null : find(r, "esm", "Delete Me").shared), "");
        expect(r, "ftbchunks", "DeleteMe", false);
        expect(r, "jei", "DeleteMe", true);
        expect(r, "simplebackups", "DeleteMe", true);
        expect(r, "backups", "DeleteMe", true);
        expect(r, "jei.old", "OldLookups", false);
        expect(r, "esm.old", "OldWorld", false);
        expect(r, "ftbchunks.old", "11111111", false);
        expect(r, "journeymap.server", "someserver", false);
        expect(r, "simplebackups.old", "Retired", false);
        expect(r, "backups.old", "Retired", false);
        check("nothing of KeepMe offered", r.stream().noneMatch(v -> v.arg.contains("Keep")), "");
        check("no orphan is ticked", r.stream().filter(v -> v.key.contains(".")).noneMatch(v -> v.on), "");
        press(cleanupScreen(mc), "cubicdreams_world_delete_cleanup.clean");
    }

    static boolean vanillaBackup(String id) throws Exception {
        try (Stream<Path> s = Files.list(g.resolve("backups"))) { return s.anyMatch(p -> p.getFileName().toString().matches("\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2}_" + id + "\\.zip")); }
    }

    static void keepIntact() throws Exception {
        check("KeepMe world and its files untouched", ex("saves/KeepMe/level.dat") && ex("config/jei/world/local/KeepMe") && ex("ESM/Keep Me/anchors.dat")
                && ex("simplebackups/KeepMe") && vanillaBackup("KeepMe") && ex("local/ftbchunks/data/" + ftbKeep) && ex("journeymap/data/sp/KeepMe"), "");
    }

    static void verifyA() throws Exception {
        check("A: JEI DeleteMe removed", !ex("config/jei/world/local/DeleteMe"), "");
        check("A: Simple Backups DeleteMe removed", !ex("simplebackups/DeleteMe"), "");
        check("A: vanilla backup DeleteMe removed", !vanillaBackup("DeleteMe"), "");
        check("A: shared ESM folder kept", ex("ESM/Delete Me/anchors.dat"), "");
        check("A: shared FTB Chunks map kept", ex("local/ftbchunks/data/" + ftbDel), "");
        check("A: orphans untouched", ex("config/jei/world/local/OldLookups") && ex("ESM/OldWorld") && ex("simplebackups/Retired"), "");
        keepIntact();
    }

    static void phaseB(Minecraft mc) throws Exception {
        info("--- Phase B: delete DeleteMeCopy (now the only user)");
        List<RowView> r = rows(cleanupScreen(mc));
        expect(r, "esm", "Delete Me", true);
        expect(r, "ftbchunks", "DeleteMeCopy", true);
        press(cleanupScreen(mc), "cubicdreams_world_delete_cleanup.clean");
    }

    static void verifyB() throws Exception {
        check("B: ESM 'Delete Me' removed", !ex("ESM/Delete Me"), "");
        check("B: FTB Chunks map removed", !ex("local/ftbchunks/data/" + ftbDel), "");
        check("B: ESM global list kept", !ex("ESM") || Files.isDirectory(g.resolve("ESM")), "");
        keepIntact();
    }

    static void phaseC(Minecraft mc) throws Exception {
        info("--- Phase C: Mods > World Delete Cleanup > Config");
        var factory = ModList.get().getModContainerById("cubicdreams_world_delete_cleanup").flatMap(c -> c.getCustomExtension(IConfigScreenFactory.class));
        check("config button registered", factory.isPresent(), "");
        Screen s = factory.get().createScreen(ModList.get().getModContainerById("cubicdreams_world_delete_cleanup").get(), new TitleScreen());
        mc.setScreen(s);
        List<RowView> r = rows(s);
        check("only orphans, none ticked", !r.isEmpty() && r.stream().allMatch(v -> v.key.contains(".") && !v.on), r.size() + " rows");
        check("KeepMe not listed", r.stream().noneMatch(v -> v.arg.contains("Keep")), "");
        RowView oldLookups = find(r, "jei.old", "OldLookups");
        oldLookups.box.onPress(); // tick only OldLookups
    }

    static void pressC(Minecraft mc) { press(mc.screen, "cubicdreams_world_delete_cleanup.clean"); }

    static int shotWait = 0;
    static boolean shot(Minecraft mc, String name) {
        if (++shotWait < 40) return false;
        shotWait = 0;
        net.minecraft.client.Screenshot.grab(g.toFile(), name, mc.getMainRenderTarget(), c -> info("screenshot " + c.getString()));
        return true;
    }

    static void verifyC() throws Exception {
        check("C: ticked OldLookups removed", !ex("config/jei/world/local/OldLookups"), "");
        check("C: unticked orphans kept", ex("ESM/OldWorld") && ex("local/ftbchunks/data/11111111-2222-3333-4444-555555555555")
                && ex("journeymap/data/mp/someserver") && ex("simplebackups/Retired") && ex("backups/2026-01-01_00-00-00_Retired.zip"), "");
        keepIntact();
    }

    static Field field(Class<?> c, String name) throws Exception { Field f = c.getDeclaredField(name); f.setAccessible(true); return f; }
    static Object call(Object o, String name) throws Exception { Method m = o.getClass().getDeclaredMethod(name); m.setAccessible(true); return m.invoke(o); }
}
