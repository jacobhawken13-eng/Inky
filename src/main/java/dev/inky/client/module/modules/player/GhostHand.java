package dev.inky.client.module.modules.player;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Opens a container hidden behind blocks: right-click while looking through a wall at a chest,
 * barrel, shulker box (and so on) within reach, and it opens as if you clicked it directly.
 *
 * <p>Vanilla servers only check that the clicked block is within interaction range, not that it
 * is visible. Servers with a strict anti-cheat may still reject it.
 */
public class GhostHand extends Module {

    public static GhostHand INSTANCE;

    public final BooleanSetting containersOnly = register(new BooleanSetting("Containers Only",
        "Only chests, barrels, shulkers, hoppers and furnaces; off also allows crafting tables and other menu blocks", true));
    public final BooleanSetting swing = register(new BooleanSetting("Swing", "Swing your arm when opening", true));

    private static final double STEP = 0.1;

    public GhostHand() {
        super("GhostHand", "Open chests and other containers through walls", Category.PLAYER);
        INSTANCE = this;
    }

    /**
     * Called before vanilla handles a right-click. Returns true when it opened a block through a
     * wall, so vanilla's own use is skipped; false leaves the click entirely to vanilla.
     */
    public boolean tryOpen() {
        if (!isEnabled() || mc.player == null || mc.level == null || mc.gameMode == null) return false;
        if (mc.player.isSecondaryUseActive()) return false;           // sneaking: leave placing alone
        if (mc.hitResult instanceof EntityHitResult) return false;    // trading, riding, attacking
        if (mc.hitResult instanceof BlockHitResult direct && direct.getType() == HitResult.Type.BLOCK
                && isTarget(direct.getBlockPos())) {
            return false;                                              // already looking straight at it
        }

        Vec3 eye = mc.player.getEyePosition(1f);
        Vec3 look = mc.player.getViewVector(1f);
        double range = mc.player.blockInteractionRange();
        BlockPos last = null;
        for (double d = 0; d <= range; d += STEP) {
            BlockPos pos = BlockPos.containing(eye.add(look.scale(d)));
            if (pos.equals(last)) continue;
            last = pos;
            if (!isTarget(pos)) continue;
            if (!mc.player.isWithinBlockInteractionRange(pos, 0.0)) return false;

            // Click the face turned toward the player, at its centre, so the server's hit-location
            // sanity check (within one block of the block centre) always passes.
            Direction face = Direction.getApproximateNearest(-look.x, -look.y, -look.z);
            Vec3 hit = Vec3.atCenterOf(pos).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
            InteractionResult result = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                new BlockHitResult(hit, face, pos, false));
            if (result.consumesAction() && swing.get()) mc.player.swing(InteractionHand.MAIN_HAND);
            return true;
        }
        return false;
    }

    private boolean isTarget(BlockPos pos) {
        BlockState state = mc.level.getBlockState(pos);
        if (state.getBlock() instanceof EnderChestBlock) return true;
        BlockEntity blockEntity = mc.level.getBlockEntity(pos);
        // A container with a menu: excludes item holders such as jukeboxes and lecterns' books.
        if (blockEntity instanceof Container) return state.getMenuProvider(mc.level, pos) != null;
        return !containersOnly.get() && state.getMenuProvider(mc.level, pos) != null;
    }
}
