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
    public final NumberSetting<Float> scale = register(new NumberSetting<>("Scale", "Tag size multiplier", 1.0f, 0.5f, 2.0f));
    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range", "Furthest tag distance in blocks", 128, 16, 512));

    /** Vanilla tag text height in blocks (9 font units at 0.025 blocks each), plus its background. */
    private static final float VANILLA_TAG_BLOCKS = 0.26f;
    private static final int TAG_H = 13, PAD = 4, GAP = 5, ITEM = 12;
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
        float hp = p.getHealth() + p.getAbsorptionAmount();
        String hpText = String.format(Locale.ROOT, "%.1f", hp);
        String distText = Math.round(t.dist()) + "m";

        PlayerInfo info = mc.getConnection() != null ? mc.getConnection().getPlayerInfo(p.getUUID()) : null;
        String modeText = gameMode.get() && info != null ? switch (info.getGameMode()) {
            case SURVIVAL -> "S";
            case CREATIVE -> "C";
            case ADVENTURE -> "A";
            case SPECTATOR -> "SP";
        } : null;
        String pingText = ping.get() && info != null ? info.getLatency() + "ms" : null;

        int nameW = Draw.width(font, name);
        int modeW = modeText != null ? Draw.width(font, modeText) + GAP : 0;
        int hpW = health.get() ? GAP + Draw.width(font, hpText) : 0;
        int pingW = pingText != null ? GAP + Draw.width(font, pingText) : 0;
        int distW = distance.get() ? GAP + Draw.width(font, distText) : 0;
        int w = PAD * 2 + modeW + nameW + hpW + pingW + distW;

        g.pose().pushMatrix();
        g.pose().translate(t.x(), t.y());
        g.pose().scale(t.scale(), t.scale());
        Draw.setUiScale(t.scale());
        int x = -w / 2, y = -TAG_H - 1;
        Draw.round(g, x, y, w, TAG_H, 4, 0xEE101016);

        int tx = x + PAD;
        if (modeText != null) {
            Draw.str(g, font, modeText, tx, y + 3, Palette.WARN);
            tx += modeW;
        }
        boolean friend = FriendManager.INSTANCE.isFriend(p);
        Draw.str(g, font, name, tx, y + 3, friend ? Palette.SUCCESS : Palette.TEXT_HI);
        tx += nameW + GAP;
        if (health.get()) {
            int colour = hp > 14 ? Palette.SUCCESS : (hp > 7 ? Palette.WARN : Palette.DANGER);
            Draw.str(g, font, hpText, tx, y + 3, colour);
            tx += hpW;
        }
        if (pingText != null) {
            Draw.str(g, font, pingText, tx, y + 3, 0xFF6BD8FF);
            tx += pingW;
        }
        if (distance.get()) Draw.str(g, font, distText, tx, y + 3, Palette.TEXT_LO);

        if (items.get()) drawItems(g, font, p, y);
        g.pose().popMatrix();
    }

    /** A centred row of the player's non-empty equipment above the tag, with durability percentages. */
    private void drawItems(GuiGraphicsExtractor g, Font font, Player p, int tagY) {
        List<ItemStack> stacks = new ArrayList<>();
        for (EquipmentSlot slot : ITEM_SLOTS) {
            ItemStack stack = p.getItemBySlot(slot);
            if (!stack.isEmpty()) stacks.add(stack);
        }
        if (stacks.isEmpty()) return;

        int rowW = stacks.size() * ITEM;
        int ix = -rowW / 2;
        int iy = tagY - ITEM - (durability.get() ? 7 : 2);
        for (ItemStack stack : stacks) {
            g.pose().pushMatrix();
            g.pose().translate(ix, iy);
            g.pose().scale(0.7f, 0.7f);
            g.item(stack, 0, 0);
            g.pose().popMatrix();

            if (durability.get() && stack.isDamageableItem()) {
                int max = stack.getMaxDamage();
                int pct = Math.round(100f * (max - stack.getDamageValue()) / Math.max(1, max));
                int colour = pct > 60 ? Palette.SUCCESS : (pct > 25 ? Palette.WARN : Palette.DANGER);
                g.pose().pushMatrix();
                g.pose().translate(ix + ITEM / 2f, iy + ITEM - 1);
                g.pose().scale(0.5f, 0.5f);
                String text = pct + "%";
                Draw.str(g, font, text, -Draw.width(font, text) / 2, 0, colour);
                g.pose().popMatrix();
            }
            ix += ITEM;
        }
    }
}
