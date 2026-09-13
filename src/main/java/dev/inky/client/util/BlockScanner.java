package dev.inky.client.util;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Block search for ESP-style modules.
 *
 * <p>Rather than calling getBlockState on every block in a cube, which is hundreds of thousands
 * of lookups at large radius, this walks chunk sections and uses each section palette to skip
 * the ones that contain none of the wanted blocks. Only matching sections are scanned.
 */
public final class BlockScanner {

    private static final Minecraft mc = Minecraft.getInstance();

    private BlockScanner() {}

    public static List<BlockPos> scan(int range, Predicate<Block> wanted) {
        List<BlockPos> result = new ArrayList<>();
        if (mc.level == null || mc.player == null) return result;

        BlockPos center = mc.player.blockPosition();
        int minX = center.getX() - range, maxX = center.getX() + range;
        int minY = center.getY() - range, maxY = center.getY() + range;
        int minZ = center.getZ() - range, maxZ = center.getZ() + range;

        int chunkRadius = (range >> 4) + 1;
        int pcx = center.getX() >> 4, pcz = center.getZ() >> 4;
        Predicate<BlockState> statePredicate = s -> wanted.test(s.getBlock());

        for (int cx = pcx - chunkRadius; cx <= pcx + chunkRadius; cx++) {
            for (int cz = pcz - chunkRadius; cz <= pcz + chunkRadius; cz++) {
                LevelChunk chunk = mc.level.getChunk(cx, cz);
                LevelChunkSection[] sections = chunk.getSections();
                int bottomY = chunk.getMinY();

                for (int si = 0; si < sections.length; si++) {
                    LevelChunkSection section = sections[si];
                    if (section == null || section.hasOnlyAir()) continue;

                    int secY = bottomY + si * 16;
                    if (secY + 15 < minY || secY > maxY) continue;   // out of vertical range
                    if (!section.maybeHas(statePredicate)) continue; // palette skip, the big win

                    for (int x = 0; x < 16; x++) {
                        int wx = (cx << 4) + x;
                        if (wx < minX || wx > maxX) continue;
                        for (int y = 0; y < 16; y++) {
                            int wy = secY + y;
                            if (wy < minY || wy > maxY) continue;
                            for (int z = 0; z < 16; z++) {
                                int wz = (cz << 4) + z;
                                if (wz < minZ || wz > maxZ) continue;
                                if (!wanted.test(section.getBlockState(x, y, z).getBlock())) continue;
                                result.add(new BlockPos(wx, wy, wz));
                            }
                        }
                    }
                }
            }
        }
        return result;
    }
}
