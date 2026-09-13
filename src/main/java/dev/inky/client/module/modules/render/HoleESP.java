package dev.inky.client.module.modules.render;

import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.RenderUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Highlights one-block holes that are safe to stand in during crystal fights.
 *
 * <p>The search runs twice a second, not every frame. Scanning the full radius per frame was
 * several thousand block lookups on the render thread at every frame, which alone cost a large
 * slice of the framerate.
 */
public class HoleESP extends Module {

    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range", "Search radius", 12, 4, 24));
    public final ColorSetting bedrockColor  = register(new ColorSetting("Bedrock Colour", "Fully bedrock holes", 0xFF5CE68C));
    public final ColorSetting obsidianColor = register(new ColorSetting("Obsidian Colour", "Holes with any obsidian", 0xFFA6C8FF));

    private final List<BlockPos> bedrock  = new ArrayList<>();
    private final List<BlockPos> obsidian = new ArrayList<>();
    private long lastScan;

    public HoleESP() {
        super("HoleESP", "Highlights safe holes nearby", Category.RENDER);
    }

    @Override public void onWorldChanged() { bedrock.clear(); obsidian.clear(); lastScan = 0; }

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;

        long now = System.currentTimeMillis();
        if (now - lastScan > 500) {
            scan();
            lastScan = now;
        }
        if (bedrock.isEmpty() && obsidian.isEmpty()) return;

        Vec3 cam = ModuleManager.cameraPos();
        float[] bc = RenderUtil.rgba(bedrockColor.argb(), 1f), oc = RenderUtil.rgba(obsidianColor.argb(), 1f);
        RenderUtil.boxes(event.getCollector(), event.getPoseStack(), toBoxes(bedrock, cam), bc[0], bc[1], bc[2], bc[3]);
        RenderUtil.boxes(event.getCollector(), event.getPoseStack(), toBoxes(obsidian, cam), oc[0], oc[1], oc[2], oc[3]);
    }

    private void scan() {
        bedrock.clear();
        obsidian.clear();
        BlockPos origin = mc.player.blockPosition();
        int r = range.asInt();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -4; dy <= 4; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    p.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                    if (!isHole(p)) continue;
                    (allBedrock(p) ? bedrock : obsidian).add(p.immutable());
                }
            }
        }
    }

    private static List<AABB> toBoxes(List<BlockPos> positions, Vec3 cam) {
        List<AABB> out = new ArrayList<>(positions.size());
        for (BlockPos p : positions) {
            out.add(new AABB(p.getX(), p.getY(), p.getZ(), p.getX() + 1, p.getY() + 0.1, p.getZ() + 1)
                    .move(-cam.x, -cam.y, -cam.z));
        }
        return out;
    }

    private boolean isHole(BlockPos pos) {
        if (!mc.level.getBlockState(pos).isAir()) return false;
        if (!mc.level.getBlockState(pos.above()).isAir()) return false;
        if (!safe(pos.below())) return false;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (!safe(pos.relative(d))) return false;
        }
        return true;
    }

    private boolean safe(BlockPos pos) {
        var s = mc.level.getBlockState(pos);
        return s.is(Blocks.BEDROCK) || s.is(Blocks.OBSIDIAN) || s.is(Blocks.CRYING_OBSIDIAN)
            || s.is(Blocks.RESPAWN_ANCHOR) || s.is(Blocks.ENDER_CHEST);
    }

    private boolean allBedrock(BlockPos pos) {
        if (!mc.level.getBlockState(pos.below()).is(Blocks.BEDROCK)) return false;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (!mc.level.getBlockState(pos.relative(d)).is(Blocks.BEDROCK)) return false;
        }
        return true;
    }
}
