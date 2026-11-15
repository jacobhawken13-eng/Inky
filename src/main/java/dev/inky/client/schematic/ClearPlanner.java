package dev.inky.client.schematic;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * What to take away before a paste so the build does not end up tangled in trees: the logs,
 * leaves, flowers, grass, vines, snow and the like in the build's box, with
 * {@code /fill ... air replace <what> strict}. Terrain (dirt, stone, sand) and water stay.
 *
 * <p>The box is cut into cubes the fill limit allows. Where the chunks are loaded, each cube only
 * gets the fills for what its chunk sections hold (read from their palettes, so this is quick);
 * out of render, where the client cannot see, every kind is cleared.
 */
public final class ClearPlanner {

    /** One kind of thing to clear: how the command names it, and how the client tells it. */
    public record Filter(String id, Predicate<BlockState> test) {}

    private static final net.minecraft.tags.TagKey<Block> SAPLINGS =
        net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK, Identifier.withDefaultNamespace("saplings"));

    public static final List<Filter> NATURE = List.of(
        new Filter("#minecraft:logs", s -> s.is(BlockTags.LOGS)),
        new Filter("#minecraft:leaves", s -> s.is(BlockTags.LEAVES)),
        new Filter("#minecraft:flowers", s -> s.is(BlockTags.FLOWERS)),
        new Filter("#minecraft:saplings", s -> s.is(SAPLINGS)),
        block(Blocks.SHORT_GRASS), block(Blocks.TALL_GRASS), block(Blocks.FERN), block(Blocks.LARGE_FERN),
        block(Blocks.DEAD_BUSH), block(Blocks.BUSH), block(Blocks.FIREFLY_BUSH), block(Blocks.SHORT_DRY_GRASS), block(Blocks.TALL_DRY_GRASS),
        block(Blocks.LEAF_LITTER), block(Blocks.VINE), block(Blocks.GLOW_LICHEN), block(Blocks.HANGING_ROOTS),
        block(Blocks.MOSS_CARPET), block(Blocks.PALE_MOSS_CARPET), block(Blocks.PALE_HANGING_MOSS),
        block(Blocks.SNOW), block(Blocks.SUGAR_CANE), block(Blocks.BAMBOO), block(Blocks.CACTUS), block(Blocks.SWEET_BERRY_BUSH),
        block(Blocks.BROWN_MUSHROOM), block(Blocks.RED_MUSHROOM), block(Blocks.BROWN_MUSHROOM_BLOCK), block(Blocks.RED_MUSHROOM_BLOCK),
        block(Blocks.MUSHROOM_STEM), block(Blocks.BEE_NEST), block(Blocks.COCOA));

    private static final int CUBE = 32; // 32 x 32 x 32 = the fill limit

    private ClearPlanner() {}

    private static Filter block(Block b) {
        Identifier id = BuiltInRegistries.BLOCK.getKey(b);
        return new Filter(id.toString(), s -> s.is(b));
    }

    /** The filter a clear box was made with, for noting what it takes away. */
    public static Filter filter(String id) {
        for (Filter f : NATURE) if (f.id().equals(id)) return f;
        return null;
    }

    /** The clearing fills for a placement's box, cube by cube, bottom first. */
    public static List<PastePlanner.Box> plan(Placement p, Level level) {
        BlockPos min = p.origin(), max = p.maxCorner();
        int y0 = Math.max(min.getY(), level.getMinY()), y1 = Math.min(max.getY(), level.getMaxY());
        List<PastePlanner.Box> out = new ArrayList<>();
        for (int by = y0; by <= y1; by += CUBE) {
            for (int bz = min.getZ(); bz <= max.getZ(); bz += CUBE) {
                for (int bx = min.getX(); bx <= max.getX(); bx += CUBE) {
                    int ex = Math.min(max.getX(), bx + CUBE - 1), ey = Math.min(y1, by + CUBE - 1), ez = Math.min(max.getZ(), bz + CUBE - 1);
                    for (Filter f : NATURE) {
                        if (mayHold(level, bx, by, bz, ex, ey, ez, f.test())) out.add(new PastePlanner.Box(bx, by, bz, ex, ey, ez, Blocks.AIR.defaultBlockState(), f.id()));
                    }
                }
            }
        }
        return out;
    }

    /** False only when every chunk section the cube touches is loaded and holds none of it. */
    private static boolean mayHold(Level level, int x0, int y0, int z0, int x1, int y1, int z1, Predicate<BlockState> test) {
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
                if (!level.getChunkSource().hasChunk(cx, cz)) return true; // out of render: cannot tell (Level.hasChunk is always true on the client)
                LevelChunk chunk = level.getChunk(cx, cz);
                LevelChunkSection[] sections = chunk.getSections();
                for (int sy = y0 >> 4; sy <= y1 >> 4; sy++) {
                    int i = level.getSectionIndexFromSectionY(sy);
                    if (i < 0 || i >= sections.length) continue;
                    LevelChunkSection s = sections[i];
                    if (s != null && !s.hasOnlyAir() && s.maybeHas(test)) return true;
                }
            }
        }
        return false;
    }
}
