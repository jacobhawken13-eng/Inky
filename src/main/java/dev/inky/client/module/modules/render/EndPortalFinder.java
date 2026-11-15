package dev.inky.client.module.modules.render;

import dev.inky.client.InkyClient;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.WaypointManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.util.BlockScanner;
import dev.inky.client.util.RenderUtil;
import dev.inky.client.util.WorldToScreen;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EndPortalFrameBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Finds the End portal: triangulates the stronghold from your Eyes of Ender, catches anyone else
 * opening a portal, and counts the eyes a portal still needs once you are there.
 *
 * <ul>
 *   <li><b>Eyes of Ender.</b> A thrown eye is aimed at a point twelve blocks along the line to the
 *       nearest stronghold and flies straight at it ({@code EyeOfEnder.signalTo}), so the first few
 *       blocks of its flight give that line exactly. Two throws from places a good way apart cross
 *       at the stronghold. The eye aims at the corner of the stronghold's chunk (strongholds have no
 *       locate offset), so the crossing is snapped to the chunk corner that fits every throw best.</li>
 *   <li><b>Portals opened by others.</b> When anyone fills an End portal, every player in that
 *       dimension is sent a point 32 blocks away in its direction, or the portal itself when within
 *       32 ({@code ServerLevel.globalLevelEvent}, event 1038). That is another line to the
 *       stronghold, from wherever you stood, and an exact position when you were close.</li>
 *   <li><b>At the portal.</b> Frames within render distance are marked, with how many eyes are in
 *       and how many are still needed.</li>
 * </ul>
 */
public class EndPortalFinder extends Module {

    public static EndPortalFinder INSTANCE;

    public final BooleanSetting eyes = register(new BooleanSetting("Track Eyes", "Take a line from every Eye of Ender you throw", true));
    public final BooleanSetting portalEvents = register(new BooleanSetting("Portals Others Open",
        "Take a line from the sound the server sends when anyone fills an End portal", true));
    public final BooleanSetting frames = register(new BooleanSetting("Portal Frames", "Mark End portal frames nearby and count their eyes", true));
    public final BooleanSetting lines = register(new BooleanSetting("Show Lines", "Draw each line across the world", true));
    public final BooleanSetting waypoint = register(new BooleanSetting("Waypoint", "Keep a Stronghold waypoint at the best guess", true));
    public final ColorSetting color = register(new ColorSetting("Colour", "Line and marker colour", 0xFF4FE3C1));

    /** A line towards the stronghold: where it was taken, its heading, and what it came from. */
    public record Bearing(double x, double z, double angle, boolean fromPortal, long time) {}

    /** The stronghold's likely place, and how far the lines disagree about it, in blocks. */
    public record Estimate(int x, int z, double spread, boolean exact) {}

    private final List<Bearing> bearings = new ArrayList<>();
    private final Map<Integer, Vec3> flying = new HashMap<>();
    private Estimate estimate;
    private final List<BlockPos> frameBlocks = new ArrayList<>();
    private int filled, scanTicks;

    public EndPortalFinder() {
        super("EndPortalFinder", "Triangulates the stronghold from your eyes of ender and portals others open", Category.RENDER);
        INSTANCE = this;
    }

    @Override protected void onEnable() { reset(); }
    @Override public void onWorldChanged() { reset(); }

    private void reset() {
        bearings.clear();
        flying.clear();
        estimate = null;
        frameBlocks.clear();
        filled = 0;
    }

    /** For tests: the lines taken so far and the best guess. */
    public List<Bearing> bearings() { return List.copyOf(bearings); }
    public Estimate estimate() { return estimate; }

    // -- Eyes ---------------------------------------------------------------------------------------

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (eyes.get()) trackEyes();
        if (frames.get() && ++scanTicks >= 40) {
            scanTicks = 0;
            scanFrames();
        }
    }

    private void trackEyes() {
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof EyeOfEnder eye)) continue;
            Vec3 start = flying.get(eye.getId());
            if (start == null) {
                // Only fresh eyes thrown from near you: one left hovering or someone else's would mislead.
                if (eye.tickCount <= 3 && eye.position().distanceTo(mc.player.position()) < 3) flying.put(eye.getId(), eye.position());
                continue;
            }
            Vec3 now = eye.position();
            double dx = now.x - start.x, dz = now.z - start.z;
            if (dx * dx + dz * dz < 2.5 * 2.5) continue; // not far enough yet for a clean heading
            flying.put(eye.getId(), null);                // taken; keep the id so it is not taken twice
            addBearing(new Bearing(start.x, start.z, Math.atan2(dz, dx), false, System.currentTimeMillis()));
        }
        flying.entrySet().removeIf(e -> mc.level.getEntity(e.getKey()) == null);
    }

    // -- Portals others open (ClientPacketListenerMixin) --------------------------------------------

    /** A global level event: 1038 is an End portal being filled somewhere in this dimension. */
    public void onGlobalEvent(int type, BlockPos pos) {
        if (!isEnabled() || !portalEvents.get() || type != 1038 || mc.player == null) return;
        Vec3 me = mc.player.position();
        Vec3 at = Vec3.atCenterOf(pos);
        double dx = at.x - me.x, dz = at.z - me.z;
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist < 1) return; // another dimension: the server sends your own position
        if (dist < 31) {
            // Within 32 blocks the server sends the portal itself.
            estimate = new Estimate(pos.getX(), pos.getZ(), 0, true);
            InkyClient.NOTIFICATIONS.push("EndPortalFinder: someone opened the End portal at " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ(), true);
            keepWaypoint();
            return;
        }
        addBearing(new Bearing(me.x, me.z, Math.atan2(dz, dx), true, System.currentTimeMillis()));
        InkyClient.NOTIFICATIONS.push("EndPortalFinder: someone opened an End portal, " + compass(Math.atan2(dz, dx)) + " of you", true);
    }

    private static String compass(double angle) {
        // Minecraft: +x is east, +z is south.
        String[] names = {"east", "south-east", "south", "south-west", "west", "north-west", "north", "north-east"};
        int i = (int) Math.round(angle / (Math.PI / 4));
        return names[Math.floorMod(i, 8)];
    }

    // -- Triangulating ------------------------------------------------------------------------------

    private void addBearing(Bearing b) {
        bearings.add(b);
        InkyClient.LOG.info("[EndPortalFinder] line {} from {}, {} heading {} degrees{}", bearings.size(),
            Math.round(b.x()), Math.round(b.z()), String.format(Locale.ROOT, "%.2f", Math.toDegrees(b.angle())), b.fromPortal() ? " (a portal opened)" : "");
        if (estimate != null && estimate.exact()) return;
        estimate = triangulate(bearings);
        if (estimate != null) {
            InkyClient.NOTIFICATIONS.push("EndPortalFinder: stronghold near " + estimate.x() + ", " + estimate.z()
                + " (lines agree to " + Math.round(estimate.spread()) + " blocks)", true);
            keepWaypoint();
        } else if (bearings.size() == 1) {
            InkyClient.NOTIFICATIONS.push("EndPortalFinder: one line taken. Move a couple of hundred blocks to the side and throw again", false);
        }
    }

    /**
     * Where the lines cross: the point with the least squared distance to all of them, then the
     * chunk corner near it that fits them best, since that is what the eyes aim at. Null when there
     * are too few lines, or they are too close to parallel to cross anywhere trustworthy.
     */
    static Estimate triangulate(List<Bearing> lines) {
        if (lines.size() < 2) return null;
        double a11 = 0, a12 = 0, a22 = 0, b1 = 0, b2 = 0;
        double minAngle = Math.PI, maxAngle = -Math.PI;
        for (Bearing l : lines) {
            double dx = Math.cos(l.angle()), dz = Math.sin(l.angle());
            // Projection onto the normal of the line: I - d d^T.
            double m11 = 1 - dx * dx, m12 = -dx * dz, m22 = 1 - dz * dz;
            a11 += m11; a12 += m12; a22 += m22;
            b1 += m11 * l.x() + m12 * l.z();
            b2 += m12 * l.x() + m22 * l.z();
        }
        double det = a11 * a22 - a12 * a12;
        // Near-parallel lines make this tiny: the crossing could be anywhere along them.
        if (Math.abs(det) < 1e-4 || !wideEnough(lines)) return null;
        double x = (a22 * b1 - a12 * b2) / det;
        double z = (a11 * b2 - a12 * b1) / det;
        if (!inFrontOfAll(lines, x, z)) return null;

        // Snap to the chunk corner that fits every line best.
        int bestX = 0, bestZ = 0;
        double bestCost = Double.MAX_VALUE;
        int cx = (int) Math.round(x / 16), cz = (int) Math.round(z / 16);
        for (int i = cx - 4; i <= cx + 4; i++) {
            for (int j = cz - 4; j <= cz + 4; j++) {
                double cost = cost(lines, i * 16, j * 16);
                if (cost < bestCost) { bestCost = cost; bestX = i * 16; bestZ = j * 16; }
            }
        }
        return new Estimate(bestX, bestZ, Math.sqrt(bestCost / lines.size()), false);
    }

    /** At least two lines two degrees apart: less than that and they barely cross. */
    private static boolean wideEnough(List<Bearing> lines) {
        for (int i = 0; i < lines.size(); i++) {
            for (int j = i + 1; j < lines.size(); j++) {
                double diff = Math.abs(Math.atan2(Math.sin(lines.get(i).angle() - lines.get(j).angle()),
                    Math.cos(lines.get(i).angle() - lines.get(j).angle())));
                if (diff > Math.toRadians(2) && diff < Math.toRadians(178)) return true;
            }
        }
        return false;
    }

    /** The stronghold is ahead of every throw, never behind. */
    private static boolean inFrontOfAll(List<Bearing> lines, double x, double z) {
        for (Bearing l : lines) {
            if ((x - l.x()) * Math.cos(l.angle()) + (z - l.z()) * Math.sin(l.angle()) < 0) return false;
        }
        return true;
    }

    /** Sum of squared distances from a point to every line. */
    private static double cost(List<Bearing> lines, double x, double z) {
        double sum = 0;
        for (Bearing l : lines) {
            double perp = -(x - l.x()) * Math.sin(l.angle()) + (z - l.z()) * Math.cos(l.angle());
            sum += perp * perp;
        }
        return sum;
    }

    private void keepWaypoint() {
        if (!waypoint.get() || estimate == null || mc.level == null) return;
        WaypointManager.INSTANCE.add("Stronghold", estimate.x(), estimate.exact() ? mc.player.getBlockY() : 30, estimate.z(), false);
    }

    // -- Frames -------------------------------------------------------------------------------------

    private void scanFrames() {
        frameBlocks.clear();
        filled = 0;
        for (BlockPos p : BlockScanner.scan(Math.min(128, mc.options.getEffectiveRenderDistance() * 16), b -> b == Blocks.END_PORTAL_FRAME)) {
            frameBlocks.add(p);
            if (mc.level.getBlockState(p).getValue(EndPortalFrameBlock.HAS_EYE)) filled++;
        }
        if (!frameBlocks.isEmpty() && (estimate == null || !estimate.exact())) {
            BlockPos first = frameBlocks.getFirst();
            estimate = new Estimate(first.getX(), first.getZ(), 0, true);
            keepWaypoint();
        }
    }

    // -- Drawing ------------------------------------------------------------------------------------

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null) return;
        Vec3 cam = ModuleManager.cameraPos();
        float[] c = RenderUtil.rgba(color.argb(), 0.8f);
        if (lines.get()) {
            double y = mc.player.getEyeY();
            for (Bearing b : bearings) {
                Vec3 from = new Vec3(b.x(), y, b.z());
                Vec3 to = from.add(Math.cos(b.angle()) * 4000, 0, Math.sin(b.angle()) * 4000);
                RenderUtil.line(event.getCollector(), event.getPoseStack(), from.subtract(cam), to.subtract(cam), c[0], c[1], c[2], c[3]);
            }
        }
        if (estimate != null) {
            // A tall beam over the guess, visible from far off.
            Vec3 base = new Vec3(estimate.x() + 0.5, mc.level.getMinY(), estimate.z() + 0.5);
            RenderUtil.line(event.getCollector(), event.getPoseStack(), base.subtract(cam), base.add(0, 400, 0).subtract(cam), c[0], c[1], c[2], 1f);
        }
        if (!frameBlocks.isEmpty()) {
            List<AABB> boxes = new ArrayList<>(frameBlocks.size());
            for (BlockPos p : frameBlocks) boxes.add(new AABB(p).move(-cam.x, -cam.y, -cam.z));
            RenderUtil.boxes(event.getCollector(), event.getPoseStack(), boxes, c[0], c[1], c[2], 1f);
        }
    }

    /** The label over the guess, or over the portal once it is found; called from the HUD layer. */
    public void renderLabels(GuiGraphicsExtractor g) {
        if (!isEnabled() || mc.player == null || (estimate == null && frameBlocks.isEmpty()) || !WorldToScreen.begin()) return;
        String text;
        Vec3 at;
        if (!frameBlocks.isEmpty()) {
            BlockPos first = frameBlocks.getFirst();
            at = Vec3.atCenterOf(first).add(0, 1.5, 0);
            int total = Math.min(12, frameBlocks.size());
            text = "End portal: " + filled + "/" + total + " eyes" + (filled < total ? ", " + (total - filled) + " more needed" : ", open");
        } else {
            at = new Vec3(estimate.x() + 0.5, mc.player.getEyeY(), estimate.z() + 0.5);
            double dist = Math.sqrt(mc.player.distanceToSqr(at.x, mc.player.getY(), at.z));
            text = (estimate.exact() ? "End portal " : "Stronghold ~") + estimate.x() + ", " + estimate.z() + "  " + Math.round(dist) + "m"
                + (estimate.exact() ? "" : "  ±" + Math.max(16, Math.round(estimate.spread())));
        }
        WorldToScreen.Point pt = WorldToScreen.project(at.x, at.y, at.z);
        if (pt == null) return;
        Font font = mc.font;
        int w = Draw.width(font, text) + 12, h = 14;
        int x = (int) pt.x() - w / 2, y = (int) pt.y() - h;
        Draw.shadow(g, x, y, w, h, 5, 4, 0x70000000);
        Draw.round(g, x, y, w, h, 5, (color.argb() & 0xFFFFFF) | 0xA0000000);
        Draw.round(g, x + 1, y + 1, w - 2, h - 2, 4, 0xF0121218);
        Draw.str(g, font, text, x + 6, y + 3, Palette.TEXT_HI);
    }

    @Override
    public String getInfo() {
        if (!frameBlocks.isEmpty()) return filled + "/12";
        return estimate != null ? estimate.x() + ", " + estimate.z() : bearings.isEmpty() ? null : bearings.size() + " line";
    }
}
