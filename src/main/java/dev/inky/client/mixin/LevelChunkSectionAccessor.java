package dev.inky.client.mixin;

import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The block and fluid counts the server wrote ahead of each section's blocks. The client keeps
 * them as received and never recounts, so they describe the server's real section even where an
 * anti-xray rewrote the blocks that follow (DepthProbe).
 */
@Mixin(LevelChunkSection.class)
public interface LevelChunkSectionAccessor {
    @Accessor("nonEmptyBlockCount")
    short inky$nonEmptyBlockCount();

    @Accessor("fluidCount")
    short inky$fluidCount();
}
