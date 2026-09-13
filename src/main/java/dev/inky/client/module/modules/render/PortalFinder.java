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

public class PortalFinder extends Module {

    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range", "Scan radius", 64, 8, 128));
    public final ColorSetting netherColor = register(new ColorSetting("Nether Colour", "Nether portal colour", 0xFFB064FF));
    public final ColorSetting endColor    = register(new ColorSetting("End Colour", "End portal colour", 0xFF4FE3C1));

    private final List<BlockPos> nether = new ArrayList<>();
    private final List<BlockPos> end = new ArrayList<>();
    private long lastScan;

    public PortalFinder() {
        super("PortalFinder", "Highlights nether and end portals", Category.RENDER);
    }

    @Override public void onWorldChanged() { nether.clear(); end.clear(); lastScan = 0; }

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;
        long now = System.currentTimeMillis();
        if (now - lastScan > 1000) {
            nether.clear();
            end.clear();
            for (BlockPos p : BlockScanner.scan(range.asInt(),
                    b -> b == Blocks.NETHER_PORTAL || b == Blocks.END_PORTAL || b == Blocks.END_PORTAL_FRAME)) {
                (mc.level.getBlockState(p).is(Blocks.NETHER_PORTAL) ? nether : end).add(p);
            }
            lastScan = now;
        }
        Vec3 cam = ModuleManager.cameraPos();
        draw(event, nether, netherColor, cam);
        draw(event, end, endColor, cam);
    }

    private void draw(RenderWorldEvent event, List<BlockPos> positions, ColorSetting color, Vec3 cam) {
        if (positions.isEmpty()) return;
        List<AABB> boxes = new ArrayList<>(positions.size());
        for (BlockPos p : positions) boxes.add(new AABB(p).move(-cam.x, -cam.y, -cam.z));
        float[] c = RenderUtil.rgba(color.argb(), 1f);
        RenderUtil.boxes(event.getCollector(), event.getPoseStack(), boxes, c[0], c[1], c[2], c[3]);
    }
}
