package dev.inky.client.schematic;

import dev.inky.client.mixin.BlockItemInvoker;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * How to place a block so it comes out exactly as the schematic has it.
 *
 * <p>What a placed block turns into depends on the click: which face was clicked and where on it
 * (a slab or stair's half), which way the player faces (stairs, doors, chests), and how far they look
 * up or down (pistons, observers). The server works that out from the click and the rotation in the
 * player's last movement packet. So this tries clicks against each solid neighbour, with each facing
 * and look, through the item's own placement code ({@code BlockItem.getPlacementState}, the same the
 * server runs), and takes the first whose result matches. Sending that rotation and that click then
 * places the right block.
 */
public final class PlaceSolver {

    /** A click that places the wanted block: where to look, and what to click. */
    public record Plan(float yaw, float pitch, BlockHitResult hit) {}

    private static final float[] PITCHES = {0f, 75f, -75f};

    /** For the self-test: log why solving fails, a few times. */
    public static int debugLogs;

    private PlaceSolver() {}

    /** The click that places {@code wanted} at {@code pos} with {@code stack}, or null if none can. */
    public static Plan solve(LocalPlayer player, BlockPos pos, BlockState wanted, ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem blockItem)) return null;
        float[] yaws = wanted.hasProperty(BlockStateProperties.ROTATION_16) ? sixteenWays() : new float[] {0f, 90f, 180f, 270f};
        Plan best = null;
        double bestTurn = Double.MAX_VALUE;
        float realYaw = player.getYRot(), realPitch = player.getXRot();
        boolean sneaking = player.isShiftKeyDown();
        try {
            for (Direction toNeighbour : Direction.values()) {
                BlockPos neighbour = pos.relative(toNeighbour);
                BlockState ns = player.level().getBlockState(neighbour);
                if (ns.isAir() || ns.canBeReplaced() || opensWhenClicked(ns)) continue;
                if (debugLogs > 0) { debugLogs--; dev.inky.client.InkyClient.LOG.info("[solver] {} at {}: neighbour {} {}", wanted, pos.toShortString(), toNeighbour, ns); }
                Direction face = toNeighbour.getOpposite();
                for (Vec3 hitAt : hitPoints(pos, toNeighbour)) {
                    if (player.getEyePosition().distanceTo(hitAt) > player.blockInteractionRange()) continue;
                    BlockHitResult hit = new BlockHitResult(hitAt, face, neighbour, false);
                    for (float yaw : yaws) {
                        for (float pitch : PITCHES) {
                            player.setYRot(yaw);
                            player.setXRot(pitch);
                            BlockPlaceContext ctx = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, stack, hit);
                            if (!ctx.canPlace() || !ctx.getClickedPos().equals(pos)) {
                                if (debugLogs > 0) { debugLogs--; dev.inky.client.InkyClient.LOG.info("[solver] {} canPlace {} clickedPos {} vs {}", wanted, ctx.canPlace(), ctx.getClickedPos().toShortString(), pos.toShortString()); }
                                continue;
                            }
                            BlockPlaceContext updated = blockItem.updatePlacementContext(ctx);
                            if (updated == null) continue;
                            BlockState result = ((BlockItemInvoker) blockItem).inky$getPlacementState(updated);
                            if (result == null || !StateMatch.matchesOnPlacing(result, wanted)) {
                                if (debugLogs > 0) { debugLogs--; dev.inky.client.InkyClient.LOG.info("[solver] want {} got {} (face {}, yaw {}, pitch {})", wanted, result, face, yaw, pitch); }
                                continue;
                            }
                            // Of the clicks that work, the one that turns the head least.
                            double turn = Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw - realYaw)) + Math.abs(pitch - realPitch);
                            if (turn < bestTurn) {
                                bestTurn = turn;
                                best = new Plan(yaw, pitch, hit);
                            }
                        }
                    }
                }
            }
        } finally {
            player.setYRot(realYaw);
            player.setXRot(realPitch);
            player.setShiftKeyDown(sneaking);
        }
        return best;
    }

    /**
     * A click a player could make from where they stand: looking straight at the point they click,
     * on a face they can see, within survival reach. The block has to come out right from that
     * natural look alone, so some blocks can only be placed once you stand somewhere else, as it
     * is for a player. Null when nothing works from here.
     */
    public static Plan solveNatural(LocalPlayer player, BlockPos pos, BlockState wanted, ItemStack stack, double reach) {
        if (!(stack.getItem() instanceof BlockItem blockItem)) return null;
        Vec3 eye = player.getEyePosition();
        float realYaw = player.getYRot(), realPitch = player.getXRot();
        Plan best = null;
        double bestTurn = Double.MAX_VALUE;
        try {
            for (Direction toNeighbour : Direction.values()) {
                BlockPos neighbour = pos.relative(toNeighbour);
                BlockState ns = player.level().getBlockState(neighbour);
                if (ns.isAir() || ns.canBeReplaced() || opensWhenClicked(ns)) continue;
                Direction face = toNeighbour.getOpposite();
                for (Vec3 hitAt : faceGrid(pos, toNeighbour)) {
                    if (eye.distanceTo(hitAt) > reach) continue;
                    // The face has to point at you, and nothing may be in the way.
                    Vec3 toEye = eye.subtract(hitAt);
                    if (toEye.dot(new Vec3(face.getStepX(), face.getStepY(), face.getStepZ())) <= 0) continue;
                    var sight = player.level().clip(new net.minecraft.world.level.ClipContext(eye, hitAt.add(toEye.normalize().scale(-0.01)),
                        net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, player));
                    if (sight.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK && !sight.getBlockPos().equals(neighbour)) continue;
                    Vec3 d = hitAt.subtract(eye);
                    float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
                    float pitch = (float) Math.toDegrees(-Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
                    BlockHitResult hit = new BlockHitResult(hitAt, face, neighbour, false);
                    player.setYRot(yaw);
                    player.setXRot(pitch);
                    BlockPlaceContext ctx = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, stack, hit);
                    if (!ctx.canPlace() || !ctx.getClickedPos().equals(pos)) continue;
                    BlockPlaceContext updated = blockItem.updatePlacementContext(ctx);
                    if (updated == null) continue;
                    BlockState result = ((BlockItemInvoker) blockItem).inky$getPlacementState(updated);
                    if (result == null || !StateMatch.matchesOnPlacing(result, wanted)) continue;
                    double turn = Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw - realYaw)) + Math.abs(pitch - realPitch);
                    if (turn < bestTurn) {
                        bestTurn = turn;
                        best = new Plan(yaw, pitch, hit);
                    }
                }
            }
        } finally {
            player.setYRot(realYaw);
            player.setXRot(realPitch);
        }
        return best;
    }

    /**
     * Nine points on the neighbour's face that touches {@code pos}, kept a quarter block in from
     * its edges so a look within a degree of one still lands on the face, and on the same half of it.
     */
    private static Vec3[] faceGrid(BlockPos pos, Direction toNeighbour) {
        double cx = pos.getX() + 0.5 + toNeighbour.getStepX() * 0.5;
        double cy = pos.getY() + 0.5 + toNeighbour.getStepY() * 0.5;
        double cz = pos.getZ() + 0.5 + toNeighbour.getStepZ() * 0.5;
        double[] offsets = {-0.25, 0, 0.25};
        Vec3[] out = new Vec3[9];
        int i = 0;
        for (double a : offsets) {
            for (double b : offsets) {
                out[i++] = switch (toNeighbour.getAxis()) {
                    case X -> new Vec3(cx, cy + a, cz + b);
                    case Y -> new Vec3(cx + a, cy, cz + b);
                    case Z -> new Vec3(cx + a, cy + b, cz);
                };
            }
        }
        return out;
    }

    /**
     * What an anti-cheat checks before it lets a placement through: whether a look along this
     * rotation, from your eyes, reaches the block being clicked on the face being clicked. The hit
     * this returns is where that look lands, to click with; null when it misses.
     */
    public static BlockHitResult lookLandsOn(LocalPlayer player, Plan plan, float yaw, float pitch, double reach) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(Vec3.directionFromRotation(pitch, yaw).scale(reach));
        BlockHitResult hit = player.level().clip(new net.minecraft.world.level.ClipContext(eye, end,
            net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, player));
        if (hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) return null;
        if (!hit.getBlockPos().equals(plan.hit().getBlockPos()) || hit.getDirection() != plan.hit().getDirection()) return null;
        return hit;
    }

    private static float[] sixteenWays() {
        float[] out = new float[16];
        for (int i = 0; i < 16; i++) out[i] = i * 22.5f;
        return out;
    }

    /**
     * Points on the neighbour's face that touches {@code pos}: the middle, and for side faces also
     * the upper and lower quarters, which decide the half of slabs, stairs and trapdoors.
     */
    private static Vec3[] hitPoints(BlockPos pos, Direction toNeighbour) {
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        // On the plane between pos and the neighbour.
        x += toNeighbour.getStepX() * 0.5;
        y += toNeighbour.getStepY() * 0.5;
        z += toNeighbour.getStepZ() * 0.5;
        if (toNeighbour.getAxis() == Direction.Axis.Y) return new Vec3[] {new Vec3(x, y, z)};
        return new Vec3[] {new Vec3(x, y, z), new Vec3(x, y + 0.3, z), new Vec3(x, y - 0.3, z)};
    }

    /** Clicking these opens or flips them rather than placing against them. */
    private static boolean opensWhenClicked(BlockState state) {
        var b = state.getBlock();
        return b instanceof BaseEntityBlock || b instanceof DoorBlock || b instanceof TrapDoorBlock || b instanceof FenceGateBlock
            || b instanceof ButtonBlock || b instanceof LeverBlock || b instanceof CraftingTableBlock
            || b instanceof net.minecraft.world.level.block.BedBlock || b instanceof net.minecraft.world.level.block.AnvilBlock
            || b instanceof net.minecraft.world.level.block.RepeaterBlock || b instanceof net.minecraft.world.level.block.ComparatorBlock
            || b instanceof net.minecraft.world.level.block.NoteBlock || b instanceof net.minecraft.world.level.block.CakeBlock;
    }
}
