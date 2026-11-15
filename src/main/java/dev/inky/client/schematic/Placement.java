package dev.inky.client.schematic;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A schematic put somewhere in the world: its corner, how it is turned, and whether it is mirrored.
 *
 * <p>The mirror is applied first (across x), then the turn, both inside the schematic's own box, so
 * the placed build always starts at the corner you chose and grows the same way whichever way it
 * faces. Block states are turned and mirrored with them ({@code BlockState.rotate}, {@code mirror}),
 * so stairs, doors and logs face the right way. The turned palette is worked out once per placement.
 */
public final class Placement {

    private final Schematic schematic;
    private final BlockPos origin;
    private final Rotation rotation;
    private final boolean mirrored;
    private final BlockState[] placedPalette;

    public Placement(Schematic schematic, BlockPos origin, Rotation rotation, boolean mirrored) {
        this.schematic = schematic;
        this.origin = origin.immutable();
        this.rotation = rotation;
        this.mirrored = mirrored;
        BlockState[] palette = schematic.palette();
        this.placedPalette = new BlockState[palette.length];
        for (int i = 0; i < palette.length; i++) {
            BlockState s = palette[i];
            if (mirrored) s = s.mirror(Mirror.FRONT_BACK);
            placedPalette[i] = s.rotate(rotation);
        }
    }

    public Schematic schematic() { return schematic; }
    public BlockPos origin() { return origin; }
    public Rotation rotation() { return rotation; }
    public boolean mirrored() { return mirrored; }

    public Placement movedTo(BlockPos to) { return new Placement(schematic, to, rotation, mirrored); }
    public Placement turned() { return new Placement(schematic, origin, rotation.getRotated(Rotation.CLOCKWISE_90), mirrored); }
    public Placement flipped() { return new Placement(schematic, origin, rotation, !mirrored); }

    /** Width along x and z once turned. */
    public int placedSizeX() { return quarterTurn() ? schematic.sizeZ() : schematic.sizeX(); }
    public int placedSizeZ() { return quarterTurn() ? schematic.sizeX() : schematic.sizeZ(); }

    private boolean quarterTurn() {
        return rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90;
    }

    /** The far corner, for the outline and for knowing what is inside. */
    public BlockPos maxCorner() {
        return origin.offset(placedSizeX() - 1, schematic.sizeY() - 1, placedSizeZ() - 1);
    }

    public boolean contains(BlockPos world) {
        int x = world.getX() - origin.getX(), y = world.getY() - origin.getY(), z = world.getZ() - origin.getZ();
        return x >= 0 && y >= 0 && z >= 0 && x < placedSizeX() && y < schematic.sizeY() && z < placedSizeZ();
    }

    /** The world position of a block given in the schematic's own coordinates. */
    public BlockPos toWorld(int x, int y, int z) {
        int sx = schematic.sizeX(), sz = schematic.sizeZ();
        if (mirrored) x = sx - 1 - x;
        int wx, wz;
        switch (rotation) {
            case CLOCKWISE_90 -> { wx = sz - 1 - z; wz = x; }
            case CLOCKWISE_180 -> { wx = sx - 1 - x; wz = sz - 1 - z; }
            case COUNTERCLOCKWISE_90 -> { wx = z; wz = sx - 1 - x; }
            default -> { wx = x; wz = z; }
        }
        return origin.offset(wx, y, wz);
    }

    /** What should be at this world position, turned the way the placement faces; air outside it. */
    public BlockState stateAt(BlockPos world) {
        int[] local = toLocal(world);
        if (local == null) return net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        return placedPalette[schematic.paletteIndex(local[0], local[1], local[2])];
    }

    /** The schematic coordinates of a world position, or null when it is outside the placement. */
    public int[] toLocal(BlockPos world) {
        if (!contains(world)) return null;
        int wx = world.getX() - origin.getX(), y = world.getY() - origin.getY(), wz = world.getZ() - origin.getZ();
        int sx = schematic.sizeX(), sz = schematic.sizeZ();
        int x, z;
        switch (rotation) {
            case CLOCKWISE_90 -> { x = wz; z = sz - 1 - wx; }
            case CLOCKWISE_180 -> { x = sx - 1 - wx; z = sz - 1 - wz; }
            case COUNTERCLOCKWISE_90 -> { x = sx - 1 - wz; z = wx; }
            default -> { x = wx; z = wz; }
        }
        if (mirrored) x = sx - 1 - x;
        return new int[] {x, y, z};
    }

    /** The turned state for a palette index, for walking the schematic in its own order. */
    public BlockState placedState(int paletteIndex) {
        return placedPalette[paletteIndex];
    }
}
