package dev.inky.client.mixin;

import dev.inky.client.module.modules.render.Reveal;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Reveal: an invisible entity the player may not see is left out; one the player may see (a
 * spectator watching, a teammate with "see friendly invisibles") is drawn see-through. Clearing
 * "invisible to player" gives the second.
 */
@Mixin(LivingEntityRenderer.class)
public class LivingEntityRendererMixin {

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
        at = @At("TAIL"))
    private void inky$seeInvisible(LivingEntity entity, LivingEntityRenderState state, float partialTicks, CallbackInfo ci) {
        if (state.isInvisibleToPlayer && Reveal.INSTANCE != null && Reveal.INSTANCE.seeThrough(entity)) state.isInvisibleToPlayer = false;
    }
}
