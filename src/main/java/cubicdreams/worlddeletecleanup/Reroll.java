package cubicdreams.worlddeletecleanup;

import com.mojang.datafixers.util.Pair;
import cubicdreams.worlddeletecleanup.mixin.CreateWorldScreenAccessor;
import cubicdreams.worlddeletecleanup.mixin.WorldCreationUiStateAccessor;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributeView;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;

/**
 * Makes a deleted world again with the same settings and a new random seed.
 * Minecraft's own "Re-Create" needs the world to still exist, so its level.dat and data packs are copied
 * to a temporary folder just before the delete. Nothing else of the old world is kept.
 */
public final class Reroll {
    private static final String WORLD = "world";
    private static boolean creating;

    private final Path temp;
    private final String folder;

    private Reroll(Path temp, String folder) { this.temp = temp; this.folder = folder; }

    /** True while a re-roll creates its world: the player already accepted this world's settings once. */
    public static boolean isCreating() { return creating; }

    /** Copies what is needed to make the world again, or returns null if that isn't possible. */
    @Nullable
    public static Reroll remember(Path worldDir) {
        if (!Files.isRegularFile(worldDir.resolve("level.dat"))) return null;
        Path temp = null;
        try {
            temp = Files.createTempDirectory("world-delete-cleanup-");
            Path copy = Files.createDirectories(temp.resolve("saves").resolve(WORLD));
            Files.copy(worldDir.resolve("level.dat"), copy.resolve("level.dat"));
            Path packs = Files.createDirectories(copy.resolve("datapacks"));
            Path from = worldDir.resolve("datapacks");
            if (Files.isDirectory(from)) copyTree(from, packs);
            return new Reroll(temp, worldDir.getFileName().toString());
        } catch (Exception e) {
            WorldDeleteCleanup.LOG.warn("Can't offer to make the world in {} again", worldDir, e);
            if (temp != null) discard(temp);
            return null;
        }
    }

    private static void copyTree(Path from, Path to) throws IOException {
        Files.walkFileTree(from, new SimpleFileVisitor<>() {
            @Override public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) throws IOException {
                Files.createDirectories(to.resolve(from.relativize(d).toString()));
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                if (!a.isRegularFile()) throw new IOException("Not a normal file: " + f); // leaving a data pack out would change the world
                Files.copy(f, to.resolve(from.relativize(f).toString()));
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /** Throws the copy away. */
    public void forget() { discard(temp); }

    /** Windows also copies the "read-only" mark of a file and then refuses to delete the copy. */
    private static void discard(Path temp) {
        try (Stream<Path> s = Files.walk(temp)) {
            for (Path p : s.toList()) {
                DosFileAttributeView dos = Files.getFileAttributeView(p, DosFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
                if (dos != null && File.separatorChar == '\\' && dos.readAttributes().isReadOnly()) dos.setReadOnly(false);
            }
        } catch (IOException | RuntimeException e) {
            WorldDeleteCleanup.LOG.warn("Could not prepare {} for deleting", temp, e);
        }
        Leftovers.deleteTree(temp);
    }

    /** Creates and opens the new world. Takes as long as creating any world, because Minecraft loads all data packs for it. */
    public void run(Minecraft mc, Screen parent) {
        mc.forceSetScreen(new GenericMessageScreen(Component.translatable("createWorld.preparing")));
        CreateWorldScreen screen;
        try (LevelStorageSource.LevelStorageAccess old = LevelStorageSource.createDefault(temp.resolve("saves")).createAccess(WORLD)) {
            Pair<LevelSettings, WorldCreationContext> data = mc.createWorldOpenFlows().recreateWorldData(old);
            Path packs = CreateWorldScreen.createTempDataPackDirFromExistingWorld(old.getLevelPath(LevelResource.DATAPACK_DIR), mc);
            data.getSecond().validate();
            screen = CreateWorldScreen.createFromExisting(mc, parent, data.getFirst(), data.getSecond(), packs);
        } catch (Exception e) {
            WorldDeleteCleanup.LOG.error("Could not make the world again", e);
            forget();
            mc.setScreen(new AlertScreen(() -> mc.setScreen(parent),
                    Component.translatable("selectWorld.recreate.error.title"), Component.translatable("selectWorld.recreate.error.text")));
            return;
        }
        forget();
        screen.getUiState().setSeed(""); // empty means random, the same as leaving the field empty
        WorldDeleteCleanup.LOG.info("Making world '{}' again with a new seed", screen.getUiState().getName());
        mc.setScreen(screen);
        // The same folder name as before. Everything that was just cleaned up is named after it, so the new world really starts clean.
        if (Files.notExists(mc.getLevelSource().getBaseDir().resolve(folder), LinkOption.NOFOLLOW_LINKS))
            ((WorldCreationUiStateAccessor) screen.getUiState()).wdc$setTargetFolder(folder);
        creating = true;
        try {
            ((CreateWorldScreenAccessor) screen).wdc$onCreate();
        } finally {
            creating = false;
        }
    }
}
