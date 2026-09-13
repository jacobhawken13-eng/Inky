package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.Fly;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Fly: replaces the local player's movement for the tick. Every other entity passes straight through. */
@Mixin(Entity.class)
public class FlyMixin {

    @ModifyVariable(method = "move", at = @At("HEAD"), argsOnly = true)
    private Vec3 inky$fly(Vec3 delta) {
        if ((Object) this != Minecraft.getInstance().player || Fly.INSTANCE == null) return delta;
        Vec3 out = Fly.INSTANCE.modify(delta);
        return out != null ? out : delta;
    }
}
