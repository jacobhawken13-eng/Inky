package dev.inky.client.module.modules.render;

import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.RenderUtil;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

public class ItemESP extends Module {

    public final NumberSetting<Float> range = register(new NumberSetting<>("Range", "Render range", 64f, 8f, 256f));
    public final ColorSetting color = register(new ColorSetting("Colour", "Box colour", 0xFFFFD859));

    public ItemESP() {
        super("ItemESP", "Highlights dropped items through walls", Category.RENDER);
    }

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;
        float pt = event.getTickDelta();
        Vec3 cam = ModuleManager.cameraPos();
        double rangeSq = range.asDouble() * range.asDouble();

        List<AABB> boxes = new ArrayList<>();
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof ItemEntity item)) continue;
            if (mc.player.distanceToSqr(entity) > rangeSq) continue;
            Vec3 lerp = item.getPosition(pt);
            boxes.add(item.getBoundingBox().inflate(0.08).move(
                lerp.x - item.getX() - cam.x, lerp.y - item.getY() - cam.y, lerp.z - item.getZ() - cam.z));
        }
        float[] c = RenderUtil.rgba(color.argb(), 1f);
        RenderUtil.boxes(event.getCollector(), event.getPoseStack(), boxes, c[0], c[1], c[2], c[3]);
    }
}
