package dev.inky.client.util;

import net.minecraft.client.Minecraft;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public final class InventoryUtil {

    private static final Minecraft mc = Minecraft.getInstance();

    private InventoryUtil() {}

    /** Hotbar slot (0-8) holding the highest-attack-damage weapon, or -1 if nothing beats a fist. */
    public static int findBestWeapon() {
        if (mc.player == null) return -1;
        var inv = mc.player.getInventory();
        int    best    = -1;
        double bestDmg = 1.0;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty()) continue;
            double dmg = CombatUtil.getAttackDamage(stack);
            if (dmg > bestDmg) {
                bestDmg = dmg;
                best    = i;
            }
        }
        return best;
    }

    /** Hotbar or main-inventory slot (0-35) containing {@code item}, or -1. */
    public static int findItem(Item item) {
        if (mc.player == null) return -1;
        var inv = mc.player.getInventory();
        for (int i = 0; i < 36; i++) {
            if (inv.getItem(i).is(item)) return i;
        }
        return -1;
    }

    /** Hotbar-only search (0-8), for modules that must not pull from the main inventory. */
    public static int findItemHotbar(Item item) {
        if (mc.player == null) return -1;
        var inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) {
            if (inv.getItem(i).is(item)) return i;
        }
        return -1;
    }

    /**
     * Selects a hotbar slot.
     *
     * <p>Returns early when the slot is already selected. Modules that switch, act and switch
     * back run every tick, and without this guard that was two redundant packets per tick each,
     * forever.
     */
    public static void switchToSlot(int slot) {
        if (mc.player == null || slot < 0 || slot > 8) return;
        if (mc.player.getInventory().getSelectedSlot() == slot) return;
        mc.player.getInventory().setSelectedSlot(slot);
        // Through the game mode, which remembers what the server has: sending the packet here as
        // well made the game send it again before the next click, a repeat anti-cheats flag.
        if (mc.gameMode != null) ((dev.inky.client.mixin.MultiPlayerGameModeInvoker) mc.gameMode).inky$ensureHasSentCarriedItem();
    }

    /**
     * Swaps the given screen-handler slot with the off-hand.
     *
     * <p>All of these go through {@code gameMode.handleContainerInput}, which applies the change
     * to the client menu as well as sending it. The previous implementation hand-built and sent
     * raw click packets, so the client menu never saw the change and the server resynced it back
     * on the next revision mismatch.
     */
    public static void swapToOffHand(int screenSlot) {
        click(screenSlot, 40, ContainerInput.SWAP);
    }

    /** Swaps a slot of the open menu with a hotbar slot (0-8), as pressing a number over it does. */
    public static void swapWithHotbar(int screenSlot, int hotbar) {
        click(screenSlot, hotbar, ContainerInput.SWAP);
    }

    /** Shift-click, moving a stack between the container and the player inventory. */
    public static void quickMove(int screenSlot) {
        click(screenSlot, 0, ContainerInput.QUICK_MOVE);
    }

    /** Plain left-click on a slot. */
    public static void clickSlot(int screenSlot) {
        click(screenSlot, 0, ContainerInput.PICKUP);
    }

    /** Throws one item from a slot on the floor, as the drop key does. */
    public static void dropOne(int screenSlot) {
        click(screenSlot, 0, ContainerInput.THROW);
    }

    /** Throws a whole stack on the floor, as the drop key does with control held. */
    public static void dropSlot(int screenSlot) {
        click(screenSlot, 1, ContainerInput.THROW);
    }

    private static void click(int screenSlot, int button, ContainerInput input) {
        if (mc.player == null || mc.gameMode == null) return;
        var menu = mc.player.containerMenu;
        if (menu == null || screenSlot < 0 || screenSlot >= menu.slots.size()) return;
        mc.gameMode.handleContainerInput(menu.containerId, screenSlot, button, input, mc.player);
    }

    /**
     * Maps a player-inventory slot (0-35) to its index in the player inventory menu.
     *
     * <p>Layout: 0 crafting result, 1-4 crafting grid, 5-8 armour, 9-35 main inventory,
     * 36-44 hotbar, 45 off-hand.
     */
    public static int toScreenSlot(int invSlot) {
        if (invSlot < 9) return invSlot + 36; // hotbar 0-8 maps to 36-44
        return invSlot;                       // main inventory 9-35 maps straight through
    }
}
