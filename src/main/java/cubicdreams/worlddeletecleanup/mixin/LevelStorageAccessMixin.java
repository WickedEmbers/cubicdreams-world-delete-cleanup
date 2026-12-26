package cubicdreams.worlddeletecleanup.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import cubicdreams.worlddeletecleanup.Reroll;
import cubicdreams.worlddeletecleanup.WorldDeleteCleanup;
import cubicdreams.worlddeletecleanup.WorldInfo;
import org.spongepowered.asm.mixin.Mixin;

/** Reads the world's names and settings before Minecraft deletes it; reports it only if the delete finished without an error. */
@Mixin(LevelStorageSource.LevelStorageAccess.class)
public abstract class LevelStorageAccessMixin {
    @WrapMethod(method = "deleteLevel")
    private void wdc$aroundDelete(Operation<Void> delete) {
        Path dir = null;
        WorldInfo info = null;
        Reroll reroll = null;
        try {
            dir = ((LevelStorageSource.LevelStorageAccess) (Object) this).getLevelPath(LevelResource.ROOT).toAbsolutePath().normalize();
            // Only worlds in this game's own saves folder.
            if (dir.getParent().equals(Minecraft.getInstance().getLevelSource().getBaseDir().toAbsolutePath().normalize())) {
                info = WorldInfo.read(dir);
                reroll = Reroll.remember(dir);
            }
        } catch (Throwable t) {
            WorldDeleteCleanup.LOG.error("Could not read world info before delete", t);
        }
        boolean reported = false;
        try {
            delete.call(); // a failed delete throws, so it never triggers a cleanup
            if (info != null && Files.notExists(dir, LinkOption.NOFOLLOW_LINKS)) {
                WorldDeleteCleanup.worldDeleted(info, reroll);
                reported = true;
            }
        } finally {
            if (!reported && reroll != null) reroll.forget();
        }
    }
}
