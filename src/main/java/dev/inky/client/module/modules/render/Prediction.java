package dev.inky.client.module.modules.render;

import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.predict.MotionTracker;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.RenderUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws where the movement prediction expects players (and optionally mobs) to go over the next
 * ticks: the path of their feet and a box where they end up. The same prediction leads
 * KillAura's aim and BowAimbot's shots, so this shows what they are aiming at.
 */
public class Prediction extends Module {

    public final NumberSetting<Integer> ticks = register(new NumberSetting<>("Ticks", "How far ahead to predict, in ticks (20 = one second)", 15, 2, 40));
    public final BooleanSetting mobs = register(new BooleanSetting("Mobs", "Predict mobs as well as players", false));
    public final NumberSetting<Float> range = register(new NumberSetting<>("Range", "Furthest entity to predict", 48f, 8f, 128f));
    public final ColorSetting color = register(new ColorSetting("Colour", "Path and box colour", 0xFF6BD8FF));

    public Prediction() {
        super("Prediction", "Shows where players are about to move", Category.RENDER);
    }

    private record Drawn(List<Vec3> path, AABB end) {}

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;
        Vec3 cam = ModuleManager.cameraPos();
        float pt = event.getTickDelta();
        double rangeSq = range.asDouble() * range.asDouble();
        int n = ticks.asInt();

        List<Drawn> drawn = new ArrayList<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity) || e == mc.player || !e.isAlive()) continue;
            if (!(e instanceof Player) && !mobs.get()) continue;
            if (mc.player.distanceToSqr(e) > rangeSq || !MotionTracker.INSTANCE.tracked(e)) continue;
            List<Vec3> feet = MotionTracker.INSTANCE.predictPath(e, n);
            if (feet.isEmpty()) continue;
            // Start from where the entity is drawn this frame, so the path joins its feet.
            List<Vec3> path = new ArrayList<>();
            path.add(e.getPosition(pt).subtract(cam));
            for (Vec3 f : feet) path.add(f.subtract(cam));
            AABB end = MotionTracker.INSTANCE.predictBox(e, n).move(-cam.x, -cam.y, -cam.z);
            drawn.add(new Drawn(path, end));
        }
        if (drawn.isEmpty()) return;

        float[] c = RenderUtil.rgba(color.argb(), 1f);
        List<Drawn> snapshot = List.copyOf(drawn);
        RenderUtil.submitLines(event.getCollector(), event.getPoseStack(), true, (pose, buf) -> {
            for (Drawn d : snapshot) {
                for (int i = 1; i < d.path().size(); i++) {
                    Vec3 a = d.path().get(i - 1), b = d.path().get(i);
                    // Fades along the path: the further ahead, the less certain.
                    float alpha = c[3] * (1f - 0.7f * i / d.path().size());
                    RenderUtil.segment(pose, buf, (float) a.x, (float) a.y, (float) a.z,
                        (float) b.x, (float) b.y, (float) b.z, c[0], c[1], c[2], alpha);
                }
                RenderUtil.edges(pose, buf, d.end(), c[0], c[1], c[2], c[3] * 0.6f);
            }
        });
    }
}
