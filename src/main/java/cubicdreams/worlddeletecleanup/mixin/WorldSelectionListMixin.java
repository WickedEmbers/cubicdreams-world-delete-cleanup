package cubicdreams.worlddeletecleanup.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import cubicdreams.worlddeletecleanup.WorldDeleteCleanup;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * An empty world list opens "Create New World" by itself, which first loads every data pack (half a minute in a large pack).
 * Right after deleting the last world that would come before the cleanup, so it is left out then.
 */
@Mixin(WorldSelectionList.class)
public abstract class WorldSelectionListMixin {
    @WrapOperation(method = "loadLevels", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/worldselection/CreateWorldScreen;openFresh(Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/gui/screens/Screen;)V"))
    private void wdc$cleanupFirst(Minecraft mc, Screen parent, Operation<Void> openFresh) {
        if (!WorldDeleteCleanup.isCleanupPending()) openFresh.call(mc, parent);
    }
}
