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
 *
 * <p>A server only sends entities within its tracking range (48 blocks on a default Spigot or
 * Paper server), however far you can see. Beyond that nothing arrives, so nothing can be drawn;
 * what can be done is to keep a fading "last seen" box where each one was when the server
 * stopped sending it.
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
    public final BooleanSetting lastSeen = register(new BooleanSetting("Last Seen",
        "When the server stops sending something because it went out of its range, keep a fading box where it was", true));
    public final NumberSetting<Integer> lastSeenTime = register(new NumberSetting<>("Last Seen Time",
        "Seconds a last-seen box stays", 60, 5, 600));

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
        lastSeenTime.visibleWhen(lastSeen::get);
    }

    // -- Last seen ---------------------------------------------------------------------------------

    private record Seen(java.util.UUID id, AABB box, int argb, double dist, boolean alive, long time) {}

    /** Everything drawn last tick, by entity id. */
    private java.util.Map<Integer, Seen> tracked = new java.util.HashMap<>();
    /** Out-of-range entities, by UUID, where they were last seen. */
    private final java.util.Map<java.util.UUID, Seen> gone = new java.util.LinkedHashMap<>();
    /** Closer than this when it vanished, it more likely died, despawned or was picked up. */
    private static final double OUT_OF_RANGE = 20;

    @Override
    protected void onDisable() {
        tracked.clear();
        gone.clear();
    }

    @Override
    public void onWorldChanged() {
        tracked.clear();
        gone.clear();
    }

    public void onEvent(dev.inky.client.event.events.TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        long now = System.currentTimeMillis();
        java.util.Map<Integer, Seen> current = new java.util.HashMap<>();
        if (lastSeen.get()) {
            for (Entity entity : mc.level.entitiesForRendering()) {
                if (entity == mc.player || !(entity instanceof LivingEntity living) || !typeAllowed(entity)) continue;
                // Monsters and the like despawn on their own far from players: one vanishing is no sign of range.
                if (entity instanceof net.minecraft.world.entity.Mob && !entity.getType().getCategory().isPersistent() && !entity.hasCustomName()) continue;
                double dist = mc.player.distanceTo(entity);
                boolean alive = living.isAlive() && living.getHealth() > 0 && living.deathTime == 0;
                current.put(entity.getId(), new Seen(entity.getUUID(), entity.getBoundingBox(), colorFor(entity, dist), dist, alive, now));
                gone.remove(entity.getUUID()); // back in range
            }
            // Gone since last tick while alive and far off: the server stopped sending it.
            for (var e : tracked.entrySet()) {
                if (current.containsKey(e.getKey())) continue;
                Seen s = e.getValue();
                if (s.alive() && s.dist() >= OUT_OF_RANGE) gone.put(s.id(), s);
            }
        }
        tracked = current;
        long life = lastSeenTime.asInt() * 1000L;
        gone.values().removeIf(s -> now - s.time() > life);
    }

    /** Last-seen boxes now drawn, for tests. */
    public int lastSeenCount() {
        return gone.size();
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
        if (lastSeen.get() && !gone.isEmpty()) {
            // Last-seen boxes: fainter, and fading out over their time.
            long now = System.currentTimeMillis();
            double life = lastSeenTime.asInt() * 1000.0;
            for (var s : gone.values()) {
                if (mc.player.distanceToSqr(s.box().getCenter()) > rangeSq) continue;
                float a = (float) Math.max(0.12, 0.55 * (1 - (now - s.time()) / life));
                targets.add(new Target(s.box().move(-cam.x, -cam.y, -cam.z), s.argb(), a));
            }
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
