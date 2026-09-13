package dev.inky.client.module.modules.movement;

import dev.inky.client.core.RotationManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.BlockUtil;
import dev.inky.client.util.InventoryUtil;
import dev.inky.client.util.RotationUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/**
 * Places blocks beneath you so you can bridge and tower.
 *
 * <p>It finds a real supporting face, silently rotates to that exact hit point and places
 * against it with the matching hit result, which is the same packet a hand placement produces.
 */
public class Scaffold extends Module {

    public final BooleanSetting tower  = register(new BooleanSetting("Tower", "Place while ascending", true));
    public final BooleanSetting bridge = register(new BooleanSetting("Bridge", "Extend in your movement direction", true));
    public final BooleanSetting rotate = register(new BooleanSetting("Rotate", "Silently look at the placement", true));
    public final BooleanSetting noSprint = register(new BooleanSetting("No Sprint", "Stop sprinting so you do not overrun", true));

    public Scaffold() {
        super("Scaffold", "Automatically places blocks beneath your feet", Category.MOVEMENT);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (noSprint.get() && mc.player.isSprinting()) mc.player.setSprinting(false);

        BlockPos target = findTarget();
        if (target == null) return;

        Direction side = BlockUtil.findPlaceSide(target);
        if (side == null) return;

        int slot = BlockUtil.findPlaceableBlock();
        if (slot == -1) return;

        int prevSlot = mc.player.getInventory().getSelectedSlot();
        InventoryUtil.switchToSlot(slot);

        if (rotate.get()) {
            Vec3 hit = BlockUtil.faceCenter(target, side);
            float[] rots = RotationUtil.getRotations(mc.player.getEyePosition(), hit);
            RotationManager.INSTANCE.face(rots[0], rots[1]);
        }

        BlockUtil.placeAgainst(target, side);
        InventoryUtil.switchToSlot(prevSlot);
    }

    /** The block to fill this tick: under the feet, or one step along in the direction of travel. */
    private BlockPos findTarget() {
        if (!tower.get() && mc.player.getDeltaMovement().y > 0.1) return null;

        BlockPos below = mc.player.blockPosition().below();
        if (BlockUtil.isAir(below)) return below;

        if (bridge.get()) {
            Vec3 vel = mc.player.getDeltaMovement();
            if (Math.abs(vel.x) > 0.05 || Math.abs(vel.z) > 0.05) {
                // Extend along actual movement, not facing. Deriving this from yaw meant walking
                // backwards bridged in front of you instead of behind.
                Direction facing = Math.abs(vel.x) > Math.abs(vel.z)
                        ? (vel.x > 0 ? Direction.EAST : Direction.WEST)
                        : (vel.z > 0 ? Direction.SOUTH : Direction.NORTH);
                BlockPos ahead = below.relative(facing);
                if (BlockUtil.isAir(ahead)) return ahead;
            }
        }
        return null;
    }
}
