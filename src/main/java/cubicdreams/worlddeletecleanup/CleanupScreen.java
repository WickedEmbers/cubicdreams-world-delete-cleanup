package cubicdreams.worlddeletecleanup;

import java.nio.file.Path;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Top: what the world just deleted left behind (ticked). Below: older leftovers and joined servers (never ticked).
 * Opened after a delete, or from Mods > World Delete Cleanup > Config with only the second part.
 */
public final class CleanupScreen extends Screen {
    private static final String P = WorldDeleteCleanup.MOD_ID + ".";
    private final Screen parent;
    @Nullable private Leftovers found;
    @Nullable private Reroll reroll;
    @Nullable private Checkbox rerollBox;
    private Button cleanButton;
    private Button keepButton;
    private final boolean afterDelete;
    private final List<Row> rows = new ArrayList<>();
    private final Map<String, Leftovers.Item> tickedBefore = new HashMap<>();
    private final Map<String, Leftovers.Item> untickedBefore = new HashMap<>();
    private boolean notClean;
    private ItemList list;

    /** @param reroll makes the deleted world again, or null if that isn't offered */
    public CleanupScreen(Screen parent, @Nullable Leftovers found, @Nullable Reroll reroll) {
        super(Component.translatable(P + "title"));
        this.parent = parent;
        this.found = found;
        this.reroll = reroll;
        this.afterDelete = found != null;
    }

    @Override
    protected void init() {
        boolean inWorld = minecraft.level != null;
        if (!inWorld && found == null) {
            try { found = Leftovers.scan(null); } catch (Throwable t) { WorldDeleteCleanup.LOG.error("Leftover scan failed", t); found = new Leftovers(null, List.of(), List.of()); }
        }
        list = new ItemList(minecraft, width, height - (reroll != null ? 100 : 76), 40, 20);
        if (inWorld) {
            list.add(new TextRow(Component.translatable(P + "in_world"), 0xFFFF80));
        } else {
            buildRows();
        }
        addRenderableWidget(list);

        int y = height - 28;
        if (inWorld) {
            addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(width / 2 - 75, y, 150, 20).build());
        } else {
            if (reroll != null) {
                rerollBox = Checkbox.builder(Component.translatable(P + "reroll"), font)
                        .selected(rerollBox != null && rerollBox.selected())
                        .tooltip(Tooltip.create(Component.translatable(P + "reroll.tip")))
                        .onValueChange((box, on) -> nameButtons()).build();
                rerollBox.setPosition((width - rerollBox.getWidth()) / 2, height - 52);
                addRenderableWidget(rerollBox);
            }
            cleanButton = addRenderableWidget(Button.builder(CommonComponents.EMPTY, b -> clean()).bounds(width / 2 - 155, y, 150, 20).build());
            keepButton = addRenderableWidget(Button.builder(CommonComponents.EMPTY, b -> leave()).bounds(width / 2 + 5, y, 150, 20).build());
            nameButtons();
        }
    }

    private boolean rerolls() { return reroll != null && rerollBox != null && rerollBox.selected(); }

    /** The buttons say when they also make the world again. */
    private void nameButtons() {
        cleanButton.setMessage(Component.translatable(rerolls() ? P + "clean.reroll" : P + "clean"));
        keepButton.setMessage(Component.translatable(rerolls() ? P + "keep.reroll" : afterDelete ? P + "keep" : P + "close"));
    }

    private void leave() {
        if (rerolls()) {
            Reroll r = reroll;
            reroll = null; // it cleans up after itself
            r.run(minecraft, parent);
        } else {
            onClose();
        }
    }

    private void buildRows() {
        rememberTicks();
        rows.clear();
        if (afterDelete) {
            String name = found.deleted().displayName() != null ? found.deleted().displayName() : found.deleted().levelId();
            list.add(new TextRow(Component.translatable(P + "section.deleted", name), 0xFFFFFF));
            for (Leftovers.Item i : found.forDeleted()) list.add(row(i));
            if (found.forDeleted().isEmpty()) list.add(new TextRow(Component.translatable(P + "none"), 0xA0A0A0));
        }
        list.add(new TextRow(Component.translatable(P + "section.other"), 0xFFFFFF));
        list.add(new TextRow(Component.translatable(P + "section.other.hint"), 0xA0A0A0));
        list.add(new TextRow(Component.translatable(P + "section.other.hint2"), 0xA0A0A0));
        if (found.orphans().isEmpty()) list.add(new TextRow(Component.translatable(P + "none"), 0xA0A0A0));
        for (Leftovers.Item i : found.orphans()) list.add(row(i));
    }

    /** The list is built again when the window changes size or after a cleanup. What the player ticked or unticked has to stay. */
    private void rememberTicks() {
        for (Row r : rows) {
            tickedBefore.remove(r.item.id());
            untickedBefore.remove(r.item.id());
            (r.box.selected() ? tickedBefore : untickedBefore).put(r.item.id(), r.item);
        }
    }

    private boolean ticked(Leftovers.Item item) {
        if (untickedBefore.containsKey(item.id())) return false;
        Leftovers.Item before = tickedBefore.get(item.id());
        return before != null && before.sameWarning(item) || item.defaultOn(); // a new warning takes the tick away
    }

    private Row row(Leftovers.Item item) {
        MutableComponent label = Component.translatable(P + "item." + item.key(), item.arg())
                .append(Component.literal("  " + Leftovers.human(item.bytes())).withStyle(ChatFormatting.GRAY));
        if (item.sharedWith() != null) label.append(Component.translatable(P + "shared", item.sharedWith()).withStyle(ChatFormatting.GOLD));
        else if (item.note() != null) label.append(Component.translatable(P + "note." + item.note()).withStyle(ChatFormatting.GOLD));
        String when = item.newestMillis() > 0 ? DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(item.newestMillis())) : "?";
        String paths = item.paths().size() <= 4
                ? item.paths().stream().map(p -> shown(p)).collect(Collectors.joining("\n"))
                : item.paths().size() + " files in " + item.root();
        Tooltip tip = Tooltip.create(Component.literal(paths + "\n").append(Component.translatable(P + "last_used", when)));
        Checkbox box = Checkbox.builder(label, font).selected(ticked(item)).tooltip(tip).maxWidth(list.getRowWidth()).build();
        Row r = new Row(item, box);
        rows.add(r);
        return r;
    }

    /** The path inside the game folder, or the full path if it lies elsewhere (also on another drive). */
    private String shown(Path p) {
        Path game = minecraft.gameDirectory.toPath().toAbsolutePath().normalize();
        return (p.startsWith(game) ? game.relativize(p) : p).toString();
    }

    private void clean() {
        List<Leftovers.Item> chosen = rows.stream().filter(r -> r.box.selected()).map(r -> r.item).toList();
        if (!chosen.isEmpty()) {
            long bytes = chosen.stream().mapToLong(Leftovers.Item::bytes).sum();
            boolean clean = false;
            try {
                Leftovers.Result result = Leftovers.clean(found.deleted(), chosen);
                clean = result.clean();
                found = result.now();
            } catch (Throwable t) {
                WorldDeleteCleanup.LOG.error("The cleanup failed", t);
            }
            if (!clean) { // stay here with what is left: a new world only starts after a finished cleanup
                notClean = true;
                rebuildWidgets();
                return;
            }
            SystemToast.add(minecraft.getToasts(), SystemToast.SystemToastId.PERIODIC_NOTIFICATION, Component.translatable(P + "title"),
                    Component.translatable(P + "done", chosen.size(), Leftovers.human(bytes)));
        }
        leave();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawCenteredString(font, title, width / 2, 12, 0xFFFFFF);
        if (notClean) g.drawCenteredString(font, Component.translatable(rerolls() ? P + "not_clean.reroll" : P + "not_clean"), width / 2, 24, 0xFF8080);
        else g.drawCenteredString(font, Component.translatable(afterDelete ? P + "subtitle.deleted" : P + "subtitle.list"), width / 2, 24, 0xA0A0A0);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    /** Also reached when something else replaces this screen. */
    @Override
    public void removed() {
        if (reroll != null) reroll.forget();
        reroll = null;
    }

    // ---------- list ----------

    private static final class ItemList extends ContainerObjectSelectionList<ListEntry> {
        ItemList(Minecraft mc, int width, int height, int y, int itemHeight) { super(mc, width, height, y, itemHeight); }
        void add(ListEntry e) { addEntry(e); }
        @Override public int getRowWidth() { return Math.min(width - 40, 420); }
        @Override protected int getScrollbarPosition() { return width / 2 + getRowWidth() / 2 + 6; }
    }

    private abstract static class ListEntry extends ContainerObjectSelectionList.Entry<ListEntry> {}

    private final class TextRow extends ListEntry {
        private final Component text;
        private final int colour;
        TextRow(Component text, int colour) { this.text = text; this.colour = colour; }
        @Override public void render(GuiGraphics g, int index, int top, int left, int w, int h, int mx, int my, boolean hover, float pt) {
            g.drawString(font, text, left, top + 6, colour);
        }
        @Override public List<? extends GuiEventListener> children() { return List.of(); }
        @Override public List<? extends NarratableEntry> narratables() { return List.of(); }
    }

    private final class Row extends ListEntry {
        final Leftovers.Item item;
        final Checkbox box;
        Row(Leftovers.Item item, Checkbox box) { this.item = item; this.box = box; }
        @Override public void render(GuiGraphics g, int index, int top, int left, int w, int h, int mx, int my, boolean hover, float pt) {
            box.setPosition(left + 8, top);
            box.render(g, mx, my, pt);
        }
        @Override public List<? extends GuiEventListener> children() { return List.of(box); }
        @Override public List<? extends NarratableEntry> narratables() { return List.of(box); }
    }
}
