package dev.inky.client.schematic;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws a block that is not there: the real block model, see-through.
 *
 * <p>Block models are submitted the way the game submits a falling block or a minecart's contents
 * ({@code submitBlockModel}). The game always gives those a base colour of opaque white;
 * {@code SubmitNodeCollectionMixin} swaps in {@link #tint} while one of these is being submitted,
 * and every quad's colour is multiplied by it ({@code BlockModelFeatureRenderer.putQuad}), so the
 * alpha in it makes the whole block translucent. Blocks drawn by special renderers (chests, signs,
 * beds, banners, shulker boxes) and liquids have no plain model, so {@link #hasModel} says to draw a
 * box for them instead.
 */
public final class GhostRender {

    /** The colour the mixin applies to the block being submitted, or -1 when none is. */
    public static int tint = -1;

    private static final Map<BlockState, List<BlockStateModelPart>> PARTS = new IdentityHashMap<>();
    private static final int FULL_BRIGHT = 15728880;

    private GhostRender() {}

    /** Forget cached models, after a resource reload or a world change. */
    public static void clearCache() {
        PARTS.clear();
    }

    public static boolean hasModel(BlockState state) {
        return state.getRenderShape() == RenderShape.MODEL && !parts(state).isEmpty();
    }

    private static List<BlockStateModelPart> parts(BlockState state) {
        return PARTS.computeIfAbsent(state, s -> {
            List<BlockStateModelPart> out = new ArrayList<>();
            // A fixed seed, so a block with random variants does not flicker between them.
            Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(s).collectParts(RandomSource.create(42L), out);
            return out;
        });
    }

    /** Submits one ghost block at a world position; the pose is the camera-relative one of the frame. */
    public static void draw(SubmitNodeCollector collector, PoseStack poseStack, BlockState state, BlockPos pos, Vec3 cam, int argb, float scale) {
        List<BlockStateModelPart> parts = parts(state);
        if (parts.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        var sources = mc.getBlockColors().getTintSources(state);
        int[] tints = new int[sources.size()];
        for (int i = 0; i < tints.length; i++) {
            tints[i] = mc.level == null ? sources.get(i).color(state) : sources.get(i).colorInWorld(state, mc.level, pos);
        }
        poseStack.pushPose();
        poseStack.translate(pos.getX() - cam.x, pos.getY() - cam.y, pos.getZ() - cam.z);
        if (scale != 1f) {
            // Shrunk a little about its centre, so a ghost never z-fights the block beside it.
            poseStack.translate(0.5, 0.5, 0.5);
            poseStack.scale(scale, scale, scale);
            poseStack.translate(-0.5, -0.5, -0.5);
        }
        tint = argb;
        try {
            collector.submitBlockModel(poseStack, Sheets.translucentBlockItemSheet(), parts, tints, FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
        } finally {
            tint = -1;
            poseStack.popPose();
        }
    }
}
