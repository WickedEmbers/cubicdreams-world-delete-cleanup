package cubicdreams.worlddeletecleanup.mixin;

import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The folder a new world gets. */
@Mixin(WorldCreationUiState.class)
public interface WorldCreationUiStateAccessor {
    @Accessor("targetFolder")
    void wdc$setTargetFolder(String folder);
}
