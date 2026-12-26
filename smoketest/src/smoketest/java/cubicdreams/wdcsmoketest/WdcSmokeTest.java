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
    static void touch(String rel) throws Exception { Path p = g.resolve(rel); Files.createDirectories(p.getParent()); Files.writeString(p, "x".repeat(100)); }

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
        check("D: same data packs", server.getPackRepository().getSelectedIds().contains("file/testpack")
                && server.getFunctions().get(net.minecraft.resources.ResourceLocation.parse("wdctest:hello")).isPresent(), "" + server.getPackRepository().getSelectedIds());
        check("D: a fresh world", server.overworld().getGameTime() < 1000, "" + server.overworld().getGameTime());
        check("D: old leftovers gone", !vanillaBackup("KeepMe") && !ex("simplebackups/KeepMe") && !ex("config/jei/world/local/KeepMe") && !ex("saves/KeepMe"), "");
        check("D: no temporary files left", temp().equals(tempBefore), "" + temp());
    }

    static void verifyE(Minecraft mc) throws Exception {
        check("E: back at the empty world list", mc.screen instanceof SelectWorldScreen, "" + mc.screen);
        check("E: no world made", !ex("saves/Keep Me"), "");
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
                        // Older leftovers (orphans) that must be listed but never ticked.
                        touch("config/jei/world/local/OldLookups/lookupHistory.json");
                        touch("ESM/OldWorld/anchors.dat");
                        touch("local/ftbchunks/data/11111111-2222-3333-4444-555555555555/dimensions.txt");
                        touch("journeymap/data/mp/someserver/waypoints/w.json");
                        touch("simplebackups/Retired/Retired_2026-01-01_00-00-00.zip");
                        touch("backups/2026-01-01_00-00-00_Retired.zip");
                        createFlat(mc, "KeepMe", "Keep Me");
                        state = 1; ticks = 0;
                    }
                }
                case 1, 3 -> { if (inWorld > 200) { mc.level.disconnect(); mc.disconnect(new net.minecraft.client.gui.screens.GenericMessageScreen(Component.literal("saving"))); mc.setScreen(new TitleScreen()); state++; ticks = 0; } }
                case 2 -> { if (atTitle(mc) && ticks > 20 && "D".equals(System.getenv("WDC_FROM"))) { prepareD(); state = 16; ticks = 0; } // only phases D and E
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
                case 18 -> { if (cleanupScreen(mc) != null) { if (seen < 0) seen = ticks; if (!ticked) { phaseD(mc); ticked = true; } if (shot(mc, "reroll.png")) { press(mc.screen, "cubicdreams_world_delete_cleanup.clean.reroll"); state = 19; ticks = 0; } } else timeout("cleanup screen D"); }
                case 19 -> { if (inWorld > 200) { verifyD(mc); state = 20; ticks = 0; } else if (ticks > 20000) timeout("the new world"); }
                case 20 -> { if (ticks > 20) { mc.level.disconnect(); mc.disconnect(new net.minecraft.client.gui.screens.GenericMessageScreen(Component.literal("saving"))); mc.setScreen(new TitleScreen()); state = 21; ticks = 0; } }
                // Phase E: delete it again without the tick. The empty world list stays; opening it anew works as always.
                case 21 -> { if (mc.level == null && mc.getSingleplayerServer() == null && ticks > 20 && startDelete(mc, "Keep Me")) { state = 22; ticks = 0; } }
                case 22 -> { if (confirmDelete(mc)) { state = 23; ticks = 0; } }
                case 23 -> { if (cleanupScreen(mc) != null) { press(mc.screen, "cubicdreams_world_delete_cleanup.keep"); state = 24; ticks = 0; } else timeout("cleanup screen E"); }
                case 24 -> { if (ticks > 40) { verifyE(mc); long t = System.nanoTime(); mc.setScreen(new SelectWorldScreen(new TitleScreen())); info("opening Create New World took " + (System.nanoTime() - t) / 1_000_000 + " ms"); state = 25; ticks = 0; } }
                case 25 -> { if (ticks > 5) { check("E: an empty world list opened anew still leads to Create New World", mc.screen instanceof net.minecraft.client.gui.screens.worldselection.CreateWorldScreen, "" + mc.screen); finish(mc); } }
                default -> {}
            }
        } catch (Throwable t) {
            System.out.println("[SMOKE] ERROR " + t);
            t.printStackTrace(System.out);
            allPass = false;
            finish(mc);
        }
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
