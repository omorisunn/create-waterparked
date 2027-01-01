package net.omori_sunny.create_waterparked.client.creative;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen.ItemPickerMenu;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** A palette over the creative grid. No menu slots, registry entries or inventory packets are added. */
public final class CreativeVariantPopup {
    private static final int OUTLINE = 0xff34252a, BRASS = 0xffd69548, LIGHT = 0xffffdc88;
    private static final int BED = 0xff353642, SHADOW = 0xff23242e, EDGE = 0xff5b5660;
    private static final int HOVER = 0xff577c80, ACCENT = 0xffa3f6ec;

    private Map<ItemStack, List<ItemStack>> groups = Map.of();
    private Slot source;
    private ItemStack head;
    private VariantGrid grid;
    private Slot[] options;
    private long enteredAt;

    public void reset() {
        groups = Map.of();
        close();
    }

    public void close() {
        source = null;
        head = null;
        options = null;
        grid = null;
    }

    public List<ItemStack> compact(Collection<ItemStack> stacks) {
        close();
        var variants = CreativeVariants.compact(stacks);
        groups = variants.getGroups();
        return variants.getVisible();
    }

    public boolean covers(int x, int y) {
        return grid != null && source.getItem() == head && grid.covers(x, y);
    }

    @Nullable
    public Slot optionAt(int x, int y) {
        if (!covers(x, y)) return null;
        int i = grid.indexAt(x, y);
        return i < 0 ? null : options[i];
    }

    public int tooltipY(int original, int top) {
        // The vanilla tooltip extends 12 px above its origin. Reserve the full source slot.
        return grid == null ? original : top + grid.getSourceY() + 36;
    }

    private void update(@Nullable Slot slot, int x, int y, int top) {
        if (source != null && source.getItem() != head) close();
        if (covers(x, y)) return;
        List<ItemStack> variants = slot == null || slot.index >= 45 ? null : groups.get(slot.getItem());
        if (variants == null) {
            close();
            return;
        }
        if (source != slot) {
            close();
            source = slot;
            head = slot.getItem();
            enteredAt = Util.getMillis();
        }
        // A quick pass up the grid must not open a tray across the next row.
        if (grid != null || Util.getMillis() - enteredAt < 100) return;
        grid = new VariantGrid(slot.x - 1, slot.y - 1, top, variants.size());
        options = new Slot[variants.size()];
        for (int i = 0; i < options.length; i++) {
            options[i] = new Option(slot, grid.cellX(i) + 1, grid.cellY(i) + 1, variants.get(i));
        }
    }

    /** Called in the inventory-local pose, after slots and before the floating stack. */
    @Nullable
    public Slot render(GuiGraphics g, ItemPickerMenu menu, @Nullable Slot hovered, int x, int y, int top) {
        if (groups.isEmpty()) return hovered;
        if (!menu.getCarried().isEmpty()) close();
        else update(hovered, x, y, top);
        // Vanilla renders slot icons at z=250 (100 local + 150 item).
        // Keep every palette background pixel in front of the underlying 3D item.
        g.flush();
        g.pose().pushPose();
        g.pose().translate(0, 0, 284);
        for (int i = 0; i < 45; i++) {
            Slot slot = menu.getSlot(i);
            if (groups.containsKey(slot.getItem())) marker(g, slot.x + 13, slot.y + 13);
        }
        if (grid != null) {
            int left = grid.getX(), right = left + grid.getWidth();
            int up = grid.getY(), bottom = grid.getSourceY(), sx = grid.getSourceX();
            // Brass rim, inset cells and a continuous throat exactly one slot wide.
            g.fill(left, up + 1, right, bottom - 1, OUTLINE);
            g.fill(left + 1, up, right - 1, bottom, OUTLINE);
            g.fill(left + 1, up + 1, right - 1, bottom - 1, BRASS);
            g.fill(left + 2, up + 1, right - 2, up + 2, LIGHT);
            g.renderOutline(sx, bottom, 18, 18, BRASS);
            g.fill(sx + 1, bottom - 1, sx + 17, bottom + 1, LIGHT);
            int active = grid.indexAt(x, y);
            for (int i = 0; i < options.length; i++) {
                int cx = grid.cellX(i), cy = grid.cellY(i);
                boolean highlight = i == active || (active < 0 && i == 0 && grid.onSource(x, y));
                g.fill(cx, cy, cx + 18, cy + 18, highlight ? ACCENT : SHADOW);
                if (!highlight) g.fill(cx + 1, cy + 1, cx + 18, cy + 18, EDGE);
                g.fill(cx + 1, cy + 1, cx + 17, cy + 17, highlight ? HOVER : BED);
                g.renderItem(options[i].getItem(), cx + 1, cy + 1);
            }
        }
        g.pose().popPose();
        return covers(x, y) ? optionAt(x, y) : hovered;
    }

    private static void marker(GuiGraphics g, int x, int y) {
        g.fill(x - 2, y - 2, x + 3, y + 3, OUTLINE);
        g.fill(x - 1, y, x + 2, y + 1, LIGHT);
        g.fill(x, y - 1, x + 1, y + 2, LIGHT);
    }

    /** Vanilla creative click handling uses the source container and reads the selected stack. */
    private static final class Option extends Slot {
        private final ItemStack stack;

        Option(Slot source, int x, int y, ItemStack stack) {
            super(source.container, source.getContainerSlot(), x, y);
            this.index = source.index;
            this.stack = stack;
        }

        @Override public ItemStack getItem() { return stack; }
        @Override public boolean mayPlace(ItemStack other) { return false; }
        @Override public boolean mayPickup(Player player) {
            return stack.isItemEnabled(player.level().enabledFeatures()) && !stack.has(DataComponents.CREATIVE_SLOT_LOCK);
        }
    }
}
