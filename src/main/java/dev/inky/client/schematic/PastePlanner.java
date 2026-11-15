package dev.inky.client.schematic;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.function.DoubleConsumer;

/**
 * Turns a placed schematic into as few {@code /fill} commands as it can.
 *
 * <p>Neighbouring blocks that are exactly the same (block and facing, half and so on) are merged into
 * boxes greedily: a box grows along x as far as the same block goes, then along z while every row
 * of it matches, then upwards while every layer does, never past the 32 768 blocks one fill may
 * change. A solid base or a plain wall comes out as a few commands instead of one per block.
 *
 * <p>Only the schematic is read, never the world, so this can run off the game thread.
 */
public final class PastePlanner {

    /** One command: a box of one block state, in world coordinates. */
    /**
     * One fill. {@code replace}, when set, makes it a clearing fill: only blocks matching it (a block
     * or a #tag) are changed, to {@code state}.
     */
    public record Box(int x0, int y0, int z0, int x1, int y1, int z1, BlockState state, String replace) {
        public Box(int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
            this(x0, y0, z0, x1, y1, z1, state, null);
        }

        public long volume() { return (long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1); }

        /**
         * What the fill costs the server, against OP Blocks Per Tick: its volume, or a sixteenth of it
         * for a clearing fill, which only looks at most blocks and changes the few that match.
         */
        public long cost() { return replace == null ? volume() : Math.max(1, volume() / 16); }

        /** True for a fill that only clears what matches, before a paste. */
        public boolean clears() { return replace != null; }

        /** The same fill over a smaller box. */
        public Box within(int nx0, int ny0, int nz0, int nx1, int ny1, int nz1) {
            return new Box(nx0, ny0, nz0, nx1, ny1, nz1, state, replace);
        }
    }

    /** The most blocks one fill may change, the game's command block limit. */
    public static final int FILL_LIMIT = 32768;

    private PastePlanner() {}

    /** What goes at a world position: a block state, or null for nothing there. */
    @FunctionalInterface
    public interface Source {
        BlockState at(int x, int y, int z);
    }

    /**
     * The boxes for a placement, bottom layer first. With {@code air}, the schematic's air is pasted
     * as well, clearing whatever is in the way, as a structure paste does.
     */
    public static List<Box> plan(Placement p, boolean air, DoubleConsumer progress) {
        BlockPos o = p.origin();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        return plan(o.getX(), o.getY(), o.getZ(), p.placedSizeX(), p.schematic().sizeY(), p.placedSizeZ(),
            (x, y, z) -> wanted(p, pos.set(x, y, z), air), progress);
    }

    /**
     * The boxes for whatever {@code source} says goes in this region: the same merging for a paste
     * and for putting back what a paste replaced.
     */
    public static List<Box> plan(int ox, int oy, int oz, int sx, int sy, int sz, Source source, DoubleConsumer progress) {
        // Cells already in a box, or with nothing to place.
        BitSet done = new BitSet(Math.multiplyExact(Math.multiplyExact(sx, sy), sz));
        List<Box> out = new ArrayList<>();
        for (int y = 0; y < sy; y++) {
            for (int z = 0; z < sz; z++) {
                for (int x = 0; x < sx; x++) {
                    int i = index(x, y, z, sx, sz);
                    if (done.get(i)) continue;
                    BlockState state = source.at(ox + x, oy + y, oz + z);
                    if (state == null) { done.set(i); continue; }
                    // Along x.
                    int x1 = x;
                    while (x1 + 1 < sx && !done.get(index(x1 + 1, y, z, sx, sz))
                        && source.at(ox + x1 + 1, oy + y, oz + z) == state && (x1 + 2 - x) <= FILL_LIMIT) x1++;
                    // Along z, while the whole row matches.
                    int z1 = z;
                    while (z1 + 1 < sz && (long) (x1 - x + 1) * (z1 + 2 - z) <= FILL_LIMIT
                        && rowMatches(source, done, ox, oy, oz, x, x1, y, z1 + 1, sx, sz, state)) z1++;
                    // Upwards, while the whole layer of the box matches.
                    int y1 = y;
                    while (y1 + 1 < sy && (long) (x1 - x + 1) * (z1 - z + 1) * (y1 + 2 - y) <= FILL_LIMIT
                        && layerMatches(source, done, ox, oy, oz, x, x1, y1 + 1, z, z1, sx, sz, state)) y1++;
                    for (int yy = y; yy <= y1; yy++)
                        for (int zz = z; zz <= z1; zz++)
                            for (int xx = x; xx <= x1; xx++) done.set(index(xx, yy, zz, sx, sz));
                    out.add(new Box(ox + x, oy + y, oz + z, ox + x1, oy + y1, oz + z1, state));
                }
            }
            if (progress != null) progress.accept((y + 1) / (double) sy);
        }
        return out;
    }

    /** What to paste at a world position, or null for nothing. */
    private static BlockState wanted(Placement p, BlockPos world, boolean air) {
        BlockState s = p.stateAt(world);
        if (s.isAir()) return air ? Blocks.AIR.defaultBlockState() : null;
        if (StateMatch.technical(s) || s.getBlock() == Blocks.MOVING_PISTON) return null;
        return StateMatch.forPasting(s);
    }

    private static boolean rowMatches(Source source, BitSet done, int ox, int oy, int oz,
                                      int x0, int x1, int y, int z, int sx, int sz, BlockState state) {
        for (int x = x0; x <= x1; x++) {
            if (done.get(index(x, y, z, sx, sz))) return false;
            if (source.at(ox + x, oy + y, oz + z) != state) return false;
        }
        return true;
    }

    private static boolean layerMatches(Source source, BitSet done, int ox, int oy, int oz,
                                        int x0, int x1, int y, int z0, int z1, int sx, int sz, BlockState state) {
        for (int z = z0; z <= z1; z++) {
            if (!rowMatches(source, done, ox, oy, oz, x0, x1, y, z, sx, sz, state)) return false;
        }
        return true;
    }

    private static int index(int x, int y, int z, int sx, int sz) {
        return (y * sz + z) * sx + x;
    }

    /** The command for a box: a setblock for one block, a fill for more. */
    public static String command(Box b) {
        String block = net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(b.state());
        if (b.clears()) {
            return "fill " + b.x0() + " " + b.y0() + " " + b.z0() + " " + b.x1() + " " + b.y1() + " " + b.z1() + " " + block + " replace " + b.replace() + " strict";
        }
        if (b.volume() == 1) return "setblock " + b.x0() + " " + b.y0() + " " + b.z0() + " " + block + " strict";
        return "fill " + b.x0() + " " + b.y0() + " " + b.z0() + " " + b.x1() + " " + b.y1() + " " + b.z1() + " " + block + " strict";
    }
}
