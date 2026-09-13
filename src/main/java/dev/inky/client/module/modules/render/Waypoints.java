package dev.inky.client.module.modules.render;

import dev.inky.client.InkyClient;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.WaypointManager;
import dev.inky.client.core.WaypointManager.Waypoint;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.util.RenderUtil;
import dev.inky.client.util.WorldToScreen;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Shows saved waypoints through walls: a box and beam in the world, and a label with the distance.
 * Also records where you die. Add waypoints with the Add Waypoint key (N by default) or
 * {@code .waypoint add <name>}.
 */
public class Waypoints extends Module {

    public static Waypoints INSTANCE;

    public final BooleanSetting deathWaypoints = register(new BooleanSetting("Death Waypoints", "Save a waypoint where you die", true));
    public final BooleanSetting beacons  = register(new BooleanSetting("Beacons", "Box and beam at each waypoint, through walls", true));
    public final BooleanSetting distance = register(new BooleanSetting("Distance", "Show distance on labels", true));
    public final BooleanSetting coords   = register(new BooleanSetting("Coordinates", "Show coordinates on labels", false));
    public final NumberSetting<Integer> maxDistance = register(
        new NumberSetting<>("Max Distance", "Hide waypoints further than this; 0 shows all", 0, 0, 20000));

    private static final int LABEL_H = 13, PAD = 4, GAP = 5;
    private static final float BEAM_HEIGHT = 64f;

    private boolean wasDead;

    private record Label(Waypoint wp, WorldToScreen.Point point, double dist) {}

    public Waypoints() {
        super("Waypoints", "Saved locations shown through walls, plus your last death", Category.RENDER);
        INSTANCE = this;
        enable();
    }

    @Override public void onWorldChanged() { wasDead = false; }

    public void onEvent(TickEvent event) {
        if (mc.player == null) return;
        boolean dead = mc.player.isDeadOrDying();
        if (dead && !wasDead && deathWaypoints.get()) {
            BlockPos p = mc.player.blockPosition();
            WaypointManager.INSTANCE.add("Death", p.getX(), p.getY(), p.getZ(), true);
            InkyClient.NOTIFICATIONS.push("Death waypoint saved", false);
        }
        wasDead = dead;
    }

    private boolean inRange(Waypoint w, Vec3 from) {
        int max = maxDistance.asInt();
        return max <= 0 || from.distanceToSqr(w.x() + 0.5, w.y(), w.z() + 0.5) <= (double) max * max;
    }

    public void onEvent(RenderWorldEvent event) {
        if (!beacons.get() || mc.player == null) return;
        List<Waypoint> list = WaypointManager.INSTANCE.visibleInDimension();
        if (list.isEmpty()) return;
        Vec3 cam = ModuleManager.cameraPos();
        List<Waypoint> shown = new ArrayList<>();
        for (Waypoint w : list) if (inRange(w, cam)) shown.add(w);
        if (shown.isEmpty()) return;

        RenderUtil.submitLines(event.getCollector(), event.getPoseStack(), true, (pose, buf) -> {
            for (Waypoint w : shown) {
                float[] c = RenderUtil.rgba(w.color(), 1f);
                AABB box = new AABB(new BlockPos(w.x(), w.y(), w.z())).move(-cam.x, -cam.y, -cam.z);
                RenderUtil.edges(pose, buf, box, c[0], c[1], c[2], c[3]);
                float bx = (float) (w.x() + 0.5 - cam.x), bz = (float) (w.z() + 0.5 - cam.z);
                float by = (float) (w.y() + 1 - cam.y);
                RenderUtil.segment(pose, buf, bx, by, bz, bx, by + BEAM_HEIGHT, bz, c[0], c[1], c[2], c[3] * 0.6f);
            }
        });
    }

    /** Draws waypoint labels. Called with the HUD's graphics, before the HUD is scaled. */
    public void renderLabels(GuiGraphicsExtractor g) {
        if (!isEnabled() || mc.player == null || !WorldToScreen.begin()) return;
        List<Waypoint> list = WaypointManager.INSTANCE.visibleInDimension();
        if (list.isEmpty()) return;
        Vec3 cam = WorldToScreen.cameraPos();

        List<Label> labels = new ArrayList<>();
        for (Waypoint w : list) {
            if (!inRange(w, cam)) continue;
            double cx = w.x() + 0.5, cy = w.y() + 1.6, cz = w.z() + 0.5;
            WorldToScreen.Point p = WorldToScreen.project(cx, cy, cz);
            if (p == null) continue;
            labels.add(new Label(w, p, Math.sqrt(cam.distanceToSqr(cx, w.y() + 0.5, cz))));
        }
        if (labels.isEmpty()) return;
        labels.sort(Comparator.comparingDouble(Label::dist).reversed());

        Font font = mc.font;
        float prevScale = Draw.currentPixelScale() / Draw.guiScale();
        Draw.setUiScale(1f);
        try {
            for (Label l : labels) drawLabel(g, font, l);
        } finally {
            Draw.setUiScale(prevScale);
        }
    }

    private void drawLabel(GuiGraphicsExtractor g, Font font, Label l) {
        Waypoint w = l.wp();
        String name = w.name();
        String dist = distance.get() ? formatDistance(l.dist()) : null;
        String xyz = coords.get() ? w.x() + " " + w.y() + " " + w.z() : null;

        int dot = 5;
        int nameW = Draw.width(font, name);
        int distW = dist != null ? GAP + Draw.width(font, dist) : 0;
        int xyzW = xyz != null ? GAP + Draw.width(font, xyz) : 0;
        int width = PAD * 2 + dot + GAP + nameW + distW + xyzW;
        int x = Math.round(l.point().x() - width / 2f), y = Math.round(l.point().y() - LABEL_H);

        Draw.round(g, x, y, width, LABEL_H, 4, 0xE6101016);
        Draw.dot(g, x + PAD, y + (LABEL_H - dot) / 2, dot, w.color());
        int tx = x + PAD + dot + GAP;
        Draw.str(g, font, name, tx, y + 3, Palette.TEXT_HI);
        tx += nameW + GAP;
        if (dist != null) {
            Draw.str(g, font, dist, tx, y + 3, Palette.TEXT_MID);
            tx += distW;
        }
        if (xyz != null) Draw.str(g, font, xyz, tx, y + 3, Palette.TEXT_LO);
    }

    private static String formatDistance(double d) {
        return d >= 1000 ? String.format(Locale.ROOT, "%.1fkm", d / 1000.0) : Math.round(d) + "m";
    }
}
