package dev.inky.client.mixin;

import dev.inky.client.schematic.GhostRender;
import net.minecraft.client.renderer.SubmitNodeCollection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Hologram: a block model submitted while {@link GhostRender#tint} is set gets that colour, alpha
 * included, in place of the opaque white the game always gives block models. Nothing changes for
 * any other block model.
 */
@Mixin(SubmitNodeCollection.class)
public class SubmitNodeCollectionMixin {

    @ModifyArg(method = "submitBlockModel",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/feature/BlockModelFeatureRenderer$Submit;<init>(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lnet/minecraft/client/renderer/rendertype/RenderType;Ljava/util/List;[IIIILcom/mojang/blaze3d/vertex/PoseStack$Pose;)V",
            ordinal = 0),
        index = 6)
    private int inky$ghostTint(int tintColor) {
        return GhostRender.tint != -1 ? GhostRender.tint : tintColor;
    }
}
