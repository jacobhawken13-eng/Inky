package dev.inky.client.module.modules.render;

import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.BlockScanner;
import dev.inky.client.util.RenderUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Highlights spawners, trial spawners and vaults through walls. */
public class BlockESP extends Module {

    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range", "Scan radius", 48, 8, 128));
    public final ColorSetting color = register(new ColorSetting("Colour", "Box colour", 0xFFC75CFF));

    private final List<BlockPos> cache = new ArrayList<>();
    private long lastScan;

    public BlockESP() {
        super("BlockESP", "Highlights spawners and vaults through walls", Category.RENDER);
    }

    @Override public void onWorldChanged() { cache.clear(); lastScan = 0; }

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;
        long now = System.currentTimeMillis();
        if (now - lastScan > 1000) {
            cache.clear();
            cache.addAll(BlockScanner.scan(range.asInt(), b -> b == Blocks.SPAWNER || b == Blocks.TRIAL_SPAWNER || b == Blocks.VAULT));
            lastScan = now;
        }
        if (cache.isEmpty()) return;
        Vec3 cam = ModuleManager.cameraPos();
        List<AABB> boxes = new ArrayList<>(cache.size());
        for (BlockPos p : cache) boxes.add(new AABB(p).move(-cam.x, -cam.y, -cam.z));
        float[] c = RenderUtil.rgba(color.argb(), 1f);
        RenderUtil.boxes(event.getCollector(), event.getPoseStack(), boxes, c[0], c[1], c[2], c[3]);
    }
}
