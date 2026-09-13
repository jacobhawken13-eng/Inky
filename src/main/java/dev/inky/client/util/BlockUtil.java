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
