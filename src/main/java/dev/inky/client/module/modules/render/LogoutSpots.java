package dev.inky.client.module.modules.render;

import dev.inky.client.InkyClient;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Marks where players you could see left the server: a box where they stood, with their name,
 * health and how long ago they left. The mark goes away when they come back.
 *
 * <p>A player counts as having logged out when they vanish from the tab list within two seconds of
 * last being seen; walking out of range keeps them in the tab list, so that leaves no mark.
 */
public class LogoutSpots extends Module {

    public static LogoutSpots INSTANCE;

    public final BooleanSetting notify = register(new BooleanSetting("Notify", "Pop up a notification when a player logs out near you", true));
    public final ColorSetting color = register(new ColorSetting("Colour", "Box colour", 0xFFFF5C8A));

    /** How long after a player was last seen a logout still counts as theirs, in ticks. */
    private static final int GRACE = 40;

    private record Seen(String name, AABB box, float health, float maxHealth, long tick) {}
    private record Spot(String name, AABB box, float health, float maxHealth, long time) {}

    private final Map<UUID, Seen> seen = new HashMap<>();
    private final Map<UUID, Spot> spots = new LinkedHashMap<>();
    private long tick;

    public LogoutSpots() {
        super("LogoutSpots", "Marks where players logged out", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    protected void onDisable() {
        seen.clear();
        spots.clear();
    }

    @Override
    public void onWorldChanged() {
        seen.clear();
        spots.clear();
    }

    public void onEvent(TickEvent event) {
        var connection = mc.getConnection();
        if (mc.player == null || mc.level == null || connection == null) return;
        tick++;

        for (Player p : mc.level.players()) {
            if (p == mc.player) continue;
            seen.put(p.getUUID(), new Seen(p.getName().getString(), p.getBoundingBox(), p.getHealth(), p.getMaxHealth(), tick));
        }

        seen.entrySet().removeIf(e -> {
            Seen s = e.getValue();
            boolean online = connection.getPlayerInfo(e.getKey()) != null;
            if (!online && tick - s.tick() <= GRACE) {
                spots.put(e.getKey(), new Spot(s.name(), s.box(), s.health(), s.maxHealth(), System.currentTimeMillis()));
                if (notify.get()) {
                    InkyClient.NOTIFICATIONS.push(s.name() + " logged out at " + (int) Math.floor(s.box().getCenter().x)
                        + ", " + (int) Math.floor(s.box().minY) + ", " + (int) Math.floor(s.box().getCenter().z), false);
                }
                return true;
            }
            return tick - s.tick() > GRACE;
        });

        // Back on the server: the mark no longer tells you anything.
        spots.keySet().removeIf(id -> connection.getPlayerInfo(id) != null);
    }

    public void onEvent(RenderWorldEvent event) {
        if (spots.isEmpty()) return;
        Vec3 cam = ModuleManager.cameraPos();
        List<AABB> boxes = new ArrayList<>();
        for (Spot s : spots.values()) boxes.add(s.box().move(-cam.x, -cam.y, -cam.z));
        float[] c = RenderUtil.rgba(color.argb(), 1f);
        RenderUtil.boxes(event.getCollector(), event.getPoseStack(), boxes, c[0], c[1], c[2], c[3]);
    }

    // -- Labels -----------------------------------------------------------------------------------

    private static final int LABEL_H = 14, PAD = 5, GAP = 5;

    /** Draws a tag over each spot; called from the HUD layer. */
    public void renderLabels(GuiGraphicsExtractor g) {
        if (!isEnabled() || spots.isEmpty() || mc.player == null || !WorldToScreen.begin()) return;
        Vec3 cam = WorldToScreen.cameraPos();
        record Tag(Spot spot, WorldToScreen.Point point, double dist) {}
        List<Tag> tags = new ArrayList<>();
        for (Spot s : spots.values()) {
            Vec3 top = new Vec3(s.box().getCenter().x, s.box().maxY + 0.4, s.box().getCenter().z);
            WorldToScreen.Point pt = WorldToScreen.project(top.x, top.y, top.z);
            if (pt != null) tags.add(new Tag(s, pt, Math.sqrt(cam.distanceToSqr(top))));
        }
        tags.sort(Comparator.comparingDouble(Tag::dist).reversed());

        Font font = mc.font;
        float prevScale = Draw.currentPixelScale() / Draw.guiScale();
        try {
            for (Tag t : tags) drawTag(g, font, t.spot(), t.point(), t.dist());
        } finally {
            Draw.setUiScale(prevScale);
        }
    }

    private void drawTag(GuiGraphicsExtractor g, Font font, Spot s, WorldToScreen.Point pt, double dist) {
        String hp = String.format(Locale.ROOT, "%.1f", s.health());
        String ago = ago(System.currentTimeMillis() - s.time());
        String distText = Math.round(dist) + "m";
        String badge = "LOGGED OUT";
        int badgeW = Draw.width(font, badge, Draw.Face.SM) + 8;
        int w = PAD * 2 + badgeW + GAP + Draw.width(font, s.name()) + GAP + Draw.width(font, hp)
            + GAP + Draw.width(font, ago) + GAP + Draw.width(font, distText);
        float scale = 1f - 0.2f * (float) Math.max(0, Math.min(1, (dist - 16) / 80));
        int accent = color.argb();
        float frac = s.health() / Math.max(1f, s.maxHealth());
        int hpColour = frac > 0.66f ? Palette.SUCCESS : (frac > 0.33f ? Palette.WARN : Palette.DANGER);

        g.pose().pushMatrix();
        g.pose().translate(pt.x(), pt.y());
        g.pose().scale(scale, scale);
        Draw.setUiScale(scale);
        int x = -w / 2, y = -LABEL_H;
        Draw.shadow(g, x, y, w, LABEL_H, 5, 4, 0x70000000);
        Draw.round(g, x, y, w, LABEL_H, 5, 0xA0000000 | (accent & 0xFFFFFF));
        Draw.round(g, x + 1, y + 1, w - 2, LABEL_H - 2, 4, 0xF0121218);

        int tx = x + PAD, ty = y + 3;
        Draw.round(g, tx, y + 3, badgeW, 8, 3, 0x40000000 | (accent & 0xFFFFFF));
        Draw.str(g, font, badge, tx + 4, y + 4, accent, Draw.Face.SM);
        tx += badgeW + GAP;
        Draw.str(g, font, s.name(), tx, ty, Palette.TEXT_HI);
        tx += Draw.width(font, s.name()) + GAP;
        Draw.str(g, font, hp, tx, ty, hpColour);
        tx += Draw.width(font, hp) + GAP;
        Draw.str(g, font, ago, tx, ty, Palette.TEXT_MID);
        tx += Draw.width(font, ago) + GAP;
        Draw.str(g, font, distText, tx, ty, Palette.TEXT_LO);
        g.pose().popMatrix();
    }

    private static String ago(long ms) {
        long sec = ms / 1000;
        if (sec < 60) return sec + "s ago";
        if (sec < 3600) return sec / 60 + "m ago";
        return sec / 3600 + "h ago";
    }
}
