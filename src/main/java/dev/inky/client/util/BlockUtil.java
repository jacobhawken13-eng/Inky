package dev.inky.client.util;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class BlockUtil {

    private static final Minecraft mc = Minecraft.getInstance();

    private BlockUtil() {}

    public static boolean isAir(BlockPos pos) {
        if (mc.level == null) return true;
        return mc.level.getBlockState(pos).isAir();
    }

    public static BlockState getState(BlockPos pos) {
        if (mc.level == null) return Blocks.AIR.defaultBlockState();
        return mc.level.getBlockState(pos);
    }

    public static boolean isSolid(BlockPos pos) {
        if (mc.level == null) return false;
        return mc.level.getBlockState(pos).isSolidRender();
    }

    /** Places a block on the top face of {@code pos}. */
    public static void placeBlockOnTopOf(BlockPos pos) {
        if (mc.player == null || mc.gameMode == null) return;
        Vec3 hitVec = Vec3.atCenterOf(pos).add(0, 0.5, 0);
        BlockHitResult hit = new BlockHitResult(hitVec, Direction.UP, pos, false);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        mc.player.swing(InteractionHand.MAIN_HAND);
    }

    /** Faces tried when scaffolding, in order: below first, then sides, then above. */
    private static final Direction[] PLACE_ORDER = {
        Direction.UP, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.DOWN
    };

    /**
     * Finds a face to click so a placed block lands at {@code target}, or null when nothing
     * adjacent can support it.
     */
    public static Direction findPlaceSide(BlockPos target) {
        if (!isAir(target)) return null;
        for (Direction side : PLACE_ORDER) {
            if (isSolid(target.relative(side.getOpposite()))) return side;
        }
        return null;
    }

    /** The point on the support block face where a real player would aim. */
    public static Vec3 faceCenter(BlockPos target, Direction side) {
        BlockPos support = target.relative(side.getOpposite());
        return new Vec3(
            support.getX() + 0.5 + side.getStepX() * 0.5,
            support.getY() + 0.5 + side.getStepY() * 0.5,
            support.getZ() + 0.5 + side.getStepZ() * 0.5
        );
    }

    /** Places the held block at {@code target} by clicking the supporting face. */
    public static void placeAgainst(BlockPos target, Direction side) {
        if (mc.player == null || mc.gameMode == null) return;
        BlockPos support = target.relative(side.getOpposite());
        BlockHitResult hit = new BlockHitResult(faceCenter(target, side), side, support, false);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        mc.player.swing(InteractionHand.MAIN_HAND);
    }

    /**
     * Places a block at {@code target} the way a player can, which anti-cheats that replay your
     * clicks (Grim) accept: it clicks a face of a neighbouring block that faces your eyes, while
     * the server believes you are looking at that very face. The rotation is requested for this
     * tick's movement packet and the click goes out once the server has it, normally the next
     * tick, so call this every tick until it returns true.
     *
     * @param priority rotation priority, see {@link dev.inky.client.core.RotationManager#request}
     * @return true when the block was clicked into place this call
     */
    public static boolean placeLegit(BlockPos target, int priority) {
        if (mc.player == null || mc.gameMode == null || !isAir(target)) return false;
        Vec3 eye = mc.player.getEyePosition();
        // The server checks the look from where this tick's move leaves your eyes, so aim from
        // there; aiming from here missed the face whenever you were walking.
        Vec3 aimFrom = eye.add(mc.player.getDeltaMovement().multiply(1, 0, 1));
        double reach = mc.player.blockInteractionRange();
        Direction best = null;
        double bestDist = Double.MAX_VALUE;
        for (Direction side : Direction.values()) {
            BlockPos support = target.relative(side.getOpposite());
            if (!isSolid(support)) continue;
            Vec3 face = faceCenter(target, side);
            // A face turned away from your eyes cannot be clicked ("PositionPlace").
            Vec3 normal = new Vec3(side.getStepX(), side.getStepY(), side.getStepZ());
            if (eye.subtract(face).dot(normal) <= 0 || aimFrom.subtract(face).dot(normal) <= 0) continue;
            double d = eye.distanceToSqr(face);
            if (d > reach * reach || d >= bestDist) continue;
            best = side;
            bestDist = d;
        }
        if (best == null) return false;

        BlockPos support = target.relative(best.getOpposite());
        float[] rots = RotationUtil.getRotations(aimFrom, faceCenter(target, best));
        dev.inky.client.core.RotationManager.INSTANCE.request(rots[0], rots[1], priority);

        // Click only where the look the server has meets that face ("RotationPlace").
        Vec3 look = dev.inky.client.core.RotationManager.INSTANCE.serverLook();
        var point = new net.minecraft.world.phys.AABB(support).clip(eye, eye.add(look.scale(reach)));
        if (point.isEmpty() || !onFace(point.get(), support, best)) return false;
        var hit = new BlockHitResult(point.get(), best, support, false);
        // Predict the block the way the server places it: facing from the rotation it has.
        dev.inky.client.core.RotationManager.INSTANCE.withServerRotation(mc.player,
            () -> mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit));
        mc.player.swing(InteractionHand.MAIN_HAND);
        return true;
    }

    /** True when the point lies on the given face of the block. */
    private static boolean onFace(Vec3 p, BlockPos block, Direction face) {
        double plane = face.getAxisDirection() == Direction.AxisDirection.POSITIVE
            ? block.get(face.getAxis()) + 1 : block.get(face.getAxis());
        return Math.abs(p.get(face.getAxis()) - plane) < 1e-5;
    }

    /** First hotbar slot (0-8) holding a placeable block, or -1. */
    public static int findPlaceableBlock() {
        if (mc.player == null) return -1;
        var inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty() && stack.getItem() instanceof BlockItem) return i;
        }
        return -1;
    }
}
