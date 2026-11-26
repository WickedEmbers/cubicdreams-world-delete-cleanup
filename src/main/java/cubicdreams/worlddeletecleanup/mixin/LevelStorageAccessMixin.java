package cubicdreams.worlddeletecleanup.mixin;

import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import cubicdreams.worlddeletecleanup.WorldDeleteCleanup;
import cubicdreams.worlddeletecleanup.WorldInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reads the world's names before Minecraft deletes it; reports it only if the delete finished without an error. */
@Mixin(LevelStorageSource.LevelStorageAccess.class)
public abstract class LevelStorageAccessMixin {
    @Unique private WorldInfo wdc$info;
    @Unique private Path wdc$dir;

    @Inject(method = "deleteLevel", at = @At("HEAD"))
    private void wdc$beforeDelete(CallbackInfo ci) {
        try {
            LevelStorageSource.LevelStorageAccess self = (LevelStorageSource.LevelStorageAccess) (Object) this;
            wdc$dir = self.getLevelPath(LevelResource.ROOT).toAbsolutePath().normalize();
            wdc$info = WorldInfo.read(wdc$dir);
        } catch (Throwable t) {
            wdc$info = null;
            WorldDeleteCleanup.LOG.error("Could not read world info before delete", t);
        }
    }

    // RETURN is not reached when deleteLevel throws, so a failed delete never triggers a cleanup.
    @Inject(method = "deleteLevel", at = @At("RETURN"))
    private void wdc$afterDelete(CallbackInfo ci) {
        if (wdc$info != null && wdc$dir != null && Files.notExists(wdc$dir)) WorldDeleteCleanup.worldDeleted(wdc$info);
    }
}
