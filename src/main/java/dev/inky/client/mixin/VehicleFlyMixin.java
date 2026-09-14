package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.BoatFly;
import dev.inky.client.module.modules.movement.EntityFly;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * BoatFly and EntityFly: replace the movement of the vehicle the local player is steering. Only
 * the ridden entity is affected; every other entity's move passes straight through.
 */
@Mixin(Entity.class)
public class VehicleFlyMixin {

    @ModifyVariable(method = "move", at = @At("HEAD"), argsOnly = true)
    private Vec3 inky$vehicleFly(Vec3 delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.getVehicle() != (Object) this) return delta;
        Entity self = (Entity) (Object) this;
        Vec3 out = BoatFly.INSTANCE != null ? BoatFly.INSTANCE.modify(self, delta) : null;
        if (out == null && EntityFly.INSTANCE != null) out = EntityFly.INSTANCE.modify(self, delta);
        return out != null ? out : delta;
    }
}
