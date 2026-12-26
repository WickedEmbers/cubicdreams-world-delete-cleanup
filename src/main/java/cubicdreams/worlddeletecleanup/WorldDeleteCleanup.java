package cubicdreams.worlddeletecleanup;

import com.mojang.logging.LogUtils;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/** Client-only. After Minecraft deletes a world, offers to remove what other mods kept for it elsewhere, and to make it again with a new seed. */
@Mod(value = WorldDeleteCleanup.MOD_ID, dist = Dist.CLIENT)
public final class WorldDeleteCleanup {
    public static final String MOD_ID = "cubicdreams_world_delete_cleanup";
    public static final Logger LOG = LogUtils.getLogger();

    private static volatile WorldInfo pending;
    private static volatile Reroll pendingReroll;
    private static int waited;

    public WorldDeleteCleanup(ModContainer container) {
        // Mods list > World Delete Cleanup > Config: the leftovers list without deleting a world.
        container.registerExtensionPoint(IConfigScreenFactory.class, (c, parent) -> new CleanupScreen(parent, null, null));
        NeoForge.EVENT_BUS.addListener(WorldDeleteCleanup::onClientTick);
    }

    /** Called by the mixin once Minecraft's own delete has finished without an error. */
    public static void worldDeleted(WorldInfo deleted, @Nullable Reroll reroll) {
        Reroll unused = pendingReroll;
        if (unused != null) unused.forget();
        pendingReroll = reroll;
        pending = deleted;
        waited = 0;
    }

    /** True from a finished delete until the cleanup screen opens. */
    public static boolean isCleanupPending() { return pending != null; }

    private static void onClientTick(ClientTickEvent.Post event) {
        WorldInfo deleted = pending;
        if (deleted == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) { // a world is open, so this isn't the moment
            pending = null;
            if (pendingReroll != null) pendingReroll.forget();
            pendingReroll = null;
            return;
        }
        Screen screen = mc.screen;
        if (screen instanceof CleanupScreen) return; // one at a time: this one waits until the player is done with the other
        waited++;
        // Wait until the world list (or title screen) is back, so our screen isn't replaced straight away.
        boolean ready = screen instanceof SelectWorldScreen || screen instanceof TitleScreen
                || (waited > 40 && screen != null && !(screen instanceof ProgressScreen) && !(screen instanceof ConfirmScreen));
        if (!ready) return;
        pending = null;
        Reroll reroll = pendingReroll;
        pendingReroll = null;
        Leftovers found;
        try {
            found = Leftovers.scan(deleted);
        } catch (Throwable t) {
            LOG.error("Could not look for leftovers of world '{}'", deleted.levelId(), t);
            found = new Leftovers(deleted, List.of(), List.of()); // nothing to remove, but the world can still be made again
        }
        if (found.forDeleted().isEmpty()) LOG.info("World '{}' deleted; nothing left behind by it.", deleted.levelId());
        if (found.forDeleted().isEmpty() && reroll == null) return;
        mc.setScreen(new CleanupScreen(screen, found, reroll));
    }
}
