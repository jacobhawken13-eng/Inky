package dev.inky.client.module.modules.movement;

import dev.inky.client.core.RotationManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.BlockUtil;
import dev.inky.client.util.InventoryUtil;
import dev.inky.client.util.RotationUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Places blocks beneath you so you can bridge and tower.
 *
 * <p>It finds a real supporting face, silently rotates to that exact hit point and places
 * against it with the matching hit result, which is the same packet a hand placement produces.
 *
 * <p>From Meteor's Scaffold: several blocks per tick, placing ahead of you, only using full solid
 * blocks (no sand, gravel, chests or torches), fast tower, and switching back to your slot.
 */
public class Scaffold extends Module {

    public static Scaffold INSTANCE;

    public final BooleanSetting tower  = register(new BooleanSetting("Tower", "Place while ascending", true));
    public final BooleanSetting fastTower = register(new BooleanSetting("Fast Tower",
        "Jump again as soon as the block under you is placed, while holding jump and standing still", false));
    public final BooleanSetting bridge = register(new BooleanSetting("Bridge", "Extend in your movement direction", true));
    public final NumberSetting<Integer> ahead = register(new NumberSetting<>("Ahead Distance",
        "How many blocks ahead of you to fill while bridging", 1, 1, 4));
    public final NumberSetting<Integer> blocksPerTick = register(new NumberSetting<>("Blocks Per Tick",
        "Most blocks placed in one tick", 2, 1, 6));
    public final BooleanSetting safeBlocks = register(new BooleanSetting("Only Solid Blocks",
        "Skip falling blocks, containers and anything without a full hitbox", true));
    public final BooleanSetting rotate = register(new BooleanSetting("Rotate", "Silently look at the placement", true));
    public final BooleanSetting swapBack = register(new BooleanSetting("Swap Back", "Return to your slot after placing", true));
    public final BooleanSetting noSprint = register(new BooleanSetting("No Sprint", "Stop sprinting so you do not overrun", true));
    public final BooleanSetting keepY = register(new BooleanSetting("Keep Y",
        "Keep placing at the height you started, so you can jump while bridging", false));
    public final BooleanSetting safeWalk = register(new BooleanSetting("Safe Walk",
        "Do not walk off the edge while Scaffold is on, even with no blocks left", true));

    public Scaffold() {
        super("Scaffold", "Automatically places blocks beneath your feet", Category.MOVEMENT);
        INSTANCE = this;
        ahead.visibleWhen(bridge::get);
        fastTower.visibleWhen(tower::get);
    }

    private int startY;

    @Override
    protected void onEnable() {
        if (mc.player != null) startY = mc.player.getBlockY();
    }

    /** Safe Walk: hold at edges like SafeWalk while Scaffold is on. */
    public boolean holdAtEdge() {
        return isEnabled() && safeWalk.get();
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (noSprint.get() && mc.player.isSprinting()) mc.player.setSprinting(false);

        List<BlockPos> targets = findTargets();
        if (targets.isEmpty()) return;

        int slot = findBlock();
        if (slot == -1) return;

        int prevSlot = mc.player.getInventory().getSelectedSlot();
        InventoryUtil.switchToSlot(slot);

        int placed = 0;
        boolean placedBelow = false;
        BlockPos below = floorBelow();
        for (BlockPos target : targets) {
            if (placed >= blocksPerTick.asInt()) break;
            Direction side = BlockUtil.findPlaceSide(target);
            if (side == null) continue;
            if (rotate.get()) {
                Vec3 hit = BlockUtil.faceCenter(target, side);
                float[] rots = RotationUtil.getRotations(mc.player.getEyePosition(), hit);
                RotationManager.INSTANCE.face(rots[0], rots[1]);
            }
            BlockUtil.placeAgainst(target, side);
            if (target.equals(below)) placedBelow = true;
            placed++;
        }
        if (swapBack.get()) InventoryUtil.switchToSlot(prevSlot);

        if (placedBelow && fastTower.get() && tower.get()) {
            var keys = mc.player.input.keyPresses;
            boolean moving = keys.forward() || keys.backward() || keys.left() || keys.right();
            if (keys.jump() && !moving) {
                var v = mc.player.getDeltaMovement();
                mc.player.setDeltaMovement(0, 0.42, 0);
                if (v.y > 0.42) mc.player.setDeltaMovement(0, v.y, 0);
            }
        }
    }

    /** The block under you, or at the starting height with Keep Y (unless you are towering straight up). */
    private BlockPos floorBelow() {
        var keys = mc.player.input.keyPresses;
        boolean towering = keys.jump() && !(keys.forward() || keys.backward() || keys.left() || keys.right());
        if (!keepY.get() || towering || mc.player.getBlockY() < startY) {
            startY = mc.player.getBlockY();
            return mc.player.blockPosition().below();
        }
        return new BlockPos(mc.player.getBlockX(), startY - 1, mc.player.getBlockZ());
    }

    /** Blocks to fill this tick: under the feet, then up to Ahead Distance along the direction of travel. */
    private List<BlockPos> findTargets() {
        List<BlockPos> out = new ArrayList<>();
        if (!tower.get() && !keepY.get() && mc.player.getDeltaMovement().y > 0.1) return out;

        BlockPos below = floorBelow();
        if (BlockUtil.isAir(below)) out.add(below);

        if (bridge.get()) {
            Vec3 vel = mc.player.getDeltaMovement();
            if (Math.abs(vel.x) > 0.05 || Math.abs(vel.z) > 0.05) {
                // Extend along actual movement, not facing, so walking backwards bridges behind you.
                Direction facing = Math.abs(vel.x) > Math.abs(vel.z)
                        ? (vel.x > 0 ? Direction.EAST : Direction.WEST)
                        : (vel.z > 0 ? Direction.SOUTH : Direction.NORTH);
                for (int i = 1; i <= ahead.asInt(); i++) {
                    BlockPos next = below.relative(facing, i);
                    if (BlockUtil.isAir(next)) out.add(next);
                }
            }
        }
        return out;
    }

    /** A hotbar slot with a usable block, or -1. */
    private int findBlock() {
        if (!safeBlocks.get()) return BlockUtil.findPlaceableBlock();
        var inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = inv.getItem(i);
            if (!(stack.getItem() instanceof BlockItem blockItem)) continue;
            Block block = blockItem.getBlock();
            if (block instanceof FallingBlock || block instanceof BaseEntityBlock) continue;
            if (!block.defaultBlockState().isCollisionShapeFullBlock(mc.level, BlockPos.ZERO)) continue;
            return i;
        }
        return -1;
    }
}
