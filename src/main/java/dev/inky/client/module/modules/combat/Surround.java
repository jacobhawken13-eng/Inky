package dev.inky.client.module.modules.combat;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.BlockUtil;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Items;

/** Places blocks around your feet so crystals cannot be placed next to you. */
public class Surround extends Module {

    public final BooleanSetting disableOnDone = register(
        new BooleanSetting("Disable When Done", "Turn off once surrounded", true));

    public Surround() {
        super("Surround", "Blocks off the positions around your feet", Category.COMBAT);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;

        int slot = findObsidian();
        if (slot == -1) return;

        BlockPos feet = mc.player.blockPosition();
        boolean placedAny = false;
        int prevSlot = mc.player.getInventory().getSelectedSlot();
        boolean switched = false;

        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos target = feet.relative(d);
            if (!BlockUtil.isAir(target)) continue;
            Direction side = BlockUtil.findPlaceSide(target);
            if (side == null) continue;

            if (!switched) { InventoryUtil.switchToSlot(slot); switched = true; }
            BlockUtil.placeAgainst(target, side);
            placedAny = true;
        }

        if (switched) InventoryUtil.switchToSlot(prevSlot);
        if (!placedAny && disableOnDone.get()) disable();
    }

    private int findObsidian() {
        var inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) {
            var stack = inv.getItem(i);
            if (stack.is(Items.OBSIDIAN) || (stack.getItem() instanceof BlockItem && stack.is(Items.ENDER_CHEST))) return i;
        }
        return -1;
    }
}
