package dev.inky.client.module.modules.player;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.BlockBreakEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

public class AutoTool extends Module {

    public final BooleanSetting antiBreak = register(
        new BooleanSetting("Anti Break", "Do not switch to a tool about to break", true)
    );
    public final NumberSetting<Integer> minDurability = register(
        new NumberSetting<>("Min Durability", "Skip tools with fewer uses left than this", 5, 1, 100)
    );

    public AutoTool() {
        super("AutoTool", "Equips the best tool for the block being mined", Category.PLAYER);
    }

    public void onEvent(BlockBreakEvent event) {
        if (mc.player == null || mc.level == null) return;
        BlockState state = mc.level.getBlockState(event.getPos());
        int bestSlot = findBestTool(state);
        if (bestSlot != -1) InventoryUtil.switchToSlot(bestSlot);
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
