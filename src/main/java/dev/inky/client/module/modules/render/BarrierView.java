package dev.inky.client.module.modules.render;

import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.BlockScanner;
import dev.inky.client.util.RenderUtil;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Shows barrier blocks, which are invisible unless you hold one in creative.
 *
 * <p>They are drawn as a see-through red surface: only the faces that are not against another
 * barrier, outlined round their edges, so a wall or a whole arena of barriers reads as one pane
 * rather than a grid of little boxes. Light blocks and structure voids, invisible the same way, can
 * be shown too, in their own colours. The client has these blocks like any other; nothing is sent.
 */
public class BarrierView extends Module {

    public static BarrierView INSTANCE;

    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range", "Show them this far away", 48, 8, 128));
    public final BooleanSetting throughWalls = register(new BooleanSetting("Through Walls",
        "See them through other blocks too, to find hidden walls and arenas", false));
    public final ColorSetting color = register(new ColorSetting("Colour", "Barrier colour", 0xFFFF4545));
    public final NumberSetting<Float> fill = register(new NumberSetting<>("Fill", "How solid the faces look", 0.22f, 0f, 0.8f));
    public final BooleanSetting lightBlocks = register(new BooleanSetting("Light Blocks", "Show invisible light blocks too, in yellow", false));
    public final BooleanSetting structureVoids = register(new BooleanSetting("Structure Voids", "Show structure voids too, in cyan", false));
    public final NumberSetting<Integer> maxBlocks = register(new NumberSetting<>("Max Blocks", "Most shown at once, nearest first", 20000, 500, 100000));

    /** One kind of invisible block and what it looks like here. */
    private record Kind(Block block, float r, float g, float b) {}

    /** Surfaces made at the last scan, in world coordinates: quads of 4 corners, and edges of 2. */
    private record Mesh(float[] quads, int quadCount, float[] lines, int lineCount, float r, float g, float b) {}

    private List<Mesh> meshes = List.of();
    private int shown;
    private long lastScan;

    public BarrierView() {
        super("BarrierView", "Shows invisible barrier blocks (and light blocks and structure voids if you want)", Category.RENDER);
        INSTANCE = this;
    }

    @Override public void onWorldChanged() { meshes = List.of(); lastScan = 0; }

    @Override protected void onEnable() { lastScan = 0; }

    public int shown() { return shown; }

    private List<Kind> kinds() {
        List<Kind> out = new ArrayList<>();
        float[] c = RenderUtil.rgba(color.argb(), 1f);
        out.add(new Kind(Blocks.BARRIER, c[0], c[1], c[2]));
        if (lightBlocks.get()) out.add(new Kind(Blocks.LIGHT, 1f, 0.85f, 0.25f));
        if (structureVoids.get()) out.add(new Kind(Blocks.STRUCTURE_VOID, 0.3f, 0.9f, 1f));
        return out;
    }

    /** Finds them again: twice a second, reading only chunk sections that hold any. */
    private void rescan() {
        List<Mesh> out = new ArrayList<>();
        int total = 0;
        BlockPos me = mc.player.blockPosition();
        for (Kind k : kinds()) {
            List<BlockPos> found = BlockScanner.scan(range.asInt(), b -> b == k.block());
            if (found.size() > maxBlocks.asInt()) {
                found.sort(Comparator.comparingDouble(p -> p.distSqr(me)));
                found = found.subList(0, maxBlocks.asInt());
            }
            total += found.size();
            if (!found.isEmpty()) out.add(mesh(found, k));
        }
        meshes = out;
        shown = total;
    }

    /**
     * The outside of a set of blocks: a quad for every face with no block of the set in front of it,
     * and a line along every edge where that surface stops, so flat runs of faces join up.
     */
    private static Mesh mesh(List<BlockPos> blocks, Kind k) {
        LongOpenHashSet set = new LongOpenHashSet(blocks.size() * 2);
        for (BlockPos p : blocks) set.add(p.asLong());
        FloatList quads = new FloatList(), lines = new FloatList();
        for (BlockPos p : blocks) {
            for (Direction d : Direction.values()) {
                if (set.contains(p.relative(d).asLong())) continue; // inside: against another one
                float[] c = faceCorners(p, d);
                quads.add(c);
                // Each of the face's four edges, unless the same surface carries on past it.
                for (int e = 0; e < 4; e++) {
                    Direction along = edgeDirection(d, e);
                    BlockPos next = p.relative(along);
                    boolean continues = set.contains(next.asLong()) && !set.contains(next.relative(d).asLong());
                    if (continues) continue;
                    int a = e, b = (e + 1) % 4;
                    lines.add(c[a * 3], c[a * 3 + 1], c[a * 3 + 2], c[b * 3], c[b * 3 + 1], c[b * 3 + 2]);
                }
            }
        }
        return new Mesh(quads.array(), quads.size() / 12, lines.array(), lines.size() / 6, k.r(), k.g(), k.b());
    }

    /** The four corners of a block's face, in order round it, a hair outside so it does not flicker. */
    private static float[] faceCorners(BlockPos p, Direction d) {
        float x = p.getX(), y = p.getY(), z = p.getZ(), o = 0.002f;
        return switch (d) {
            case DOWN  -> new float[] {x, y - o, z,  x + 1, y - o, z,  x + 1, y - o, z + 1,  x, y - o, z + 1};
            case UP    -> new float[] {x, y + 1 + o, z,  x, y + 1 + o, z + 1,  x + 1, y + 1 + o, z + 1,  x + 1, y + 1 + o, z};
            case NORTH -> new float[] {x, y, z - o,  x, y + 1, z - o,  x + 1, y + 1, z - o,  x + 1, y, z - o};
            case SOUTH -> new float[] {x, y, z + 1 + o,  x + 1, y, z + 1 + o,  x + 1, y + 1, z + 1 + o,  x, y + 1, z + 1 + o};
            case WEST  -> new float[] {x - o, y, z,  x - o, y, z + 1,  x - o, y + 1, z + 1,  x - o, y + 1, z};
            case EAST  -> new float[] {x + 1 + o, y, z,  x + 1 + o, y + 1, z,  x + 1 + o, y + 1, z + 1,  x + 1 + o, y, z + 1};
        };
    }

    /** Which way the face's edge {@code e} (from corner e to corner e+1) lies from the face's middle. */
    private static Direction edgeDirection(Direction d, int e) {
        return switch (d) {
            case DOWN  -> new Direction[] {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}[e];
            case UP    -> new Direction[] {Direction.WEST, Direction.SOUTH, Direction.EAST, Direction.NORTH}[e];
            case NORTH -> new Direction[] {Direction.WEST, Direction.UP, Direction.EAST, Direction.DOWN}[e];
            case SOUTH -> new Direction[] {Direction.DOWN, Direction.EAST, Direction.UP, Direction.WEST}[e];
            case WEST  -> new Direction[] {Direction.DOWN, Direction.SOUTH, Direction.UP, Direction.NORTH}[e];
            case EAST  -> new Direction[] {Direction.NORTH, Direction.UP, Direction.SOUTH, Direction.DOWN}[e];
        };
    }

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;
        long now = System.currentTimeMillis();
        if (now - lastScan > 500) {
            lastScan = now;
            rescan();
        }
        if (meshes.isEmpty()) return;
        Vec3 cam = ModuleManager.cameraPos();
        float cx = (float) cam.x, cy = (float) cam.y, cz = (float) cam.z;
        boolean through = throughWalls.get();
        float alpha = fill.asFloat();
        for (Mesh m : meshes) {
            if (alpha > 0) {
                RenderUtil.submitFilled(event.getCollector(), event.getPoseStack(), through, (pose, buf) -> {
                    float[] q = m.quads();
                    for (int i = 0; i < m.quadCount(); i++) {
                        int o = i * 12;
                        for (int v = 0; v < 4; v++) {
                            buf.addVertex(pose, q[o + v * 3] - cx, q[o + v * 3 + 1] - cy, q[o + v * 3 + 2] - cz).setColor(m.r(), m.g(), m.b(), alpha);
                        }
                    }
                });
            }
            RenderUtil.submitLines(event.getCollector(), event.getPoseStack(), through, (pose, buf) -> {
                float[] l = m.lines();
                for (int i = 0; i < m.lineCount(); i++) {
                    int o = i * 6;
                    RenderUtil.segment(pose, buf, l[o] - cx, l[o + 1] - cy, l[o + 2] - cz, l[o + 3] - cx, l[o + 4] - cy, l[o + 5] - cz,
                        m.r(), m.g(), m.b(), 0.9f);
                }
            });
        }
    }

    @Override
    public String getInfo() {
        return shown == 0 ? null : String.valueOf(shown);
    }

    /** A growing run of floats. */
    private static final class FloatList {
        private float[] a = new float[256];
        private int n;

        void add(float... v) {
            if (n + v.length > a.length) a = java.util.Arrays.copyOf(a, Math.max(a.length * 2, n + v.length));
            System.arraycopy(v, 0, a, n, v.length);
            n += v.length;
        }

        int size() { return n; }

        float[] array() { return a; }
    }
}
