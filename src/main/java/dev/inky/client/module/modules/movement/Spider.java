package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.world.phys.Vec3;

/** Climb walls: while pressed against one and moving, ascend. */
public class Spider extends Module {

    public final NumberSetting<Float> speed = register(
        new NumberSetting<>("Climb Speed", "Upward speed against walls", 0.2f, 0.05f, 0.6f));

    public Spider() {
        super("Spider", "Climb up walls", Category.MOVEMENT);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null) return;
        var move = mc.player.input.getMoveVector();
        boolean moving = move.x != 0 || move.y != 0;
        if (mc.player.horizontalCollision && moving) {
            Vec3 v = mc.player.getDeltaMovement();
            mc.player.setDeltaMovement(v.x, speed.asFloat(), v.z);
        }
    }
}
