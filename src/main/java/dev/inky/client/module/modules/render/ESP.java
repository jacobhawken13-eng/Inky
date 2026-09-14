package dev.inky.client.module.modules.render;

import dev.inky.client.core.FriendManager;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.TargetTracker;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.RenderUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Boxes around entities, through walls, in configurable colours.
 *
 * <p>Ideas from Meteor's ESP: colour by type, by health or by distance; highlight the current
 * combat target; fade boxes out when an entity is right next to you; dropped items and end
 * crystals as well as mobs.
 */
public class ESP extends Module {

    public enum BoxMode { OUTLINE, FILLED, BOTH, CORNERS }
    public enum ColorMode { TYPE, HEALTH, DISTANCE }

    public final EnumSetting<BoxMode> boxMode = register(new EnumSetting<>("Box Mode", "How to draw the box", BoxMode.OUTLINE));
    public final EnumSetting<ColorMode> colorMode = register(new EnumSetting<>("Colour Mode",
        "Colour by entity type, by health (green to red) or by distance (red close, green far)", ColorMode.TYPE));
    public final BooleanSetting players = register(new BooleanSetting("Players", "Show players", true));
    public final BooleanSetting mobs    = register(new BooleanSetting("Mobs", "Show hostile and neutral mobs", true));
    public final BooleanSetting animals = register(new BooleanSetting("Animals", "Show passive animals", false));
    public final BooleanSetting items   = register(new BooleanSetting("Items", "Show dropped items", false));
    public final BooleanSetting crystals = register(new BooleanSetting("Crystals", "Show end crystals", false));
    public final BooleanSetting showInvisible = register(new BooleanSetting("Show Invisible", "Box invisible entities too", true));
    public final BooleanSetting highlightTarget = register(new BooleanSetting("Highlight Target",
        "Draw your current combat target in the target colour", true));
    public final BooleanSetting throughWalls = register(new BooleanSetting("Through Walls", "Draw over terrain", true));
    public final NumberSetting<Float> fillAlpha = register(new NumberSetting<>("Fill Opacity", "Filled-face opacity", 0.22f, 0.05f, 0.8f));
    public final NumberSetting<Float> fadeDistance = register(new NumberSetting<>("Fade Distance",
        "Boxes fade out when closer than this many blocks (0 = never)", 2f, 0f, 8f));
    public final NumberSetting<Float> range = register(new NumberSetting<>("Range", "Render range", 64f, 10f, 256f));

    public final ColorSetting playerColor  = register(new ColorSetting("Player Colour", "Box colour for players", 0xFFFF6B6B));
    public final ColorSetting friendColor  = register(new ColorSetting("Friend Colour", "Box colour for friends", 0xFF5CE68C));
    public final ColorSetting hostileColor = register(new ColorSetting("Mob Colour", "Box colour for mobs", 0xFFFFB857));
    public final ColorSetting passiveColor = register(new ColorSetting("Animal Colour", "Box colour for animals", 0xFFA6C8FF));
    public final ColorSetting itemColor    = register(new ColorSetting("Item Colour", "Box colour for dropped items", 0xFFE0E0E0));
    public final ColorSetting crystalColor = register(new ColorSetting("Crystal Colour", "Box colour for end crystals", 0xFFD66BFF));
    public final ColorSetting targetColor  = register(new ColorSetting("Target Colour", "Box colour for your combat target", 0xFFFFFFFF));

    public ESP() {
        super("ESP", "Draws boxes around entities through walls", Category.RENDER);
        friendColor.visibleWhen(players::get);
        playerColor.visibleWhen(() -> players.get() && colorMode.getValue() == ColorMode.TYPE);
        hostileColor.visibleWhen(() -> mobs.get() && colorMode.getValue() == ColorMode.TYPE);
        passiveColor.visibleWhen(() -> animals.get() && colorMode.getValue() == ColorMode.TYPE);
        itemColor.visibleWhen(items::get);
        crystalColor.visibleWhen(crystals::get);
        targetColor.visibleWhen(highlightTarget::get);
        fillAlpha.visibleWhen(() -> boxMode.getValue() == BoxMode.FILLED || boxMode.getValue() == BoxMode.BOTH);
    }

    private record Target(AABB box, int argb, float alpha) {}

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;

        float pt = event.getTickDelta();
        Vec3 cam = ModuleManager.cameraPos();
        double rangeSq = range.asDouble() * range.asDouble();
        LivingEntity target = highlightTarget.get() ? TargetTracker.get() : null;
        double fade = fadeDistance.asDouble();

        List<Target> targets = new ArrayList<>();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity == mc.player || !entity.isAlive()) continue;
            double distSq = mc.player.distanceToSqr(entity);
            if (distSq > rangeSq) continue;
            if (!typeAllowed(entity)) continue;
            if (!showInvisible.get() && entity.isInvisibleTo(mc.player)) continue;

            float alpha = 1f;
            if (fade > 0) {
                double d = Math.sqrt(distSq);
                if (d < fade) alpha = (float) Math.max(0.15, d / fade);
            }
            Vec3 lerp = entity.getPosition(pt);
            AABB box = entity.getBoundingBox().move(
                lerp.x - entity.getX() - cam.x, lerp.y - entity.getY() - cam.y, lerp.z - entity.getZ() - cam.z);
            int argb = entity == target ? targetColor.argb() : colorFor(entity, Math.sqrt(distSq));
            targets.add(new Target(box, argb, alpha));
        }
        if (targets.isEmpty()) return;

        List<Target> snapshot = List.copyOf(targets);
        boolean through = throughWalls.get();
        BoxMode mode = boxMode.getValue();
        float fill = fillAlpha.asFloat();

        if (mode == BoxMode.FILLED || mode == BoxMode.BOTH) {
            RenderUtil.submitFilled(event.getCollector(), event.getPoseStack(), through, (pose, buf) -> {
                for (Target t : snapshot) {
                    float[] c = RenderUtil.rgba(t.argb(), fill * t.alpha());
                    RenderUtil.faces(pose, buf, t.box(), c[0], c[1], c[2], c[3]);
                }
            });
        }
        if (mode != BoxMode.FILLED) {
            boolean corners = mode == BoxMode.CORNERS;
            RenderUtil.submitLines(event.getCollector(), event.getPoseStack(), through, (pose, buf) -> {
                for (Target t : snapshot) {
                    float[] c = RenderUtil.rgba(t.argb(), t.alpha());
                    if (corners) RenderUtil.corners(pose, buf, t.box(), c[0], c[1], c[2], c[3]);
                    else         RenderUtil.edges(pose, buf, t.box(), c[0], c[1], c[2], c[3]);
                }
            });
        }
    }

    private boolean typeAllowed(Entity e) {
        if (e instanceof ItemEntity) return items.get();
        if (e instanceof EndCrystal) return crystals.get();
        if (!(e instanceof LivingEntity)) return false;
        if (e instanceof Player) return players.get();
        if (e instanceof Animal) return animals.get();
        return mobs.get();
    }

    private int colorFor(Entity e, double dist) {
        if (e instanceof ItemEntity) return itemColor.argb();
        if (e instanceof EndCrystal) return crystalColor.argb();
        if (e instanceof Player && FriendManager.INSTANCE.isFriend(e)) return friendColor.argb();
        switch (colorMode.getValue()) {
            case HEALTH -> {
                LivingEntity living = (LivingEntity) e;
                float t = Math.clamp(living.getHealth() / Math.max(1f, living.getMaxHealth()), 0f, 1f);
                return gradient(t);
            }
            case DISTANCE -> {
                return gradient((float) Math.min(1.0, dist / Math.min(64.0, range.asDouble())));
            }
            default -> { }
        }
        if (e instanceof Player) return playerColor.argb();
        if (e instanceof Animal) return passiveColor.argb();
        return hostileColor.argb();
    }

    /** Red at 0, yellow at 0.5, green at 1. */
    private static int gradient(float t) {
        int r = t < 0.5f ? 255 : Math.round(255 * (1 - t) * 2);
        int g = t < 0.5f ? Math.round(255 * t * 2) : 255;
        return 0xFF000000 | (r << 16) | (g << 8) | 0x40;
    }
}
