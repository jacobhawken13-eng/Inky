package dev.inky.client.schematic;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.BitSet;
import java.util.List;

/**
 * What a paste replaced, so it can be put back.
 *
 * <p>Right before each command goes out, the blocks it is about to change are noted here: only the
 * ones that actually change, as they stood in the world. They are kept like a schematic, in
 * sections made only where something was noted, so undoing a huge paste costs memory for what it
 * changed rather than for its whole box. Undoing turns this back into the fewest fills
 * (PastePlanner), as the paste itself was sent.
 *
 * <p>What the client never sees cannot be put back: the items in a chest the paste covered, the
 * words on a sign. The blocks themselves come back as they were.
 */
public final class UndoRecord {

    private final String name;
    private final int ox, oy, oz, sx, sy, sz;
    private final Schematic.Builder before;
    private final BitSet noted;
    private int changed;
    private long skipped;

    /** For a region, in world coordinates, starting at (ox, oy, oz). */
    public UndoRecord(String name, int ox, int oy, int oz, int sx, int sy, int sz) {
        this.name = name;
        this.ox = ox;
        this.oy = oy;
        this.oz = oz;
        this.sx = sx;
        this.sy = sy;
        this.sz = sz;
        this.before = Schematic.builder(name, "undo", sx, sy, sz);
        this.noted = new BitSet(Math.multiplyExact(Math.multiplyExact(sx, sy), sz));
    }

    public String name() { return name; }

    /** A new, empty record over the same region: for what an undo itself replaces, so it can be redone. */
    public UndoRecord blank() {
        return new UndoRecord(name, ox, oy, oz, sx, sy, sz);
    }

    /** Blocks noted so far. */
    public int changed() { return changed; }

    /** Blocks pasted where the client could not see what was there before (out of render): not put back. */
    public long skipped() { return skipped; }

    public void skip(long blocks) { skipped += blocks; }

    private int index(int x, int y, int z) {
        return ((y - oy) * sz + (z - oz)) * sx + (x - ox);
    }

    private boolean inside(int x, int y, int z) {
        return x >= ox && y >= oy && z >= oz && x < ox + sx && y < oy + sy && z < oz + sz;
    }

    /**
     * Notes what stood at a world position before a command changes it to {@code next}. Only the
     * first time for each position counts: a block changed twice goes back to how it was at the start.
     */
    public void note(int x, int y, int z, BlockState was, BlockState next) {
        if (!inside(x, y, z) || was == next) return;
        int i = index(x, y, z);
        if (noted.get(i)) return;
        noted.set(i);
        before.set(x - ox, y - oy, z - oz, was);
        changed++;
    }

    /** The fills that put everything noted back. */
    public List<PastePlanner.Box> plan() {
        Schematic s = before.build();
        return PastePlanner.plan(ox, oy, oz, sx, sy, sz, (x, y, z) -> {
            if (!noted.get(index(x, y, z))) return null;
            BlockState was = s.get(x - ox, y - oy, z - oz);
            return was.isAir() ? Blocks.AIR.defaultBlockState() : was;
        }, null);
    }
}
