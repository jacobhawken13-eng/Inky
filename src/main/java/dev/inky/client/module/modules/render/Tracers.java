package dev.inky.client.module.modules.render;

import dev.inky.client.core.FriendManager;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.RenderUtil;
import dev.inky.client.util.WorldToScreen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Lines from your feet to nearby entities, through walls, in configurable colours.
 *
 * <p>Offscreen style (as in Meteor) draws arrows around the middle of the screen pointing at
 * entities that are out of view, instead of lines. Distance Colours shades from red when close to
 * green when far.
 */
public class Tracers extends Module {

    public static Tracers INSTANCE;

    public enum Style { LINES, OFFSCREEN, BOTH }
    public enum Aim { FEET, BODY, HEAD }

    public final EnumSetting<Style> style = register(new EnumSetting<>("Style",
        "Lines through the world, arrows for entities out of view, or both", Style.LINES));
    public final EnumSetting<Aim> aim = register(new EnumSetting<>("Aim At", "Which part of the entity lines point to", Aim.BODY));
    public final BooleanSetting players = register(new BooleanSetting("Players", "Trace players", true));
    public final BooleanSetting mobs    = register(new BooleanSetting("Mobs", "Trace hostile and neutral mobs", false));
    public final BooleanSetting animals = register(new BooleanSetting("Animals", "Trace passive animals", false));
    public final BooleanSetting ignoreFriends = register(new BooleanSetting("Ignore Friends", "No tracers to friends", false));
    public final BooleanSetting showInvisible = register(new BooleanSetting("Show Invisible", "Trace invisible entities too", true));
    public final NumberSetting<Float> range = register(new NumberSetting<>("Range", "Trace range", 96f, 10f, 256f));
    public final NumberSetting<Float> opacity = register(new NumberSetting<>("Opacity", "Line opacity", 0.85f, 0.1f, 1f));
    public final NumberSetting<Integer> arrowDistance = register(new NumberSetting<>("Arrow Distance",
        "How far from the middle of the screen the arrows sit", 60, 20, 200));
    public final NumberSetting<Integer> arrowSize = register(new NumberSetting<>("Arrow Size", "Arrow size", 8, 4, 20));
    public final BooleanSetting blink = register(new BooleanSetting("Blink Arrows", "Arrows pulse", false));
    public final BooleanSetting distanceColors = register(new BooleanSetting("Distance Colours",
        "Red when close, green when far (friends keep their colour)", false));

    public final ColorSetting playerColor = register(new ColorSetting("Player Colour", "Line colour for players", 0xFFFF6B6B));
    public final ColorSetting friendColor = register(new ColorSetting("Friend Colour", "Line colour for friends", 0xFF5CE68C));
    public final ColorSetting mobColor    = register(new ColorSetting("Mob Colour", "Line colour for mobs", 0xFFFFB857));
    public final ColorSetting animalColor = register(new ColorSetting("Animal Colour", "Line colour for animals", 0xFFA6C8FF));

    public Tracers() {
        super("Tracers", "Draws lines from your feet to nearby entities", Category.RENDER);
        INSTANCE = this;
        aim.visibleWhen(() -> style.getValue() != Style.OFFSCREEN);
        arrowDistance.visibleWhen(() -> style.getValue() != Style.LINES);
        arrowSize.visibleWhen(() -> style.getValue() != Style.LINES);
        blink.visibleWhen(() -> style.getValue() != Style.LINES);
        playerColor.visibleWhen(() -> players.get() && !distanceColors.get());
        friendColor.visibleWhen(players::get);
        mobColor.visibleWhen(() -> mobs.get() && !distanceColors.get());
        animalColor.visibleWhen(() -> animals.get() && !distanceColors.get());
    }

    private record Segment(float x, float y, float z, int argb) {}

    private boolean include(LivingEntity living) {
        if (living == mc.player || !living.isAlive()) return false;
        if (mc.player.distanceToSqr(living) > range.asDouble() * range.asDouble()) return false;
        if (!showInvisible.get() && living.isInvisibleTo(mc.player)) return false;
        if (living instanceof Player) {
            if (!players.get()) return false;
            return !(ignoreFriends.get() && FriendManager.INSTANCE.isFriend(living));
        }
        return living instanceof Animal ? animals.get() : mobs.get();
    }

    private int colorFor(LivingEntity living) {
        if (living instanceof Player && FriendManager.INSTANCE.isFriend(living)) return friendColor.argb();
        if (distanceColors.get()) {
            float t = (float) Math.min(1.0, mc.player.distanceTo(living) / Math.min(64.0, range.asDouble()));
            int r = Math.round(255 * (1 - t)), g = Math.round(255 * t);
            return 0xFF000000 | (r << 16) | (g << 8) | 0x40;
        }
        if (living instanceof Player) return playerColor.argb();
        return living instanceof Animal ? animalColor.argb() : mobColor.argb();
    }

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null || style.getValue() == Style.OFFSCREEN) return;

        float pt = event.getTickDelta();
        Vec3 cam = ModuleManager.cameraPos();
        // Start at the player's feet (interpolated), a touch above the ground so it is not clipped.
        Vec3 origin = mc.player.getPosition(pt).add(0, 0.05, 0).subtract(cam);

        List<Segment> segments = new ArrayList<>();
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || !include(living)) continue;
            double h = switch (aim.getValue()) {
                case FEET -> 0.0;
                case BODY -> living.getBbHeight() * 0.5;
                case HEAD -> living.getEyeHeight();
            };
            Vec3 t = living.getPosition(pt).add(0, h, 0).subtract(cam);
            segments.add(new Segment((float) t.x, (float) t.y, (float) t.z, colorFor(living)));
        }
        if (segments.isEmpty()) return;

        List<Segment> snapshot = List.copyOf(segments);
        float ox = (float) origin.x, oy = (float) origin.y, oz = (float) origin.z;
        float alpha = opacity.asFloat();
        RenderUtil.submitLines(event.getCollector(), event.getPoseStack(), true, (pose, buf) -> {
            for (Segment s : snapshot) {
                float[] c = RenderUtil.rgba(s.argb(), alpha);
                RenderUtil.segment(pose, buf, ox, oy, oz, s.x(), s.y(), s.z(), c[0], c[1], c[2], c[3]);
            }
        });
    }

    /** Offscreen arrows, drawn with the HUD. Only for entities outside the view. */
    public void renderOffscreen(GuiGraphicsExtractor g) {
        if (!isEnabled() || style.getValue() == Style.LINES || mc.player == null || mc.level == null) return;
        if (!WorldToScreen.begin()) return;

        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        Vec3 cam = WorldToScreen.cameraPos();
        double yaw = Math.toRadians(ModuleManager.cameraYaw());
        double sin = Math.sin(yaw), cos = Math.cos(yaw);
        float cx = mc.getWindow().getGuiScaledWidth() / 2f, cy = mc.getWindow().getGuiScaledHeight() / 2f;
        int dist = arrowDistance.asInt(), size = arrowSize.asInt();
        float pulse = blink.get() ? 0.55f + 0.45f * (float) Math.sin(System.currentTimeMillis() / 160.0) : 1f;

        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || !include(living)) continue;
            Vec3 pos = living.getPosition(partial);
            if (WorldToScreen.project(pos.x, pos.y + living.getBbHeight() * 0.5, pos.z) != null) continue; // on screen

            double dx = pos.x - cam.x, dz = pos.z - cam.z;
            double forward = -dx * sin + dz * cos;
            double right = -dx * cos - dz * sin;
            float angle = (float) Math.atan2(right, forward); // 0 = straight ahead (up on screen)

            int argb = colorFor(living);
            int a = Math.round(((argb >>> 24) & 0xFF) * opacity.asFloat() * pulse);
            int color = (a << 24) | (argb & 0xFFFFFF);

            g.pose().pushMatrix();
            g.pose().translate(cx + (float) Math.sin(angle) * dist, cy - (float) Math.cos(angle) * dist);
            g.pose().rotate(angle);
            // A filled triangle pointing up, built from one-unit rows.
            for (int row = 0; row < size; row++) {
                int w = Math.max(1, (row + 1) / 2);
                g.fill(-w, -size / 2 + row, w, -size / 2 + row + 1, color);
            }
            g.pose().popMatrix();
        }
    }
}
