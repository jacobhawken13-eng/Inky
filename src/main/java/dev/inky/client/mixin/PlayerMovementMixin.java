package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.NoSlow;
import dev.inky.client.module.modules.movement.Sprint;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Local player movement rules on {@code Player}: Sprint Keep Sprint (a sprinting hit normally cuts
 * your speed to 60% and ends the sprint) and NoSlow Sprint When Hungry.
 */
@Mixin(Player.class)
public class PlayerMovementMixin {

    @Unique
    private boolean inky$local() {
        return (Object) this == Minecraft.getInstance().player;
    }

    @Unique
    private boolean inky$keepSprint() {
        return inky$local() && Sprint.INSTANCE != null && Sprint.INSTANCE.keepSprintOnHit();
    }

    @Redirect(method = "causeExtraKnockback",
              at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/Vec3;multiply(DDD)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 inky$keepSpeed(Vec3 movement, double x, double y, double z) {
        return inky$keepSprint() ? movement : movement.multiply(x, y, z);
    }

    @Redirect(method = "causeExtraKnockback",
              at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;setSprinting(Z)V"))
    private void inky$keepSprinting(Player self, boolean sprinting) {
        if (!inky$keepSprint()) self.setSprinting(sprinting);
    }

    @Inject(method = "hasEnoughFoodToDoExhaustiveManoeuvres", at = @At("RETURN"), cancellable = true)
    private void inky$sprintHungry(CallbackInfoReturnable<Boolean> cir) {
        if (inky$local() && NoSlow.INSTANCE != null && NoSlow.INSTANCE.sprintHungry()) cir.setReturnValue(true);
    }
}
