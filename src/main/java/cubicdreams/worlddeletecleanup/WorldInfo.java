package cubicdreams.worlddeletecleanup;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

/**
 * What other mods use to name a world's files.
 * @param levelId     folder name in saves/ (JEI, Simple Backups, vanilla backups, JourneyMap)
 * @param displayName name shown in the world list (Extreme Sound Muffler), null if level.dat can't be read
 * @param ftbId       FTB Teams manager id from ftbteams/ftbteams.snbt (FTB Chunks map folder), null if none
 */
public record WorldInfo(String levelId, @Nullable String displayName, @Nullable String ftbId) {
    private static final Pattern FTB_ID = Pattern.compile("(?m)^\\s*id:\\s*\"([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})\"");

    public static WorldInfo read(Path worldDir) {
        String levelId = worldDir.getFileName().toString();
        String name = null;
        try {
            name = NbtIo.readCompressed(worldDir.resolve("level.dat"), NbtAccounter.unlimitedHeap()).getCompound("Data").getString("LevelName");
            if (name.isBlank()) name = null;
        } catch (Exception e) {
            WorldDeleteCleanup.LOG.debug("No readable level.dat in {}", worldDir);
        }
        String ftb = null;
        Path snbt = worldDir.resolve("ftbteams").resolve("ftbteams.snbt");
        try {
            if (Files.isRegularFile(snbt)) {
                Matcher m = FTB_ID.matcher(Files.readString(snbt, StandardCharsets.UTF_8));
                if (m.find()) ftb = m.group(1).toLowerCase();
            }
        } catch (Exception e) {
            WorldDeleteCleanup.LOG.debug("Could not read {}", snbt);
        }
        return new WorldInfo(levelId, name, ftb);
    }
}
