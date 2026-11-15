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
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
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
 *
 * <p>Following Meteor's Nametags it can also show ping, game mode, and the player's armour and held
 * items with their durability.
 */
public class Nametags extends Module {

    public static Nametags INSTANCE;

    public final BooleanSetting players  = register(new BooleanSetting("Players", "Show tags on players", true));
    public final BooleanSetting health   = register(new BooleanSetting("Health", "Show health and absorption", true));
    public final BooleanSetting distance = register(new BooleanSetting("Distance", "Show distance in blocks", true));
    public final BooleanSetting ping     = register(new BooleanSetting("Ping", "Show the player's ping", true));
    public final BooleanSetting gameMode = register(new BooleanSetting("Game Mode", "Show S, C, A or SP for the player's game mode", false));
    public final BooleanSetting items    = register(new BooleanSetting("Items", "Show armour and held items above the tag", true));
    public final BooleanSetting durability = register(new BooleanSetting("Durability", "Show how much durability items have left, in percent", true));
    public final BooleanSetting effects  = register(new BooleanSetting("Effects",
        "Show the player's potion effects (strength, speed, fire resistance...), read from the effect swirls the server sends", true));
    public final NumberSetting<Float> scale = register(new NumberSetting<>("Scale", "Tag size multiplier", 1.0f, 0.5f, 2.0f));
    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range", "Furthest tag distance in blocks", 128, 16, 512));

    /** Vanilla tag text height in blocks (9 font units at 0.025 blocks each), plus its background. */
    private static final float VANILLA_TAG_BLOCKS = 0.26f;
    private static final int TAG_H = 14, PAD = 5, GAP = 5, ITEM = 12;
    private static final EquipmentSlot[] ITEM_SLOTS = {
        EquipmentSlot.MAINHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND
    };

    private record Tag(Player player, float x, float y, double dist, float scale) {}

    public Nametags() {
        super("Nametags", "Player tags with health and distance, visible through walls", Category.RENDER);
        INSTANCE = this;
        durability.visibleWhen(items::get);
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
            float s = Math.max(0.8f, Math.min(4f, VANILLA_TAG_BLOCKS * unitsPerBlock / TAG_H * 1.15f)) * scale.asFloat();
            tags.add(new Tag(p, (nx * 0.5f + 0.5f) * sw, (0.5f - ny * 0.5f) * sh, dist, s));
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
        float hp = p.getHealth(), absorb = p.getAbsorptionAmount(), max = Math.max(1f, p.getMaxHealth());
        String hpText = String.format(Locale.ROOT, "%.1f", hp + absorb);
        String distText = Math.round(t.dist()) + "m";

        PlayerInfo info = mc.getConnection() != null ? mc.getConnection().getPlayerInfo(p.getUUID()) : null;
        String modeText = gameMode.get() && info != null ? switch (info.getGameMode()) {
            case SURVIVAL -> "S";
            case CREATIVE -> "C";
            case ADVENTURE -> "A";
            case SPECTATOR -> "SP";
        } : null;
        int latency = info != null ? info.getLatency() : -1;
        String pingText = ping.get() && info != null ? latency + "ms" : null;

        boolean friend = FriendManager.INSTANCE.isFriend(p);
        int hpColour = hp / max > 0.66f ? Palette.SUCCESS : (hp / max > 0.33f ? Palette.WARN : Palette.DANGER);
        int pingColour = latency < 80 ? Palette.SUCCESS : (latency < 180 ? Palette.WARN : Palette.DANGER);

        int modeW = modeText != null ? Draw.width(font, modeText, Draw.Face.SM) + 6 + GAP : 0;
        int nameW = Draw.width(font, name);
        int hpW = health.get() ? GAP + Draw.width(font, hpText) : 0;
        int pingW = pingText != null ? GAP + 5 + Draw.width(font, pingText) : 0;
        int distW = distance.get() ? GAP + Draw.width(font, distText) : 0;
        int w = PAD * 2 + modeW + nameW + hpW + pingW + distW;
        int h = TAG_H + (health.get() ? 3 : 0);

        g.pose().pushMatrix();
        g.pose().translate(t.x(), t.y());
        g.pose().scale(t.scale(), t.scale());
        Draw.setUiScale(t.scale());
        int x = -w / 2, y = -h - 1;

        // Rim in the player's colour: green for friends, their team colour, or a faint neutral edge.
        int teamRgb = p.getTeamColor() & 0xFFFFFF;
        boolean team = teamRgb != 0xFFFFFF;
        int nameColour = friend ? Palette.SUCCESS : (team ? 0xFF000000 | teamRgb : Palette.TEXT_HI);
        Draw.shadow(g, x, y, w, h, 5, 4, 0x70000000);
        Draw.round(g, x, y, w, h, 5, friend || team ? (nameColour & 0xFFFFFF) | 0xA0000000 : 0x30FFFFFF);
        Draw.round(g, x + 1, y + 1, w - 2, h - 2, 4, 0xF0121218);

        int tx = x + PAD, ty = y + 3;
        if (modeText != null) {
            int mw = modeW - GAP;
            Draw.round(g, tx, y + 3, mw, 8, 3, 0x40000000 | (Palette.WARN & 0xFFFFFF));
            Draw.str(g, font, modeText, tx + 3, y + 4, Palette.WARN, Draw.Face.SM);
            tx += modeW;
        }
        Draw.str(g, font, name, tx, ty, nameColour);
        tx += nameW + GAP;
        if (health.get()) {
            Draw.str(g, font, hpText, tx, ty, absorb > 0 ? 0xFFFFC832 : hpColour);
            tx += hpW;
        }
        if (pingText != null) {
            Draw.dot(g, tx, ty + 2, 3, pingColour);
            Draw.str(g, font, pingText, tx + 5, ty, Palette.TEXT_MID);
            tx += pingW;
        }
        if (distance.get()) Draw.str(g, font, distText, tx, ty, Palette.TEXT_LO);

        // Health bar along the bottom, absorption in gold on top of it.
        if (health.get()) {
            int bx = x + PAD, bw = w - PAD * 2, by = y + h - 4;
            Draw.round(g, bx, by, bw, 2, 1, 0x30FFFFFF);
            int fill = Math.round(bw * Math.min(1f, hp / max));
            if (fill > 0) Draw.round(g, bx, by, fill, 2, 1, hpColour);
            int gold = Math.round(bw * Math.min(1f, absorb / max));
            if (gold > 0) Draw.round(g, bx, by, gold, 2, 1, 0xFFFFC832);
        }

        int above = effects.get() ? drawEffects(g, p, y) : y;
        if (items.get()) drawItems(g, font, p, above);
        g.pose().popMatrix();
    }

    private static final int EFFECT = 9;

    /**
     * The player's effects in a row above the tag, rimmed red when harmful. Beacon effects are
     * dimmed. Returns the top of the row, where the item tray goes.
     */
    private int drawEffects(GuiGraphicsExtractor g, Player p, int tagY) {
        List<net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>> seen = dev.inky.client.util.SeenEffects.of(p);
        if (seen.isEmpty()) return tagY;
        boolean ambient = dev.inky.client.util.SeenEffects.ambient(p);
        int cell = EFFECT + 3, rowW = seen.size() * cell + 3, rowH = EFFECT + 4;
        int x = -rowW / 2, y = tagY - rowH - 2;
        Draw.round(g, x, y, rowW, rowH, 3, 0xB0121218);
        int ix = x + 3;
        for (var effect : seen) {
            if (!effect.value().isBeneficial()) Draw.round(g, ix - 1, y + 1, EFFECT + 2, EFFECT + 2, 2, 0x90FF5050);
            g.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,
                net.minecraft.client.gui.Hud.getMobEffectSprite(effect), ix, y + 2, EFFECT, EFFECT, ambient ? 0.55f : 1f);
            ix += cell;
        }
        return y;
    }

    /** The player's equipment above the tag, on a tray, each with a durability bar. */
    private void drawItems(GuiGraphicsExtractor g, Font font, Player p, int tagY) {
        List<ItemStack> stacks = new ArrayList<>();
        for (EquipmentSlot slot : ITEM_SLOTS) {
            ItemStack stack = p.getItemBySlot(slot);
            if (!stack.isEmpty()) stacks.add(stack);
        }
        if (stacks.isEmpty()) return;

        boolean bars = durability.get();
        int cell = ITEM + 2, trayW = stacks.size() * cell + 4, trayH = ITEM + (bars ? 9 : 4);
        int tx = -trayW / 2, ty = tagY - trayH - 2;
        Draw.round(g, tx, ty, trayW, trayH, 4, 0xB0121218);

        int ix = tx + 3;
        for (ItemStack stack : stacks) {
            g.pose().pushMatrix();
            g.pose().translate(ix, ty + 2);
            g.pose().scale(ITEM / 16f, ITEM / 16f);
            g.item(stack, 0, 0);
            g.pose().popMatrix();
            if (stack.getCount() > 1) {
                g.pose().pushMatrix();
                g.pose().translate(ix + ITEM, ty + ITEM - 3);
                g.pose().scale(0.5f, 0.5f);
                String n = String.valueOf(stack.getCount());
                Draw.str(g, font, n, -Draw.width(font, n), 0, Palette.TEXT_HI);
                g.pose().popMatrix();
            }

            if (bars && stack.isDamageableItem()) {
                int maxDmg = Math.max(1, stack.getMaxDamage());
                float left = (maxDmg - stack.getDamageValue()) / (float) maxDmg;
                int colour = left > 0.6f ? Palette.SUCCESS : (left > 0.25f ? Palette.WARN : Palette.DANGER);
                int by = ty + ITEM + 3;
                Draw.fill(g, ix, by, ix + ITEM, by + 1, 0x30FFFFFF);
                Draw.fill(g, ix, by, ix + Math.max(1, Math.round(ITEM * left)), by + 1, colour);
                g.pose().pushMatrix();
                g.pose().translate(ix + ITEM / 2f, by + 2);
                g.pose().scale(0.5f, 0.5f);
                String pct = Math.round(left * 100) + "%";
                Draw.str(g, font, pct, -Draw.width(font, pct) / 2, 0, colour);
                g.pose().popMatrix();
            }
            ix += cell;
        }
    }
}
