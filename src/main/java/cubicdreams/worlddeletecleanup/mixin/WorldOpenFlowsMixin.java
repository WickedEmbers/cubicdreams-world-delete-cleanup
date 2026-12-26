package cubicdreams.worlddeletecleanup.mixin;

import com.mojang.serialization.Lifecycle;
import cubicdreams.worlddeletecleanup.Reroll;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Skips the "experimental settings" question for a re-roll: the deleted world had the same settings. */
@Mixin(WorldOpenFlows.class)
public abstract class WorldOpenFlowsMixin {
    @Inject(method = "confirmWorldCreation", at = @At("HEAD"), cancellable = true)
    private static void wdc$noQuestion(Minecraft mc, CreateWorldScreen screen, Lifecycle lifecycle, Runnable create, boolean skip, CallbackInfo ci) {
        if (Reroll.isCreating()) {
            ci.cancel();
            create.run();
        }
    }
}
