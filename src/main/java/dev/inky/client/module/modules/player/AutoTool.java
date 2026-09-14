package dev.inky.client.module.modules.player;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.BlockBreakEvent;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/** Equips the best hotbar tool for the block you start mining, and switches back when you stop. */
public class AutoTool extends Module {

    public final BooleanSetting antiBreak = register(
        new BooleanSetting("Anti Break", "Do not switch to a tool about to break", true));
    public final NumberSetting<Integer> minDurability = register(
        new NumberSetting<>("Min Durability", "Skip tools with fewer uses left than this", 5, 1, 100));
    public final BooleanSetting switchBack = register(new BooleanSetting("Switch Back",
        "Return to the slot you had once you stop mining", true));
    public final NumberSetting<Integer> switchBackDelay = register(new NumberSetting<>("Switch Back Delay",
        "Ticks after mining stops before switching back", 5, 0, 40));

    /** Slot to return to, or -1 when nothing needs switching back. */
    private int previousSlot = -1;
    private int idleTicks;

    public AutoTool() {
        super("AutoTool", "Equips the best tool for the block being mined", Category.PLAYER);
        switchBackDelay.visibleWhen(switchBack::get);
    }

    @Override protected void onDisable() { previousSlot = -1; }
    @Override public void onWorldChanged() { previousSlot = -1; }

    public void onEvent(BlockBreakEvent event) {
        if (mc.player == null || mc.level == null) return;
        BlockState state = mc.level.getBlockState(event.getPos());
        int bestSlot = findBestTool(state);
        int current = mc.player.getInventory().getSelectedSlot();
        idleTicks = 0;
        if (bestSlot == -1 || bestSlot == current) return;
        if (switchBack.get() && previousSlot == -1) previousSlot = current;
        InventoryUtil.switchToSlot(bestSlot);
    }

    public void onEvent(TickEvent event) {
        if (previousSlot < 0 || mc.player == null || mc.gameMode == null) return;
        if (!switchBack.get()) { previousSlot = -1; return; }
        if (mc.gameMode.isDestroying()) { idleTicks = 0; return; }
        if (++idleTicks > switchBackDelay.asInt()) {
            InventoryUtil.switchToSlot(previousSlot);
            previousSlot = -1;
        }
    }

    private int findBestTool(BlockState state) {
        int   bestSlot = -1;
        float bestSpd  = 1.0f; // ignore the empty hand; only switch if a tool actually beats it
        var inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty()) continue;
            if (antiBreak.get() && isAboutToBreak(stack)) continue;
            float speed = stack.getDestroySpeed(state);
            if (speed > bestSpd) {
                bestSpd  = speed;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    private boolean isAboutToBreak(ItemStack stack) {
        if (!stack.isDamageableItem()) return false;
        int remaining = stack.getMaxDamage() - stack.getDamageValue();
        return remaining <= minDurability.asInt();
    }
}
