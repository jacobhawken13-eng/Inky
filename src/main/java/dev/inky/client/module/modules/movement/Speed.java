package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

public class Speed extends Module {

    public enum Mode { STRAFE, BOOST, BUNNYHOP }

    public final EnumSetting<Mode>    mode  = register(new EnumSetting<>("Mode", "Speed method", Mode.STRAFE));
    public final NumberSetting<Float> speed = register(new NumberSetting<>("Speed", "Movement multiplier", 2.5f, 1.0, 10.0));

    public Speed() {
        super("Speed", "Moves faster than normal movement limits", Category.MOVEMENT);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null) return;

        var move = mc.player.input.getMoveVector();
        float forward = move.y, sideways = move.x;
        boolean moving = forward != 0 || sideways != 0;
        if (!moving) return;

        if (mode.getValue() == Mode.BUNNYHOP) {
            if (mc.player.onGround()) mc.player.input.makeJump();
            applyStrafe(forward, sideways);
            return;
        }

        if (!mc.player.onGround()) return;

        switch (mode.getValue()) {
            case STRAFE -> applyStrafe(forward, sideways);
            case BOOST -> {
                var vel = mc.player.getDeltaMovement();
                double boost = speed.asFloat() * 0.05;
                mc.player.setDeltaMovement(vel.x * (1 + boost), vel.y, vel.z * (1 + boost));
            }
            default -> { }
        }
    }

    private void applyStrafe(float forward, float sideways) {
        double yaw = Math.toRadians(mc.player.getYRot());
        double s   = speed.asFloat() * 0.1;
        double targetX = -Math.sin(yaw) * forward * s + Math.cos(yaw) * sideways * s;
        double targetZ =  Math.cos(yaw) * forward * s + Math.sin(yaw) * sideways * s;
        mc.player.setDeltaMovement(targetX, mc.player.getDeltaMovement().y, targetZ);
    }
}
