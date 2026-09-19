package dev.inky.client.mixin;

import dev.inky.client.module.modules.render.XRay;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * XRay: the chunk mesher reads blocks through this region, so anything XRay should hide is
 * reported as air (and its fluid as empty, so water does not wall off the view). Game logic and
 * collision read the real level and are unaffected.
 *
 * <p>Section meshing runs on worker threads, so the re-entrancy guard used while probing real
 * neighbours is thread-local rather than a field.
 */
@Mixin(RenderSectionRegion.class)
public class RenderSectionRegionMixin {

    @Unique
    private static final ThreadLocal<Boolean> INKY$REAL = ThreadLocal.withInitial(() -> false);

    @Inject(method = "getBlockState", at = @At("RETURN"), cancellable = true)
    private void inky$xrayBlock(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
        if (INKY$REAL.get()) return;
        XRay xray = XRay.INSTANCE;
        if (xray == null || !xray.isEnabled()) return;
        if (dev.inky.client.module.modules.misc.StreamProof.active()) return; // stream-safe: ores are boxed on the hidden overlay instead

        BlockState state = cir.getReturnValue();
        Block block = state.getBlock();
        if (!xray.shouldRender(block) || (xray.exposedOnly() && !inky$isReal(pos, block))) {
            cir.setReturnValue(Blocks.AIR.defaultBlockState());
        }
    }

    /**
     * On a server that fakes ores: revealed by the server, or neither one of a layer of fakes
     * (engine mode 3) nor anywhere but next to real air. Fake air, as scattered single blocks
     * (engine mode 2) or whole layers (mode 3), would otherwise make the fakes look exposed.
     */
    @Unique
    private boolean inky$isReal(BlockPos pos, Block block) {
        if (XRay.INSTANCE.confirmedReal(pos)) return true;
        if (inky$filter == null) inky$filter = new XRay.FakeFilter(this::inky$real);
        return inky$filter.looksReal(pos, block);
    }

    /** Caches for the fake check; this region is a snapshot built for one rebuild on one thread. */
    @Unique
    private XRay.FakeFilter inky$filter;

    @Inject(method = "getFluidState", at = @At("RETURN"), cancellable = true)
    private void inky$xrayFluid(BlockPos pos, CallbackInfoReturnable<FluidState> cir) {
        if (INKY$REAL.get()) return;
        XRay xray = XRay.INSTANCE;
        if (xray == null || !xray.isEnabled()) return;
        if (dev.inky.client.module.modules.misc.StreamProof.active()) return;
        if (!xray.shouldRender(inky$real(pos).getBlock())) {
            cir.setReturnValue(Fluids.EMPTY.defaultFluidState());
        }
    }

    @Unique
    private BlockState inky$real(BlockPos pos) {
        INKY$REAL.set(true);
        try {
            return ((RenderSectionRegion) (Object) this).getBlockState(pos);
        } finally {
            INKY$REAL.set(false);
        }
    }
}
