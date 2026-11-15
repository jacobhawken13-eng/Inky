package dev.inky.client.schematic;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;

/**
 * A small turning 3D picture of a schematic, for the file list: drawn in software from the blocks,
 * each coloured by its map colour, lit from above, seen from a little above and all the way around.
 *
 * <p>Only the outside of the build is drawn (blocks with air or glass beside them), and a huge build
 * is sampled every few blocks, so even a world download makes its frames in a second or so. The
 * frames are plain ARGB pixels, made off the game thread; the screen puts them in a texture.
 */
public final class SchematicPreview {

    /** Blocks looked at, at most: bigger builds are sampled more coarsely. */
    private static final long SAMPLE_BUDGET = 8_000_000L;
    private static final double PITCH = Math.toRadians(30);

    private final int size, frameCount;
    private final int[][] frames;
    private volatile int ready;

    // The outside blocks: position from the centre, and colour with its lighting.
    private float[] xs, ys, zs;
    private int[] colours;
    private int count;
    private float scale, splat;

    private SchematicPreview(int size, int frameCount) {
        this.size = size;
        this.frameCount = frameCount;
        this.frames = new int[frameCount][];
    }

    public int size() { return size; }
    public int frameCount() { return frameCount; }

    /** Frames made so far, from the first. */
    public int ready() { return ready; }

    /** A frame's pixels, ARGB, row by row; null until it is made. */
    public int[] frame(int i) { return frames[i]; }

    /** Makes every frame, on the calling thread. Frames can be shown as they come in. */
    public static SchematicPreview render(Schematic s, int size, int frameCount) {
        SchematicPreview p = new SchematicPreview(size, frameCount);
        p.collect(s);
        for (int f = 0; f < frameCount; f++) {
            p.frames[f] = p.draw(2 * Math.PI * f / frameCount);
            p.ready = f + 1;
        }
        return p;
    }

    private void collect(Schematic s) {
        int sx = s.sizeX(), sy = s.sizeY(), sz = s.sizeZ();
        long volume = (long) sx * sy * sz;
        int step = (int) Math.max(1, Math.ceil(Math.cbrt(volume / (double) SAMPLE_BUDGET)));
        BlockState[] palette = s.palette();
        int[] paletteColour = new int[palette.length];
        boolean[] see = new boolean[palette.length], skip = new boolean[palette.length];
        for (int i = 0; i < palette.length; i++) {
            BlockState st = palette[i];
            see[i] = st.isAir() || !st.canOcclude();
            skip[i] = st.isAir() || StateMatch.technical(st) || st.getBlock() == Blocks.BARRIER || st.getBlock() == Blocks.LIGHT;
            paletteColour[i] = colourOf(st);
        }
        xs = new float[1024];
        ys = new float[1024];
        zs = new float[1024];
        colours = new int[1024];
        float cx = sx / 2f, cy = sy / 2f, cz = sz / 2f;
        for (int y = 0; y < sy; y += step) {
            for (int z = 0; z < sz; z += step) {
                for (int x = 0; x < sx; x += step) {
                    if (!s.sectionHasBlocks(x >> 4, y >> 4, z >> 4)) { x |= 15; x -= x % step; continue; }
                    int id = s.paletteIndex(x, y, z);
                    if (skip[id]) continue;
                    boolean up = open(s, see, x, y + step, z);
                    boolean outside = up || open(s, see, x, y - step, z) || open(s, see, x + step, y, z) || open(s, see, x - step, y, z)
                        || open(s, see, x, y, z + step) || open(s, see, x, y, z - step);
                    if (!outside) continue;
                    // Lit from above; the sides darker, as the game shades them.
                    int c = shade(paletteColour[id], up ? 1f : 0.72f);
                    add(x + step / 2f - cx, y + step / 2f - cy, z + step / 2f - cz, c);
                }
            }
        }
        double horizontal = Math.sqrt((double) sx * sx + (double) sz * sz) / 2;
        double vertical = sy / 2.0 * Math.cos(PITCH) + horizontal * Math.sin(PITCH);
        scale = (float) Math.min(size * 0.46 / Math.max(1, horizontal), size * 0.46 / Math.max(1, vertical));
        splat = Math.max(0.6f, scale * step * 0.62f);
    }

    private static boolean open(Schematic s, boolean[] see, int x, int y, int z) {
        if (x < 0 || y < 0 || z < 0 || x >= s.sizeX() || y >= s.sizeY() || z >= s.sizeZ()) return true;
        return see[s.paletteIndex(x, y, z)];
    }

    private void add(float x, float y, float z, int c) {
        if (count == xs.length) {
            int n = count * 2;
            xs = java.util.Arrays.copyOf(xs, n);
            ys = java.util.Arrays.copyOf(ys, n);
            zs = java.util.Arrays.copyOf(zs, n);
            colours = java.util.Arrays.copyOf(colours, n);
        }
        xs[count] = x;
        ys[count] = y;
        zs[count] = z;
        colours[count] = c;
        count++;
    }

    /** One view, turned by {@code yaw}: every outside block as a small square, nearest wins. */
    private int[] draw(double yaw) {
        int[] pixels = new int[size * size];
        float[] depth = new float[size * size];
        java.util.Arrays.fill(depth, Float.NEGATIVE_INFINITY);
        float cos = (float) Math.cos(yaw), sin = (float) Math.sin(yaw);
        float cp = (float) Math.cos(PITCH), sp = (float) Math.sin(PITCH);
        float half = size / 2f;
        float minD = Float.MAX_VALUE, maxD = -Float.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            float rz = xs[i] * sin + zs[i] * cos;
            float d = ys[i] * sp - rz * cp;
            minD = Math.min(minD, d);
            maxD = Math.max(maxD, d);
        }
        float range = Math.max(1e-3f, maxD - minD);
        int r = Math.max(0, Math.round(splat - 0.5f));
        for (int i = 0; i < count; i++) {
            float rx = xs[i] * cos - zs[i] * sin;
            float rz = xs[i] * sin + zs[i] * cos;
            float d = ys[i] * sp - rz * cp;            // bigger is nearer the eye
            int px = Math.round(half + rx * scale);
            int py = Math.round(half - (ys[i] * cp + rz * sp) * scale);
            // Farther blocks a touch darker, so depth reads.
            int c = shade(colours[i], 0.8f + 0.2f * (d - minD) / range);
            for (int yy = py - r; yy <= py + r; yy++) {
                if (yy < 0 || yy >= size) continue;
                for (int xx = px - r; xx <= px + r; xx++) {
                    if (xx < 0 || xx >= size) continue;
                    int at = yy * size + xx;
                    if (d > depth[at]) {
                        depth[at] = d;
                        pixels[at] = c;
                    }
                }
            }
        }
        // A dark edge round the build, so it stands out on any background.
        int[] out = pixels.clone();
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (pixels[y * size + x] != 0) continue;
                boolean edge = (x > 0 && pixels[y * size + x - 1] != 0) || (x + 1 < size && pixels[y * size + x + 1] != 0)
                    || (y > 0 && pixels[(y - 1) * size + x] != 0) || (y + 1 < size && pixels[(y + 1) * size + x] != 0);
                if (edge) out[y * size + x] = 0xC0000000;
            }
        }
        return out;
    }

    /** The block's map colour; glass and the like, which have none, a pale blue. */
    static int colourOf(BlockState state) {
        try {
            MapColor m = state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            if (m != null && m != MapColor.NONE) return 0xFF000000 | m.col;
        } catch (RuntimeException ignored) {
            // A block whose colour needs a real world: fall through.
        }
        return 0xFFC4DCE8;
    }

    private static int shade(int argb, float f) {
        int r = Math.min(255, Math.round(((argb >> 16) & 0xFF) * f));
        int g = Math.min(255, Math.round(((argb >> 8) & 0xFF) * f));
        int b = Math.min(255, Math.round((argb & 0xFF) * f));
        return (argb & 0xFF000000) | (r << 16) | (g << 8) | b;
    }
}
