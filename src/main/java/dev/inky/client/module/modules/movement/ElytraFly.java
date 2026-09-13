package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.world.phys.Vec3;

/** Smooths out elytra flight, holding altitude and boosting forward. */
public class ElytraFly extends Module {

    public final NumberSetting<Float> speed = register(
        new NumberSetting<>("Speed", "Forward boost", 1.0f, 0.1f, 4.0f));
    public final NumberSetting<Float> lift = register(
        new NumberSetting<>("Lift", "How strongly to hold altitude", 0.0f, -0.5f, 0.5f));

    public ElytraFly() {
        super("ElytraFly", "Stabilises and boosts elytra flight", Category.MOVEMENT);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || !mc.player.isFallFlying()) return;

        double yaw = Math.toRadians(mc.player.getYRot());
        var move = mc.player.input.getMoveVector();
        Vec3 v = mc.player.getDeltaMovement();

        double s = speed.asFloat() * 0.1;
        double dx = v.x + (-Math.sin(yaw) * move.y) * s;
        double dz = v.z + ( Math.cos(yaw) * move.y) * s;
        double dy = lift.asFloat();

        if (mc.player.input.keyPresses.jump())  dy =  Math.abs(lift.asFloat()) + 0.1;
        if (mc.player.input.keyPresses.shift()) dy = -Math.abs(lift.asFloat()) - 0.1;

        mc.player.setDeltaMovement(dx, dy, dz);
    }
}
