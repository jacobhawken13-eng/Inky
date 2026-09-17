package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.ElytraFly;
import dev.inky.client.module.modules.movement.Fly;
import dev.inky.client.module.modules.movement.GhostBridge;
import dev.inky.client.module.modules.movement.Speed;
import dev.inky.client.module.modules.movement.Spider;
import dev.inky.client.module.modules.movement.Step;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Local-player movement hooks. Fly and ElytraFly replace the player's movement for the tick; Speed,
 * Spider and Reverse Step adjust it. All of them act here, the moment the player moves. Setting
 * velocity at the end of the client tick instead does not work: the next tick's input, friction
 * and gravity rewrite it first. Every other entity passes straight through.
 */
@Mixin(Entity.class)
public class FlyMixin {

    @ModifyVariable(method = "move", at = @At("HEAD"), argsOnly = true)
    private Vec3 inky$movement(Vec3 delta) {
        if ((Object) this != Minecraft.getInstance().player) return delta;
        var rewind = dev.inky.client.module.modules.movement.Rewind.INSTANCE;
        if (rewind != null) {
            Vec3 step = rewind.modify(delta);
            if (step != null) return step;
        }
        if (Fly.INSTANCE != null) {
            Vec3 fly = Fly.INSTANCE.modify(delta);
            if (fly != null) return fly;
        }
        if (ElytraFly.INSTANCE != null) {
            Vec3 elytra = ElytraFly.INSTANCE.modify(delta);
            if (elytra != null) return elytra;
        }
        Vec3 out = delta;
        if (GhostBridge.INSTANCE != null) {
            Vec3 ghost = GhostBridge.INSTANCE.modify(out);
            if (ghost != null) out = ghost;
        }
        if (Speed.INSTANCE != null) {
            Vec3 speed = Speed.INSTANCE.modify(out);
            if (speed != null) out = speed;
        }
        if (Spider.INSTANCE != null) {
            Vec3 spider = Spider.INSTANCE.modify(out);
            if (spider != null) out = spider;
        }
        if (Step.INSTANCE != null) {
            Vec3 step = Step.INSTANCE.modify(out);
            if (step != null) out = step;
        }
        return out;
    }
}
