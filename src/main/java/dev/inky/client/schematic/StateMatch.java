package dev.inky.client.schematic;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.Set;

/**
 * When a block in the world counts as the one the schematic wants, and what it takes to place it.
 *
 * <p>Some properties are not chosen by whoever places a block but worked out by the game from what
 * is around it or what happens to it: a fence joining its neighbours, stairs bending at corners,
 * redstone power, leaves' distance from a log, a crop's age, a door being open. A build that
 * differs only in those is the build, so they are left out of the comparison.
 */
public final class StateMatch {

    private static final Set<Property<?>> DERIVED = Set.of(
        BlockStateProperties.NORTH, BlockStateProperties.SOUTH, BlockStateProperties.EAST, BlockStateProperties.WEST,
        BlockStateProperties.UP, BlockStateProperties.DOWN,
        BlockStateProperties.NORTH_WALL, BlockStateProperties.SOUTH_WALL, BlockStateProperties.EAST_WALL, BlockStateProperties.WEST_WALL,
        BlockStateProperties.NORTH_REDSTONE, BlockStateProperties.SOUTH_REDSTONE, BlockStateProperties.EAST_REDSTONE, BlockStateProperties.WEST_REDSTONE,
        BlockStateProperties.STAIRS_SHAPE, BlockStateProperties.RAIL_SHAPE_STRAIGHT,
        BlockStateProperties.POWERED, BlockStateProperties.POWER, BlockStateProperties.TRIGGERED, BlockStateProperties.LIT,
        BlockStateProperties.DISTANCE, BlockStateProperties.PERSISTENT, BlockStateProperties.SNOWY,
        BlockStateProperties.WATERLOGGED, BlockStateProperties.OPEN, BlockStateProperties.OCCUPIED,
        BlockStateProperties.AGE_1, BlockStateProperties.AGE_2, BlockStateProperties.AGE_3, BlockStateProperties.AGE_4,
        BlockStateProperties.AGE_5, BlockStateProperties.AGE_7, BlockStateProperties.AGE_15, BlockStateProperties.AGE_25,
        BlockStateProperties.MOISTURE, BlockStateProperties.STAGE, BlockStateProperties.NOTE, BlockStateProperties.NOTEBLOCK_INSTRUMENT,
        BlockStateProperties.IN_WALL, BlockStateProperties.ATTACHED, BlockStateProperties.DISARMED, BlockStateProperties.HAS_BOOK,
        BlockStateProperties.BOTTOM, BlockStateProperties.HANGING, BlockStateProperties.SHRIEKING, BlockStateProperties.CAN_SUMMON,
        BlockStateProperties.BLOOM, BlockStateProperties.CRACKED, BlockStateProperties.ENABLED, BlockStateProperties.EXTENDED,
        BlockStateProperties.LOCKED, BlockStateProperties.HAS_RECORD, BlockStateProperties.SIGNAL_FIRE, BlockStateProperties.UNSTABLE,
        BlockStateProperties.CONDITIONAL, BlockStateProperties.INVERTED, BlockStateProperties.DRAG, BlockStateProperties.LEVEL_HONEY);

    private StateMatch() {}

    /** True when the world's block is the schematic's, apart from what the game works out itself. */
    public static boolean matches(BlockState world, BlockState wanted) {
        if (world == wanted) return true;
        if (world.getBlock() != wanted.getBlock()) return false;
        for (Property<?> p : wanted.getProperties()) {
            if (DERIVED.contains(p) || !world.hasProperty(p)) continue;
            if (!world.getValue(p).equals(wanted.getValue(p))) return false;
        }
        return true;
    }

    /**
     * Like {@link #matches}, but also ignoring what is set by clicking a block once it is down: a
     * repeater's delay and a comparator's mode. Placing gets the rest right; {@link #adjustClicks}
     * says how many clicks finish it.
     */
    public static boolean matchesOnPlacing(BlockState placed, BlockState wanted) {
        if (placed.getBlock() != wanted.getBlock()) return false;
        for (Property<?> p : wanted.getProperties()) {
            if (DERIVED.contains(p) || p == BlockStateProperties.DELAY || p == BlockStateProperties.MODE_COMPARATOR || !placed.hasProperty(p)) continue;
            if (!placed.getValue(p).equals(wanted.getValue(p))) return false;
        }
        return true;
    }

    /** Right clicks that turn {@code placed} into {@code wanted}: repeater delay steps, comparator mode. */
    public static int adjustClicks(BlockState placed, BlockState wanted) {
        if (!matchesOnPlacing(placed, wanted)) return 0;
        if (wanted.hasProperty(BlockStateProperties.DELAY) && placed.hasProperty(BlockStateProperties.DELAY)) {
            return Math.floorMod(wanted.getValue(BlockStateProperties.DELAY) - placed.getValue(BlockStateProperties.DELAY), 4);
        }
        if (wanted.hasProperty(BlockStateProperties.MODE_COMPARATOR) && placed.hasProperty(BlockStateProperties.MODE_COMPARATOR)) {
            return wanted.getValue(BlockStateProperties.MODE_COMPARATOR) == placed.getValue(BlockStateProperties.MODE_COMPARATOR) ? 0 : 1;
        }
        return 0;
    }

    /**
     * The state to put down with a command: as the schematic has it, but leaves marked as placed by a
     * player, so they stay. Leaves the game thinks grew there decay when no log is near, and a
     * schematic seldom keeps that mark.
     */
    public static BlockState forPasting(BlockState s) {
        if (s.hasProperty(BlockStateProperties.PERSISTENT) && !s.getValue(BlockStateProperties.PERSISTENT)) {
            return s.setValue(BlockStateProperties.PERSISTENT, true);
        }
        return s;
    }

    /** True for a spot the builder has to fill: the schematic has something and it is not yet there. */
    public static boolean needsPlacing(BlockState world, BlockState wanted) {
        return !wanted.isAir() && !matches(world, wanted) && (world.isAir() || world.canBeReplaced());
    }

    /**
     * Blocks that are part of how a structure file works rather than of the build: jigsaw joints and
     * structure voids in vanilla structures, structure blocks. Nobody places these, so they are
     * treated as empty.
     */
    public static boolean technical(BlockState state) {
        Block b = state.getBlock();
        return b == Blocks.JIGSAW || b == Blocks.STRUCTURE_VOID || b == Blocks.STRUCTURE_BLOCK;
    }

    /**
     * The half of a two-block thing that is not placed separately: the top of a door, the head of a
     * bed, the top of a tall flower. Placing the other half puts this one there too.
     */
    public static boolean placedWithOtherHalf(BlockState state) {
        if (technical(state)) return true;
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) return true;
        if (state.hasProperty(BlockStateProperties.BED_PART) && state.getValue(BlockStateProperties.BED_PART) == BedPart.HEAD) return true;
        Block b = state.getBlock();
        return b == Blocks.PISTON_HEAD || b == Blocks.MOVING_PISTON || b == Blocks.NETHER_PORTAL || b == Blocks.END_PORTAL
            || b == Blocks.END_GATEWAY || b == Blocks.BUBBLE_COLUMN || b == Blocks.FIRE || b == Blocks.SOUL_FIRE;
    }

    /** The item this block is placed with, or EMPTY for something that is not placed from an item. */
    public static Item itemFor(BlockState state) {
        Block b = state.getBlock();
        if (b == Blocks.WATER) return Items.WATER_BUCKET;
        if (b == Blocks.LAVA) return Items.LAVA_BUCKET;
        if (b == Blocks.POWDER_SNOW) return Items.POWDER_SNOW_BUCKET;
        if (b == Blocks.REDSTONE_WIRE) return Items.REDSTONE;
        if (b == Blocks.TRIPWIRE) return Items.STRING;
        return b.asItem();
    }

    /** How many of that item one block takes: two for a double slab, four for four candles. */
    public static int itemCount(BlockState state) {
        if (state.hasProperty(BlockStateProperties.SLAB_TYPE) && state.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE) return 2;
        if (state.hasProperty(BlockStateProperties.CANDLES)) return state.getValue(BlockStateProperties.CANDLES);
        if (state.hasProperty(BlockStateProperties.PICKLES)) return state.getValue(BlockStateProperties.PICKLES);
        if (state.hasProperty(BlockStateProperties.EGGS)) return state.getValue(BlockStateProperties.EGGS);
        if (state.hasProperty(BlockStateProperties.LAYERS) && state.getBlock() == Blocks.SNOW) return state.getValue(BlockStateProperties.LAYERS);
        if (state.hasProperty(BlockStateProperties.FLOWER_AMOUNT)) return state.getValue(BlockStateProperties.FLOWER_AMOUNT);
        return 1;
    }
}
