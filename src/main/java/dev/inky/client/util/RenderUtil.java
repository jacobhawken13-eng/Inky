package dev.inky.client.util;

import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.BiConsumer;

/**
 * World-space drawing for ESP, tracers and outlines.
 *
 * <p><b>Through walls.</b> Vanilla line and debug-fill pipelines depth-test against terrain, so
 * geometry behind a block is simply not drawn. That is why ESP boxes disappeared behind walls.
 * This class builds its own pipelines from the same vanilla snippets but with the depth test set
 * to always pass and depth writes off, so the geometry is drawn over whatever is in front of it.
 *
 * <p><b>Batching.</b> 26.2 renders the level by submission: each {@code submitCustomGeometry}
 * call becomes a node the engine groups and draws later. Modules submit one node per frame per
 * colour or style rather than one per box, which keeps node counts flat as more entities or
 * blocks come into range.
 *
 * <p>Geometry lambdas run after submission, during frame preparation, so everything they
 * capture must already be final. Callers pass immutable snapshots.
 *
 * <p>All coordinates are camera-relative.
 */
public final class RenderUtil {

    private RenderUtil() {}

    /**
     * Stroke width for submitted lines. The 26.2 line pipeline takes width per vertex
     * (POSITION_COLOR_NORMAL_LINE_WIDTH); a vertex without it fails the frame with
     * "Missing elements in vertex".
     */
    public static final float LINE_WIDTH = 2.0F;

    private static final DepthStencilState NO_DEPTH = new DepthStencilState(CompareOp.ALWAYS_PASS, false);

    private static final RenderPipeline LINES_SEE_THROUGH_PIPELINE = RenderPipelines.register(
        RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("inky-client", "pipeline/lines_see_through"))
            .withDepthStencilState(NO_DEPTH)
            .build());

    private static final RenderPipeline FILL_SEE_THROUGH_PIPELINE = RenderPipelines.register(
        RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("inky-client", "pipeline/filled_see_through"))
            .withDepthStencilState(NO_DEPTH)
            .build());

    private static final RenderType LINES_SEE_THROUGH = RenderType.create("inky_lines_see_through",
        RenderSetup.builder(LINES_SEE_THROUGH_PIPELINE).createRenderSetup());

    private static final RenderType FILL_SEE_THROUGH = RenderType.create("inky_filled_see_through",
        RenderSetup.builder(FILL_SEE_THROUGH_PIPELINE).sortOnUpload().createRenderSetup());

    // StreamProof: the same geometry, drawn into the capture-hidden overlay instead of the frame.
    private static final RenderType LINES_SEE_THROUGH_OVERLAY = RenderType.create("inky_lines_see_through_overlay",
        RenderSetup.builder(LINES_SEE_THROUGH_PIPELINE).setOutputTarget(dev.inky.client.core.streamproof.StreamProofOverlay.OUTPUT).createRenderSetup());

    private static final RenderType FILL_SEE_THROUGH_OVERLAY = RenderType.create("inky_filled_see_through_overlay",
        RenderSetup.builder(FILL_SEE_THROUGH_PIPELINE).sortOnUpload().setOutputTarget(dev.inky.client.core.streamproof.StreamProofOverlay.OUTPUT).createRenderSetup());

    private static final RenderType LINES_OVERLAY = RenderType.create("inky_lines_overlay",
        RenderSetup.builder(RenderPipelines.LINES).setOutputTarget(dev.inky.client.core.streamproof.StreamProofOverlay.OUTPUT).createRenderSetup());

    private static final RenderType FILL_OVERLAY = RenderType.create("inky_filled_overlay",
        RenderSetup.builder(RenderPipelines.DEBUG_FILLED_BOX).sortOnUpload().setOutputTarget(dev.inky.client.core.streamproof.StreamProofOverlay.OUTPUT).createRenderSetup());

    public static RenderType lines(boolean throughWalls) {
        if (dev.inky.client.module.modules.misc.StreamProof.active()) return throughWalls ? LINES_SEE_THROUGH_OVERLAY : LINES_OVERLAY;
        return throughWalls ? LINES_SEE_THROUGH : RenderTypes.lines();
    }

    public static RenderType filled(boolean throughWalls) {
        if (dev.inky.client.module.modules.misc.StreamProof.active()) return throughWalls ? FILL_SEE_THROUGH_OVERLAY : FILL_OVERLAY;
        return throughWalls ? FILL_SEE_THROUGH : RenderTypes.debugFilledBox();
    }

    // -- Submission -------------------------------------------------------------

    /** Submits one line batch; {@code body} writes every segment into the buffer. */
    public static void submitLines(SubmitNodeCollector collector, PoseStack poseStack, boolean throughWalls,
                                   BiConsumer<PoseStack.Pose, VertexConsumer> body) {
        collector.submitCustomGeometry(poseStack, lines(throughWalls), body::accept);
    }

    /** Submits one filled batch; {@code body} writes every quad into the buffer. */
    public static void submitFilled(SubmitNodeCollector collector, PoseStack poseStack, boolean throughWalls,
                                    BiConsumer<PoseStack.Pose, VertexConsumer> body) {
        collector.submitCustomGeometry(poseStack, filled(throughWalls), body::accept);
    }

    // -- Convenience (through walls, one batch per call) ------------------------

    public static void box(SubmitNodeCollector c, PoseStack ps, AABB box, float r, float g, float b, float a) {
        submitLines(c, ps, true, (pose, buf) -> edges(pose, buf, box, r, g, b, a));
    }

    public static void boxes(SubmitNodeCollector c, PoseStack ps, Iterable<AABB> list, float r, float g, float b, float a) {
        List<AABB> snapshot = copy(list);
        if (snapshot.isEmpty()) return;
        submitLines(c, ps, true, (pose, buf) -> { for (AABB box : snapshot) edges(pose, buf, box, r, g, b, a); });
    }

    public static void line(SubmitNodeCollector c, PoseStack ps, Vec3 from, Vec3 to, float r, float g, float b, float a) {
        submitLines(c, ps, true, (pose, buf) -> segment(pose, buf,
            (float) from.x, (float) from.y, (float) from.z, (float) to.x, (float) to.y, (float) to.z, r, g, b, a));
    }

    public static void fill(SubmitNodeCollector c, PoseStack ps, AABB box, float r, float g, float b, float a) {
        submitFilled(c, ps, true, (pose, buf) -> faces(pose, buf, box, r, g, b, a));
    }

    private static List<AABB> copy(Iterable<AABB> list) {
        if (list instanceof List<AABB> l) return List.copyOf(l);
        java.util.ArrayList<AABB> out = new java.util.ArrayList<>();
        list.forEach(out::add);
        return out;
    }

    // -- Primitives (write into an open buffer) ---------------------------------

    /** The 12 edges of a box. */
    public static void edges(PoseStack.Pose pose, VertexConsumer buf, AABB box, float r, float g, float b, float a) {
        float x1 = (float) box.minX, y1 = (float) box.minY, z1 = (float) box.minZ;
        float x2 = (float) box.maxX, y2 = (float) box.maxY, z2 = (float) box.maxZ;
        segment(pose, buf, x1, y1, z1, x2, y1, z1, r, g, b, a);
        segment(pose, buf, x2, y1, z1, x2, y1, z2, r, g, b, a);
        segment(pose, buf, x2, y1, z2, x1, y1, z2, r, g, b, a);
        segment(pose, buf, x1, y1, z2, x1, y1, z1, r, g, b, a);
        segment(pose, buf, x1, y2, z1, x2, y2, z1, r, g, b, a);
        segment(pose, buf, x2, y2, z1, x2, y2, z2, r, g, b, a);
        segment(pose, buf, x2, y2, z2, x1, y2, z2, r, g, b, a);
        segment(pose, buf, x1, y2, z2, x1, y2, z1, r, g, b, a);
        segment(pose, buf, x1, y1, z1, x1, y2, z1, r, g, b, a);
        segment(pose, buf, x2, y1, z1, x2, y2, z1, r, g, b, a);
        segment(pose, buf, x2, y1, z2, x2, y2, z2, r, g, b, a);
        segment(pose, buf, x1, y1, z2, x1, y2, z2, r, g, b, a);
    }

    /** Short edge stubs at each of the 8 corners of a box. */
    public static void corners(PoseStack.Pose pose, VertexConsumer buf, AABB box, float r, float g, float b, float a) {
        float x1 = (float) box.minX, y1 = (float) box.minY, z1 = (float) box.minZ;
        float x2 = (float) box.maxX, y2 = (float) box.maxY, z2 = (float) box.maxZ;
        float l = (float) Math.min(0.45, Math.min(x2 - x1, Math.min(y2 - y1, z2 - z1)) * 0.30);
        corner(pose, buf, x1, y1, z1,  l,  l,  l, r, g, b, a);
        corner(pose, buf, x2, y1, z1, -l,  l,  l, r, g, b, a);
        corner(pose, buf, x1, y1, z2,  l,  l, -l, r, g, b, a);
        corner(pose, buf, x2, y1, z2, -l,  l, -l, r, g, b, a);
        corner(pose, buf, x1, y2, z1,  l, -l,  l, r, g, b, a);
        corner(pose, buf, x2, y2, z1, -l, -l,  l, r, g, b, a);
        corner(pose, buf, x1, y2, z2,  l, -l, -l, r, g, b, a);
        corner(pose, buf, x2, y2, z2, -l, -l, -l, r, g, b, a);
    }

    private static void corner(PoseStack.Pose pose, VertexConsumer buf, float x, float y, float z,
                               float dx, float dy, float dz, float r, float g, float b, float a) {
        segment(pose, buf, x, y, z, x + dx, y, z, r, g, b, a);
        segment(pose, buf, x, y, z, x, y + dy, z, r, g, b, a);
        segment(pose, buf, x, y, z, x, y, z + dz, r, g, b, a);
    }

    /** One line segment, with the unit normal and width the line pipeline requires. */
    public static void segment(PoseStack.Pose pose, VertexConsumer buf,
                               float x1, float y1, float z1, float x2, float y2, float z2,
                               float r, float g, float b, float a) {
        float dx = x2 - x1, dy = y2 - y1, dz = z2 - z1;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1.0E-5F) return;
        dx /= len; dy /= len; dz /= len;
        buf.addVertex(pose, x1, y1, z1).setColor(r, g, b, a).setNormal(pose, dx, dy, dz).setLineWidth(LINE_WIDTH);
        buf.addVertex(pose, x2, y2, z2).setColor(r, g, b, a).setNormal(pose, dx, dy, dz).setLineWidth(LINE_WIDTH);
    }

    /** The 6 faces of a box as quads. */
    public static void faces(PoseStack.Pose pose, VertexConsumer buf, AABB box, float r, float g, float b, float a) {
        float x1 = (float) box.minX, y1 = (float) box.minY, z1 = (float) box.minZ;
        float x2 = (float) box.maxX, y2 = (float) box.maxY, z2 = (float) box.maxZ;
        quad(pose, buf, x1, y1, z1, x2, y1, z1, x2, y1, z2, x1, y1, z2, r, g, b, a);
        quad(pose, buf, x1, y2, z1, x1, y2, z2, x2, y2, z2, x2, y2, z1, r, g, b, a);
        quad(pose, buf, x1, y1, z1, x1, y2, z1, x2, y2, z1, x2, y1, z1, r, g, b, a);
        quad(pose, buf, x1, y1, z2, x2, y1, z2, x2, y2, z2, x1, y2, z2, r, g, b, a);
        quad(pose, buf, x1, y1, z1, x1, y1, z2, x1, y2, z2, x1, y2, z1, r, g, b, a);
        quad(pose, buf, x2, y1, z1, x2, y2, z1, x2, y2, z2, x2, y1, z2, r, g, b, a);
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer buf,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz,
                             float r, float g, float b, float a) {
        buf.addVertex(pose, ax, ay, az).setColor(r, g, b, a);
        buf.addVertex(pose, bx, by, bz).setColor(r, g, b, a);
        buf.addVertex(pose, cx, cy, cz).setColor(r, g, b, a);
        buf.addVertex(pose, dx, dy, dz).setColor(r, g, b, a);
    }

    /** Unpacks ARGB into 0..1 channels. */
    public static float[] rgba(int argb, float alphaScale) {
        return new float[] {
            ((argb >> 16) & 0xFF) / 255f, ((argb >> 8) & 0xFF) / 255f, (argb & 0xFF) / 255f,
            (((argb >>> 24) & 0xFF) / 255f) * alphaScale
        };
    }

    /** Vanilla view vector for a yaw and pitch in degrees. */
    public static Vec3 viewVector(float yawDeg, float pitchDeg) {
        double yaw = Math.toRadians(yawDeg), pitch = Math.toRadians(pitchDeg);
        return new Vec3(-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
    }
}
