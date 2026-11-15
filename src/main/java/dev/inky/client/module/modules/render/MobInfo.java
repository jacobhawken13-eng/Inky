package dev.inky.client.module.modules.render;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.util.WorldToScreen;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.animal.equine.Llama;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Tags over rideable animals and pets, with what the server sends about them anyway.
 *
 * <ul>
 *   <li><b>Horses, donkeys, mules, camels, llamas.</b> Movement speed, jump strength and max health
 *       are synced attributes (Attributes, setSyncable), sent to every client that can see the
 *       animal. Shown as blocks a second, blocks of jump height and hearts, each coloured by how
 *       close it is to the best a horse can have. A llama also shows its strength, which sets
 *       how many slots its chest has.</li>
 *   <li><b>Pets.</b> A tamed wolf, cat or parrot carries its owner's UUID in its synced data
 *       (TamableAnimal.DATA_OWNERUUID_ID); the name comes from the tab list when the owner is
 *       online. A horse's owner stays on the server.</li>
 * </ul>
 */
public class MobInfo extends Module {

    public static MobInfo INSTANCE;

    public final BooleanSetting horses = register(new BooleanSetting("Horses", "Speed, jump and health of horses, donkeys, mules, camels and llamas", true));
    public final BooleanSetting pets = register(new BooleanSetting("Pet Owners", "Who owns tamed wolves, cats and parrots", true));
    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range", "Furthest tag distance in blocks", 32, 8, 128));

    /** Blocks a second per point of movement speed for a ridden horse on flat ground. */
    private static final double SPEED_TO_BPS = 42.16;
    /** The best a bred horse can reach: 0.3375 speed, 1.0 jump strength, 30 health. */
    private static final double BEST_SPEED = 0.3375 * SPEED_TO_BPS, BEST_JUMP = jumpHeight(1.0), BEST_HEALTH = 30;
    private static final int LABEL_H = 14, PAD = 5, GAP = 5;

    public MobInfo() {
        super("MobInfo", "Horse speed, jump and health, and who owns pets", Category.RENDER);
        INSTANCE = this;
    }

    /** One part of a tag: text and its colour. */
    private record Part(String text, int colour) {}

    private record Tag(WorldToScreen.Point point, double dist, List<Part> parts) {}

    /** The tags, drawn with the HUD (HudLayer). */
    public void renderLabels(GuiGraphicsExtractor g) {
        if (!isEnabled() || mc.player == null || mc.level == null || !WorldToScreen.begin()) return;
        Vec3 cam = WorldToScreen.cameraPos();
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        List<Tag> tags = new ArrayList<>();
        double maxSq = (double) range.asInt() * range.asInt();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity living) || e == mc.player.getVehicle()) continue;
            Vec3 pos = e.getPosition(partial);
            double distSq = cam.distanceToSqr(pos);
            if (distSq > maxSq) continue;
            List<Part> parts = describe(living);
            if (parts.isEmpty()) continue;
            WorldToScreen.Point pt = WorldToScreen.project(pos.x, pos.y + e.getBbHeight() + 0.6, pos.z);
            if (pt != null) tags.add(new Tag(pt, Math.sqrt(distSq), parts));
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

    private List<Part> describe(LivingEntity e) {
        List<Part> parts = new ArrayList<>();
        if (horses.get() && e instanceof AbstractHorse horse) {
            double speed = horse.getAttributeValue(Attributes.MOVEMENT_SPEED) * SPEED_TO_BPS;
            double jump = jumpHeight(horse.getAttributeValue(Attributes.JUMP_STRENGTH));
            double health = horse.getMaxHealth();
            parts.add(new Part(horse.getName().getString(), horse.isTamed() ? Palette.TEXT_HI : Palette.TEXT_MID));
            parts.add(new Part(String.format(Locale.ROOT, "%.1f m/s", speed), quality(speed / BEST_SPEED)));
            parts.add(new Part(String.format(Locale.ROOT, "%.1f jump", jump), quality(jump / BEST_JUMP)));
            parts.add(new Part(String.format(Locale.ROOT, "%.0f hp", health), quality(health / BEST_HEALTH)));
            if (horse instanceof Llama llama) {
                parts.add(new Part("strength " + llama.getStrength() + " (" + llama.getStrength() * 3 + " slots)", quality(llama.getStrength() / 5.0)));
            }
            if (!horse.isTamed()) parts.add(new Part("wild", Palette.TEXT_LO));
            if (horse.isBaby()) parts.add(new Part("foal", Palette.TEXT_LO));
        }
        if (pets.get() && e instanceof TamableAnimal pet && pet.isTame() && pet.getOwnerReference() != null) {
            UUID owner = pet.getOwnerReference().getUUID();
            if (parts.isEmpty()) parts.add(new Part(pet.getName().getString(), Palette.TEXT_HI));
            parts.add(new Part("owner " + ownerName(owner), owner.equals(mc.player.getUUID()) ? Palette.SUCCESS : Palette.WARN));
        }
        return parts;
    }

    /** The owner's name from the tab list or the world, else the start of their UUID. */
    private String ownerName(UUID id) {
        var connection = mc.getConnection();
        var info = connection != null ? connection.getPlayerInfo(id) : null;
        if (info != null) return info.getProfile().name();
        var player = mc.level.getPlayerByUUID(id);
        if (player != null) return player.getName().getString();
        return id.toString().substring(0, 8) + " (offline)";
    }

    /** Green near the best a horse can have, then yellow, then red. */
    private static int quality(double ratio) {
        return ratio >= 0.85 ? Palette.SUCCESS : ratio >= 0.6 ? Palette.WARN : Palette.DANGER;
    }

    /**
     * How high a fully charged jump peaks, in blocks: the jump strength is the starting upward speed,
     * then each tick the horse moves, loses 0.08 to gravity and keeps 98% (LivingEntity.travelInAir).
     * A player's 0.42 gives the familiar 1.2522. The wiki's horse table, fitted to what a horse
     * could clear in older versions, reads a little lower.
     */
    static double jumpHeight(double strength) {
        double v = strength, y = 0;
        while (v > 0) {
            y += v;
            v = (v - 0.08) * 0.98;
        }
        return y;
    }

    private void draw(GuiGraphicsExtractor g, Font font, Tag t) {
        int w = PAD * 2 - GAP;
        for (Part p : t.parts()) w += Draw.width(font, p.text()) + GAP;
        float scale = 1f - 0.25f * (float) Math.max(0, Math.min(1, (t.dist() - 8) / 40));
        g.pose().pushMatrix();
        g.pose().translate(t.point().x(), t.point().y());
        g.pose().scale(scale, scale);
        Draw.setUiScale(scale);
        int x = -w / 2, y = -LABEL_H;
        Draw.shadow(g, x, y, w, LABEL_H, 5, 4, 0x70000000);
        Draw.round(g, x, y, w, LABEL_H, 5, 0x30FFFFFF);
        Draw.round(g, x + 1, y + 1, w - 2, LABEL_H - 2, 4, 0xF0121218);
        int tx = x + PAD;
        for (Part p : t.parts()) {
            Draw.str(g, font, p.text(), tx, y + 3, p.colour());
            tx += Draw.width(font, p.text()) + GAP;
        }
        g.pose().popMatrix();
    }
}
