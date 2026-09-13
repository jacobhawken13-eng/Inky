package dev.inky.client.mixin;

import dev.inky.client.module.modules.combat.Velocity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Velocity No Entity Push: skips the collision shove between the local player and any entity. */
@Mixin(Entity.class)
public class VelocityPushMixin {

    @Inject(method = "push(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"), cancellable = true)
    private void inky$noEntityPush(Entity other, CallbackInfo ci) {
        Velocity v = Velocity.INSTANCE;
        if (v == null || !v.blockEntityPush()) return;
        Entity player = Minecraft.getInstance().player;
        if (player != null && ((Object) this == player || other == player)) ci.cancel();
    }
}
