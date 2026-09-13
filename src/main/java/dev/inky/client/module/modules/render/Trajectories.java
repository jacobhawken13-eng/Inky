package dev.inky.client.module.modules.render;

import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.RenderUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Predicts and draws the flight path of the held projectile, with a marker where it lands.
 *
 * <p>Uses the vanilla launch speed, drag and gravity for each projectile type and ray-casts each
 * step against blocks. The whole path is submitted as one batch; the old version submitted each
 * of up to 300 steps separately.
 */
public class Trajectories extends Module {

    private static final int MAX_STEPS = 200;

    public final ColorSetting pathColor    = register(new ColorSetting("Path Colour", "Flight path colour", 0xFF7C5CFF));
    public final ColorSetting landingColor = register(new ColorSetting("Landing Colour", "Landing marker colour", 0xFFFF6B6B));

    public Trajectories() {
        super("Trajectories", "Shows where your projectile will land", Category.RENDER);
    }

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;

        ItemStack held = mc.player.getMainHandItem();
        Item item = held.getItem();
        double speed, gravity;
        if (item == Items.BOW) {
            if (!mc.player.isUsingItem()) return;
            float f = mc.player.getTicksUsingItem() / 20f;
            f = (f * f + f * 2f) / 3f;
            if (f < 0.1f) return;
            speed = Math.min(f, 1f) * 3.0;
            gravity = 0.05;
        } else if (item == Items.TRIDENT) {
            if (!mc.player.isUsingItem()) return;
            speed = 2.5;
            gravity = 0.05;
        } else if (item == Items.SNOWBALL || item == Items.EGG || item == Items.ENDER_PEARL) {
            speed = 1.5;
            gravity = 0.03;
        } else {
            return;
        }

        float pt = event.getTickDelta();
        Vec3 cam = ModuleManager.cameraPos();
        Vec3 pos = mc.player.getEyePosition(pt).subtract(0, 0.1, 0);
        Vec3 vel = RenderUtil.viewVector(mc.player.getViewYRot(pt), mc.player.getViewXRot(pt)).scale(speed);

        List<Vec3> points = new ArrayList<>();
        points.add(pos.subtract(cam));
        Vec3 landing = null;

        for (int i = 0; i < MAX_STEPS; i++) {
            Vec3 next = pos.add(vel);
            var hit = mc.level.clip(new ClipContext(pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() != HitResult.Type.MISS) {
                landing = hit.getLocation();
                points.add(landing.subtract(cam));
                break;
            }
            points.add(next.subtract(cam));
            pos = next;
            vel = vel.scale(0.99).subtract(0, gravity, 0);
            if (pos.y < mc.level.getMinY() - 16) break;
        }
        if (points.size() < 2) return;

        List<Vec3> path = List.copyOf(points);
        float[] pc = RenderUtil.rgba(pathColor.argb(), 1f);
        RenderUtil.submitLines(event.getCollector(), event.getPoseStack(), false, (pose, buf) -> {
            for (int i = 1; i < path.size(); i++) {
                Vec3 a = path.get(i - 1), b = path.get(i);
                RenderUtil.segment(pose, buf, (float) a.x, (float) a.y, (float) a.z,
                        (float) b.x, (float) b.y, (float) b.z, pc[0], pc[1], pc[2], pc[3]);
            }
        });

        if (landing != null) {
            Vec3 l = landing.subtract(cam);
            float[] lc = RenderUtil.rgba(landingColor.argb(), 1f);
            RenderUtil.box(event.getCollector(), event.getPoseStack(),
                    new AABB(l.x - 0.15, l.y - 0.15, l.z - 0.15, l.x + 0.15, l.y + 0.15, l.z + 0.15),
                    lc[0], lc[1], lc[2], lc[3]);
        }
    }
}
