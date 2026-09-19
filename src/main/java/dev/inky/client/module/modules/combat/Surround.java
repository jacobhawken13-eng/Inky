package dev.inky.client.module.modules.combat;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.BlockUtil;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * Places blocks around your feet so crystals cannot be placed next to you.
 *
 * <p>Options borrowed from Meteor's Surround: centre on the block first so the four spots are
 * really around you, a second layer at head height, several blocks per tick, place a support
 * block when a spot has nothing to attach to, and turn off when you move up or down.
 */
public class Surround extends Module {

    public enum Center { NEVER, ON_ENABLE, ALWAYS }

    public final BooleanSetting disableOnDone = register(
        new BooleanSetting("Disable When Done", "Turn off once surrounded", false));
    public final BooleanSetting disableOnYChange = register(
        new BooleanSetting("Disable On Y Change", "Turn off when you jump, fall or climb", true));
    public final EnumSetting<Center> center = register(new EnumSetting<>("Center",
        "Move to the middle of your block so the surround fits", Center.ON_ENABLE));
    public final BooleanSetting onlyOnGround = register(
        new BooleanSetting("Only On Ground", "Only place while standing on something", true));
    public final BooleanSetting doubleHeight = register(
        new BooleanSetting("Double Height", "Also place a layer at head height", false));
    public final BooleanSetting support = register(
        new BooleanSetting("Support Blocks", "Place a block underneath a spot that has nothing to attach to", true));
    public final NumberSetting<Integer> blocksPerTick = register(
        new NumberSetting<>("Blocks Per Tick", "Most blocks placed in one tick", 4, 1, 8));

    private int startY;

    public Surround() {
        super("Surround", "Blocks off the positions around your feet", Category.COMBAT);
    }

    @Override
    protected void onEnable() {
        if (mc.player == null) return;
        startY = mc.player.blockPosition().getY();
        if (center.getValue() != Center.NEVER) centre();
    }

    private void centre() {
        BlockPos feet = mc.player.blockPosition();
        double x = feet.getX() + 0.5, z = feet.getZ() + 0.5;
        // A small step inside the block, the same as walking there.
        if (Math.abs(mc.player.getX() - x) > 0.05 || Math.abs(mc.player.getZ() - z) > 0.05) {
            mc.player.setPos(x, mc.player.getY(), z);
            mc.player.setDeltaMovement(0, mc.player.getDeltaMovement().y, 0);
        }
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (disableOnYChange.get() && mc.player.blockPosition().getY() != startY) { disable(); return; }
        if (onlyOnGround.get() && !mc.player.onGround()) return;

        int slot = findBlock();
        if (slot == -1) return;

        if (center.getValue() == Center.ALWAYS) centre();

        BlockPos feet = mc.player.blockPosition();
        List<BlockPos> targets = new ArrayList<>();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            targets.add(feet.relative(d));
            if (doubleHeight.get()) targets.add(feet.relative(d).above());
        }

        int prevSlot = mc.player.getInventory().getSelectedSlot();
        boolean switched = false;
        int placed = 0;
        boolean missing = false;

        for (BlockPos target : targets) {
            if (!BlockUtil.isAir(target)) continue;
            missing = true;
            if (placed >= blocksPerTick.asInt()) break;

            BlockPos place = target;
            Direction side = BlockUtil.findPlaceSide(target);
            if (side == null && support.get() && BlockUtil.isAir(target.below())) {
                place = target.below();
                side = BlockUtil.findPlaceSide(place);
            }
            if (side == null) continue;

            if (!switched) { InventoryUtil.switchToSlot(slot); switched = true; }
            // Looking at the face it clicks, and only once the server has that look: one block a
            // tick, as each placement needs its own look.
            if (BlockUtil.placeLegit(place, 85)) placed++;
            break;
        }

        if (switched) InventoryUtil.switchToSlot(prevSlot);
        if (!missing && disableOnDone.get()) disable();
    }

    private int findBlock() {
        var inv = mc.player.getInventory();
        for (var item : List.of(Items.OBSIDIAN, Items.CRYING_OBSIDIAN, Items.NETHERITE_BLOCK, Items.ENDER_CHEST)) {
            for (int i = 0; i < 9; i++) if (inv.getItem(i).is(item)) return i;
        }
        return -1;
    }
}
