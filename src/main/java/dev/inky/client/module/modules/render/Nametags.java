package dev.inky.client.module.modules.render;

import dev.inky.client.core.FriendManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.module.modules.misc.StreamProof;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Player tags with health and distance, drawn by the client rather than the game.
 *
 * <p>Each tag is projected from the player's head to the screen with the frame's own camera
 * matrices and drawn with the HUD, so it goes through the StreamProof overlay like the rest of
 * the HUD. While streaming the vanilla tag is left untouched, so the captured frame looks like
 * vanilla, and this tag, at least as large and nearly opaque, covers it on your screen. Otherwise
 * the vanilla tag is hidden and this one replaces it.
 */
public class Nametags extends Module {

    public static Nametags INSTANCE;

    public final BooleanSetting players  = register(new BooleanSetting("Players", "Show tags on players", true));
    public final BooleanSetting health   = register(new BooleanSetting("Health", "Show health and absorption", true));
    public final BooleanSetting distance = register(new BooleanSetting("Distance", "Show distance in blocks", true));
    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range", "Furthest tag distance in blocks", 128, 16, 512));

    /** Vanilla tag text height in blocks (9 font units at 0.025 blocks each), plus its background. */
    private static final float VANILLA_TAG_BLOCKS = 0.26f;
    private static final int TAG_H = 13, PAD = 4, GAP = 5;

    private record Tag(Player player, float x, float y, double dist, float scale) {}

    public Nametags() {
        super("Nametags", "Player tags with health and distance, visible through walls", Category.RENDER);
        INSTANCE = this;
    }

    /** True when the vanilla tag should be hidden because this module draws its own. */
    public boolean hideVanilla(Entity entity) {
        return isEnabled() && players.get() && entity instanceof Player && entity != mc.player && !StreamProof.active();
    }

    /** Draws every visible tag. Called with the HUD's graphics, before the HUD is scaled. */
    public void renderTags(GuiGraphicsExtractor g) {
        if (!isEnabled() || !players.get() || mc.player == null || mc.level == null) return;
        var cam = mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        if (!cam.initialized) return;

        Matrix4f viewProj = new Matrix4f(cam.projectionMatrix).mul(cam.viewRotationMatrix);
        float projY = cam.projectionMatrix.m11();
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();

        List<Tag> tags = new ArrayList<>();
        for (Player p : mc.level.players()) {
            if (p == mc.player || !p.isAlive() || p.isSpectator()) continue;
            Vec3 pos = p.getPosition(partial);
            double dist = pos.distanceTo(cam.pos);
            if (dist > range.asInt()) continue;

            // Anchor where vanilla draws the tag: half a block above the head.
            Vector4f v = new Vector4f((float) (pos.x - cam.pos.x), (float) (pos.y + p.getBbHeight() + 0.5 - cam.pos.y),
                    (float) (pos.z - cam.pos.z), 1f);
            viewProj.transform(v);
            if (v.w <= 0.05f) continue; // behind the camera
            float nx = v.x / v.w, ny = v.y / v.w;
            if (Math.abs(nx) > 1.2f || Math.abs(ny) > 1.2f) continue;

            // GUI units per block at this depth, so the tag is never smaller than the vanilla one.
            float unitsPerBlock = projY * sh * 0.5f / v.w;
            float scale = Math.max(0.8f, Math.min(4f, VANILLA_TAG_BLOCKS * unitsPerBlock / TAG_H * 1.15f));
            tags.add(new Tag(p, (nx * 0.5f + 0.5f) * sw, (0.5f - ny * 0.5f) * sh, dist, scale));
        }
        if (tags.isEmpty()) return;
        tags.sort(Comparator.comparingDouble(Tag::dist).reversed()); // far first, so near tags sit on top

        Font font = mc.font;
        float prevScale = Draw.currentPixelScale() / Draw.guiScale();
        try {
            for (Tag t : tags) draw(g, font, t);
        } finally {
            Draw.setUiScale(prevScale);
        }
    }

    private void draw(GuiGraphicsExtractor g, Font font, Tag t) {
        Player p = t.player();
        String name = p.getName().getString();
        float hp = p.getHealth() + p.getAbsorptionAmount();
        String hpText = String.format(Locale.ROOT, "%.1f", hp);
        String distText = Math.round(t.dist()) + "m";

        int nameW = Draw.width(font, name);
        int hpW = health.get() ? GAP + Draw.width(font, hpText) : 0;
        int distW = distance.get() ? GAP + Draw.width(font, distText) : 0;
        int w = PAD * 2 + nameW + hpW + distW;

        g.pose().pushMatrix();
        g.pose().translate(t.x(), t.y());
        g.pose().scale(t.scale(), t.scale());
        Draw.setUiScale(t.scale());
        int x = -w / 2, y = -TAG_H - 1;
        Draw.round(g, x, y, w, TAG_H, 4, 0xEE101016);

        int tx = x + PAD;
        boolean friend = FriendManager.INSTANCE.isFriend(p);
        Draw.str(g, font, name, tx, y + 3, friend ? Palette.SUCCESS : Palette.TEXT_HI);
        tx += nameW + GAP;
        if (health.get()) {
            int colour = hp > 14 ? Palette.SUCCESS : (hp > 7 ? Palette.WARN : Palette.DANGER);
            Draw.str(g, font, hpText, tx, y + 3, colour);
            tx += hpW;
        }
        if (distance.get()) Draw.str(g, font, distText, tx, y + 3, Palette.TEXT_LO);
        g.pose().popMatrix();
    }
}
