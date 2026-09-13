package dev.inky.client.mixin;

import dev.inky.client.module.modules.render.NoRender;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NoRender: skips drawing rain and snow. */
@Mixin(WeatherEffectRenderer.class)
public class WeatherEffectRendererMixin {

    @Inject(
        method = "render(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/client/renderer/state/level/WeatherRenderState;)V",
        at = @At("HEAD"), cancellable = true
    )
    private void inky$noWeather(Vec3 cameraPos, WeatherRenderState renderState, CallbackInfo ci) {
        if (NoRender.INSTANCE != null && NoRender.INSTANCE.noWeather()) ci.cancel();
    }
}
