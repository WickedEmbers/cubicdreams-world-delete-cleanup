package cubicdreams.worlddeletecleanup;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;

/**
 * What other mods use to name a world's files.
 * @param levelId     folder name in saves/ (JEI, Simple Backups, vanilla backups, JourneyMap)
 * @param displayName name shown in the world list (Extreme Sound Muffler), null if there is none or it can't be read
 * @param ftbId       FTB Teams manager id from ftbteams/ftbteams.snbt (FTB Chunks map folder), null if there is none or it can't be read
 * @param nameUnknown the world has a display name, but it can't be read
 * @param ftbUnknown  the world has an FTB id, but it can't be read
 * @param linked      the folder in saves/ is only a link, so the world itself is somewhere else
 */
public record WorldInfo(String levelId, @Nullable String displayName, @Nullable String ftbId,
                        boolean nameUnknown, boolean ftbUnknown, boolean linked) {
    private static final Pattern FTB_ID = Pattern.compile("(?m)^\\s*id:\\s*\"([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})\"");

    /** Never throws. What can't be read is marked as unknown, so that nothing is deleted because of it. */
    public static WorldInfo read(Path worldDir) {
        String levelId = worldDir.getFileName().toString();
        if (!Files.isReadable(worldDir) || !Files.isDirectory(worldDir)) // for example a link to a drive that isn't connected
            return new WorldInfo(levelId, null, null, true, true, isLink(worldDir));

        String name = null;
        boolean nameUnknown = false;
        for (String file : new String[] {"level.dat", "level.dat_old"}) { // Minecraft falls back to the second one too
            Path dat = worldDir.resolve(file);
            if (Files.notExists(dat)) continue;
            name = levelName(dat);
            nameUnknown = name == null;
            if (name != null) break;
        }
        if (name != null && name.isBlank()) name = null;

        String ftb = null;
        boolean ftbUnknown = false;
        Path snbt = worldDir.resolve("ftbteams").resolve("ftbteams.snbt");
        if (!Files.notExists(snbt)) {
            try {
                Matcher m = FTB_ID.matcher(Files.readString(snbt, StandardCharsets.UTF_8));
                if (m.find()) ftb = m.group(1).toLowerCase(Locale.ROOT);
            } catch (Exception e) {
                WorldDeleteCleanup.LOG.warn("Could not read {}", snbt, e);
            }
            ftbUnknown = ftb == null;
        }
        return new WorldInfo(levelId, name, ftb, nameUnknown, ftbUnknown, isLink(worldDir));
    }

    /** The LevelName in a level.dat, or null if it can't be read. */
    @Nullable
    private static String levelName(Path dat) {
        try {
            CompoundTag data = NbtIo.readCompressed(dat, NbtAccounter.unlimitedHeap()).getCompound("Data");
            return data.contains("LevelName", Tag.TAG_STRING) ? data.getString("LevelName") : null;
        } catch (Exception e) {
            WorldDeleteCleanup.LOG.warn("Could not read {}", dat, e);
            return null;
        }
    }

    /** True for symbolic links and Windows junctions. */
    private static boolean isLink(Path dir) {
        try {
            if (Files.isSymbolicLink(dir)) return true;
            Path parent = dir.toAbsolutePath().normalize().getParent();
            return parent != null && !dir.toRealPath().getParent().equals(parent.toRealPath());
        } catch (IOException | RuntimeException e) {
            return true;
        }
    }
}
