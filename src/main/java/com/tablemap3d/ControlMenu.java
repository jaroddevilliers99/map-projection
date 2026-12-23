package com.tablemap3d;

import com.tablemap3d.core.Layout;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Sneak + right-click screen. A vanilla chest used as a control panel, so players need no mod:
 * row 1 is the scale slider, row 2 the start-height slider, row 3 fine steps and style.
 */
final class ControlMenu extends ChestMenu {
    private static final float[] ZOOMS = {0.25f, 0.5f, 1, 2, 3, 4, 6, 8, 16};
    private static final int[] HEIGHTS = {-64, -16, 32, 56, 64, 80, 128, 192, 256};
    private static final int[] STEPS = {-16, -4, -1};

    private final ServerPlayer owner;
    private final ItemFrame frame;
    private final SimpleContainer panel;
    private float zoom;
    private int baseY;
    private boolean hologram;

    static void open(ServerPlayer player, ItemFrame frame) {
        player.openMenu(new SimpleMenuProvider(
                (id, inventory, p) -> new ControlMenu(id, inventory, new SimpleContainer(27), player, frame),
                Component.literal("3D Map Table")));
    }

    private ControlMenu(int id, Inventory inventory, SimpleContainer panel, ServerPlayer owner, ItemFrame frame) {
        super(MenuType.GENERIC_9x3, id, inventory, panel, 3);
        this.owner = owner;
        this.frame = frame;
        this.panel = panel;
        CompoundTag s = Tables.current(frame);
        zoom = s.getFloat("zoom");
        baseY = s.getInt("baseY");
        hologram = s.getBoolean("holo");
        draw();
    }

    private void draw() {
        for (int i = 0; i < 9; i++) {
            put(i, Math.abs(ZOOMS[i] - zoom) < 0.01 ? Items.LIME_STAINED_GLASS_PANE
                    : ZOOMS[i] < zoom ? Items.LIGHT_BLUE_STAINED_GLASS_PANE : Items.GRAY_STAINED_GLASS_PANE,
                    "Scale " + ZOOMS[i] + "x");
            boolean below = HEIGHTS[i] <= baseY;
            put(9 + i, HEIGHTS[i] == baseY ? Items.LIME_STAINED_GLASS_PANE
                    : below ? Items.ORANGE_STAINED_GLASS_PANE : Items.GRAY_STAINED_GLASS_PANE,
                    "Start height Y " + HEIGHTS[i]);
        }
        for (int i = 0; i < 3; i++) {
            put(18 + i, Items.RED_CONCRETE, "Start height " + STEPS[i]);
            put(26 - i, Items.GREEN_CONCRETE, "Start height +" + -STEPS[i]);
        }
        put(21, Items.LEATHER_BOOTS, "Start at my feet (Y " + owner.getBlockY() + ")");
        put(22, Items.FILLED_MAP, "Scale " + zoom + "x, start Y " + baseY);
        put(23, hologram ? Items.SEA_LANTERN : Items.GRASS_BLOCK,
                hologram ? "Style: Hologram" : "Style: Full colour");
        broadcastChanges();
    }

    private void put(int slot, Item item, String name) {
        ItemStack stack = new ItemStack(item);
        stack.setHoverName(Component.literal(name).withStyle(style -> style.withItalic(false).withColor(ChatFormatting.WHITE)));
        stack.hideTooltipPart(ItemStack.TooltipPart.ADDITIONAL);
        panel.setItem(slot, stack);
    }

    /** Nothing can be taken or moved; a click only presses the button. */
    @Override
    public void clicked(int slot, int button, ClickType type, Player player) {
        if (type == ClickType.PICKUP && slot >= 0 && slot < 27) press(slot);
        sendAllDataToRemote();
    }

    private void press(int slot) {
        if (slot < 9) zoom = ZOOMS[slot];
        else if (slot < 18) baseY = HEIGHTS[slot - 9];
        else if (slot < 21) baseY += STEPS[slot - 18];
        else if (slot == 21) baseY = owner.getBlockY();
        else if (slot == 23) hologram = !hologram;
        else if (slot > 23) baseY -= STEPS[26 - slot];
        baseY = Math.max(-64, Math.min(319, baseY));
        zoom = (float) Math.max(Layout.MIN_ZOOM, Math.min(Layout.MAX_ZOOM, zoom));
        if (Tables.apply(owner, frame, zoom, baseY, hologram)) draw();
        else owner.closeContainer();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return frame.isAlive() && player.distanceToSqr(frame) <= 100;
    }
}
