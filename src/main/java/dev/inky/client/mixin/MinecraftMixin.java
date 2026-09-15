package dev.inky.client.mixin;

import dev.inky.client.module.modules.player.AutoFish;
import dev.inky.client.module.modules.render.Chams;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Chams: switches on the vanilla glowing outline, which renders through terrain. */
@Mixin(Minecraft.class)
public class MinecraftMixin {

    @Inject(method = "shouldEntityAppearGlowing", at = @At("RETURN"), cancellable = true)
    private void inky$chams(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (Chams.INSTANCE != null && Chams.INSTANCE.shouldGlow(entity)) cir.setReturnValue(true);
    }

    /**
     * AutoFish in the background: vanilla opens the pause menu shortly after the window loses
     * focus. Skip that only while unfocused and AutoFish wants to keep running; focused play and
     * everything else is untouched, and the Pause on Lost Focus option itself is never changed.
     */
    @Inject(method = "pauseIfInactive", at = @At("HEAD"), cancellable = true)
    private void inky$keepFishingUnfocused(CallbackInfo ci) {
        Minecraft self = (Minecraft) (Object) this;
        if (self.isWindowActive()) return;
        if (AutoFish.INSTANCE != null && AutoFish.INSTANCE.keepRunningUnfocused()) ci.cancel();
        var farm = dev.inky.client.module.modules.player.MobFarm.INSTANCE;
        if (farm != null && farm.keepRunningUnfocused()) ci.cancel();
    }
}
