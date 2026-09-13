package dev.inky.client.module.modules.render;

import dev.inky.client.core.FriendManager;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.RenderUtil;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Lines from your feet to nearby entities, through walls, in configurable colours. */
public class Tracers extends Module {

    public final BooleanSetting players = register(new BooleanSetting("Players", "Trace players", true));
    public final BooleanSetting mobs    = register(new BooleanSetting("Mobs", "Trace mobs", false));
    public final NumberSetting<Float> range = register(new NumberSetting<>("Range", "Trace range", 96f, 10f, 256f));
    public final NumberSetting<Float> opacity = register(new NumberSetting<>("Opacity", "Line opacity", 0.85f, 0.1f, 1f));

    public final ColorSetting playerColor = register(new ColorSetting("Player Colour", "Line colour for players", 0xFFFF6B6B));
    public final ColorSetting friendColor = register(new ColorSetting("Friend Colour", "Line colour for friends", 0xFF5CE68C));
    public final ColorSetting mobColor    = register(new ColorSetting("Mob Colour", "Line colour for mobs", 0xFFFFB857));

    public Tracers() {
        super("Tracers", "Draws lines from your feet to nearby entities", Category.RENDER);
        playerColor.visibleWhen(players::get);
        friendColor.visibleWhen(players::get);
        mobColor.visibleWhen(mobs::get);
    }

    private record Segment(float x, float y, float z, int argb) {}

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;

        float pt = event.getTickDelta();
        Vec3 cam = ModuleManager.cameraPos();
        // Start at the player's feet (interpolated), a touch above the ground so it is not clipped.
        Vec3 origin = mc.player.getPosition(pt).add(0, 0.05, 0).subtract(cam);
        double rangeSq = range.asDouble() * range.asDouble();

        List<Segment> segments = new ArrayList<>();
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || entity == mc.player || !living.isAlive()) continue;
            if (mc.player.distanceToSqr(entity) > rangeSq) continue;
            boolean isPlayer = entity instanceof Player;
            if (isPlayer ? !players.get() : !mobs.get()) continue;

            Vec3 t = living.getPosition(pt).add(0, living.getBbHeight() * 0.5, 0).subtract(cam);
            int argb = isPlayer ? (FriendManager.INSTANCE.isFriend(living) ? friendColor.argb() : playerColor.argb()) : mobColor.argb();
            segments.add(new Segment((float) t.x, (float) t.y, (float) t.z, argb));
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
}
