package dev.inky.client.module.modules.render;

import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.RenderUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.TrappedChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Highlights containers through walls, as far out as the world is loaded.
 *
 * <p>Containers are block entities, and every loaded chunk keeps a list of its block entities. So
 * instead of scanning blocks (which capped the old range at 64), this reads those lists for each
 * chunk inside the range, which reaches the edge of your render distance at negligible cost.
 */
public class ChestESP extends Module {

    public final BooleanSetting chests   = register(new BooleanSetting("Chests", "Chests", true));
    public final BooleanSetting trapped  = register(new BooleanSetting("Trapped Chests", "Trapped chests", true));
    public final BooleanSetting barrels  = register(new BooleanSetting("Barrels", "Barrels", true));
    public final BooleanSetting shulkers = register(new BooleanSetting("Shulkers", "Shulker boxes", true));
    public final BooleanSetting enders   = register(new BooleanSetting("Ender Chests", "Ender chests", true));
    public final BooleanSetting fill     = register(new BooleanSetting("Fill", "Tint the box faces", false));
    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range", "Search radius in blocks, limited by render distance", 256, 16, 1024));

    public final ColorSetting chestColor   = register(new ColorSetting("Chest Colour", "Chest box colour", 0xFFFFC857));
    public final ColorSetting trappedColor = register(new ColorSetting("Trapped Colour", "Trapped chest box colour", 0xFFFF7A59));
    public final ColorSetting barrelColor  = register(new ColorSetting("Barrel Colour", "Barrel box colour", 0xFFC89B6B));
    public final ColorSetting shulkerColor = register(new ColorSetting("Shulker Colour", "Shulker box colour", 0xFFC08BFF));
    public final ColorSetting enderColor   = register(new ColorSetting("Ender Colour", "Ender chest box colour", 0xFF7B5CFF));

    private record Found(BlockPos pos, boolean fullBlock, ColorSetting color) {}

    private final List<Found> cache = new ArrayList<>();
    private long lastScan;

    public ChestESP() {
        super("ChestESP", "Highlights containers through walls", Category.RENDER);
        chestColor.visibleWhen(chests::get);
        trappedColor.visibleWhen(trapped::get);
        barrelColor.visibleWhen(barrels::get);
        shulkerColor.visibleWhen(shulkers::get);
        enderColor.visibleWhen(enders::get);
    }

    @Override public void onWorldChanged() { cache.clear(); lastScan = 0; }
    @Override protected void onSettingChanged() { lastScan = 0; }

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;

        long now = System.currentTimeMillis();
        if (now - lastScan > 750) {
            scan();
            lastScan = now;
        }
        if (cache.isEmpty()) return;

        Vec3 cam = ModuleManager.cameraPos();
        java.util.Map<ColorSetting, List<AABB>> groups = new java.util.LinkedHashMap<>();
        for (Found f : cache) {
            double x = f.pos().getX(), y = f.pos().getY(), z = f.pos().getZ();
            AABB box = f.fullBlock()
                ? new AABB(x, y, z, x + 1, y + 1, z + 1)
                : new AABB(x + 0.0625, y, z + 0.0625, x + 0.9375, y + 0.875, z + 0.9375);
            groups.computeIfAbsent(f.color(), k -> new ArrayList<>()).add(box.move(-cam.x, -cam.y, -cam.z));
        }

        boolean tint = fill.get();
        for (var e : groups.entrySet()) {
            float[] c = RenderUtil.rgba(e.getKey().argb(), 1f);
            List<AABB> boxes = List.copyOf(e.getValue());
            if (tint) {
                RenderUtil.submitFilled(event.getCollector(), event.getPoseStack(), true, (pose, buf) -> {
                    for (AABB b : boxes) RenderUtil.faces(pose, buf, b, c[0], c[1], c[2], c[3] * 0.18f);
                });
            }
            RenderUtil.boxes(event.getCollector(), event.getPoseStack(), boxes, c[0], c[1], c[2], c[3]);
        }
    }

    private void scan() {
        cache.clear();
        BlockPos center = mc.player.blockPosition();
        int r = range.asInt();
        long rSq = (long) r * r;
        int chunkR = Math.min(mc.options.getEffectiveRenderDistance(), (r >> 4) + 1);
        int pcx = center.getX() >> 4, pcz = center.getZ() >> 4;

        for (int cx = pcx - chunkR; cx <= pcx + chunkR; cx++) {
            for (int cz = pcz - chunkR; cz <= pcz + chunkR; cz++) {
                var chunk = mc.level.getChunk(cx, cz);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    ColorSetting color = classify(be);
                    if (color == null) continue;
                    BlockPos p = be.getBlockPos();
                    if (p.distSqr(center) > rSq) continue;
                    boolean full = be instanceof BarrelBlockEntity || be instanceof ShulkerBoxBlockEntity;
                    cache.add(new Found(p, full, color));
                }
            }
        }
    }

    private ColorSetting classify(BlockEntity be) {
        if (be instanceof TrappedChestBlockEntity) return trapped.get() ? trappedColor : null;
        if (be instanceof ChestBlockEntity)        return chests.get() ? chestColor : null;
        if (be instanceof EnderChestBlockEntity)   return enders.get() ? enderColor : null;
        if (be instanceof BarrelBlockEntity)       return barrels.get() ? barrelColor : null;
        if (be instanceof ShulkerBoxBlockEntity)   return shulkers.get() ? shulkerColor : null;
        return null;
    }
}
