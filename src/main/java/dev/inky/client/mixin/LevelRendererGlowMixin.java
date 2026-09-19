package dev.inky.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.inky.client.module.modules.render.Chams;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Set;

/**
 * Chams' outline styles. The game turns the outline mask (every glowing entity drawn in its
 * colour) into the visible outline with the {@code minecraft:entity_outline} shader chain; this
 * asks for one of the client's chains instead. If that chain cannot be loaded (a driver that
 * rejects the shader), the game's own is used, so the outline never disappears.
 */
@Mixin(LevelRenderer.class)
public class LevelRendererGlowMixin {

    @WrapOperation(method = "render", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/ShaderManager;getPostChain(Lnet/minecraft/resources/Identifier;Ljava/util/Set;)Lnet/minecraft/client/renderer/PostChain;"))
    private PostChain inky$glowStyle(ShaderManager shaders, Identifier id, Set<Identifier> targets, Operation<PostChain> original) {
        Identifier swap = Chams.glowChain();
        if (swap != null && "minecraft".equals(id.getNamespace()) && "entity_outline".equals(id.getPath())) {
            PostChain chain = original.call(shaders, swap, targets);
            if (chain != null) return chain;
        }
        return original.call(shaders, id, targets);
    }
}
