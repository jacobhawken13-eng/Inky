package dev.inky.client.mixin;

import dev.inky.client.module.modules.render.Nametags;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Nametags: the player renderer overrides the visibility check, so the override is hooked
 * rather than the base renderer.
 */
@Mixin(AvatarRenderer.class)
public class AvatarRendererMixin {

    @Inject(method = "shouldShowName", at = @At("RETURN"), cancellable = true)
    private void inky$forceNametag(Avatar entity, double distanceToCameraSq, CallbackInfoReturnable<Boolean> cir) {
        // The client draws its own tag; hide vanilla's (left alone while streaming, see Nametags).
        if (Nametags.INSTANCE != null && Nametags.INSTANCE.hideVanilla(entity)) cir.setReturnValue(false);
    }
}
