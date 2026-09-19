package dev.inky.client.module.modules.movement;

import dev.inky.client.core.RotationManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.BlockUtil;
import dev.inky.client.util.InventoryUtil;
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

    /**
     * Safe Walk: crouch at an edge that has no block yet, the way players bridge by hand. The
     * crouch is real, so the server sees it and holds you too; holding you back on your side only
     * made an anti-cheat that replays your movement (Grim) walk you off the edge.
     */
    public boolean holdAtEdge() {
        return false;
    }

    /** Read while the keys are applied: crouch at the edge until the block ahead is placed. */
    public boolean forceSneak(net.minecraft.client.player.LocalPlayer p) {
        return isEnabled() && safeWalk.get() && p.onGround() && !p.getAbilities().flying
            && SafeWalk.edgeAhead(p, 0.0, 0.6);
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
            if (rotate.get()) {
                // Look at a face you can see, and place once the server has that look. One block
                // per tick: each placement needs its own look, and the server checks every one.
                if (BlockUtil.placeLegit(target, 80)) {
                    if (target.equals(below)) placedBelow = true;
                    placed++;
                }
                break;
            }
            Direction side = BlockUtil.findPlaceSide(target);
            if (side == null) continue;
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
            // Along actual movement plus the way the keys push: crouched at an edge you barely
            // move, and the block ahead is the one that lets you go on.
            Vec3 vel = mc.player.getDeltaMovement();
            var in = mc.player.input.getMoveVector();
            double yaw = Math.toRadians(RotationManager.INSTANCE.cameraYaw(mc.player));
            vel = vel.add((in.x * Math.cos(yaw) - in.y * Math.sin(yaw)) * 0.1, 0, (in.y * Math.cos(yaw) + in.x * Math.sin(yaw)) * 0.1);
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
