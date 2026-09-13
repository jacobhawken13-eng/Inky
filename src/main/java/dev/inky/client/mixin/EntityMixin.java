package dev.inky.client.mixin;

import dev.inky.client.module.modules.combat.Hitbox;
import dev.inky.client.module.modules.movement.Freecam;
import dev.inky.client.module.modules.render.Chams;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public class EntityMixin {

    /** Hitbox: grow the ray-cast pick margin for other living entities. */
    @Inject(method = "getPickRadius", at = @At("RETURN"), cancellable = true)
    private void inky$hitbox(CallbackInfoReturnable<Float> cir) {
        if (Hitbox.INSTANCE == null || !Hitbox.INSTANCE.isEnabled()) return;
        if (!((Object) this instanceof LivingEntity)) return;
        if ((Object) this == Minecraft.getInstance().player) return;
        cir.setReturnValue(cir.getReturnValueF() + Hitbox.INSTANCE.getExpand());
    }

    /** Freecam: route mouse turning to the camera instead of rotating the player. */
    @Inject(method = "turn", at = @At("HEAD"), cancellable = true)
    private void inky$freecamTurn(double xo, double yo, CallbackInfo ci) {
        if ((Object) this != Minecraft.getInstance().player) return;
        Freecam fc = Freecam.INSTANCE;
        if (fc == null || !fc.isEnabled()) return;
        fc.turn(xo, yo);
        ci.cancel();
    }

    /** Chams: the glowing outline takes its colour from here. */
    @Inject(method = "getTeamColor", at = @At("RETURN"), cancellable = true)
    private void inky$chamsColour(CallbackInfoReturnable<Integer> cir) {
        Chams chams = Chams.INSTANCE;
        if (chams == null) return;
        Entity self = (Entity) (Object) this;
        if (chams.shouldGlow(self)) cir.setReturnValue(chams.colourFor(self));
    }
}
