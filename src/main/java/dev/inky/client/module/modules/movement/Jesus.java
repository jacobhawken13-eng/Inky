package dev.inky.client.module.modules.movement;

import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

/**
 * Walk on water and lava.
 *
 * <p>The liquid-block mixin gives fluids a solid collision shape for the local player while they
 * are above the surface and not sneaking, so the normal physics stands you on it. Sneak to sink.
 * If you are already submerged, this lifts you back to the surface.
 *
 * <p>The previous approach forced "not in water" for the player, which made swim physics stop
 * and also disabled its own surfacing check, so the player simply sank.
 */
public class Jesus extends Module {

    public static Jesus INSTANCE;

    public Jesus() {
        super("Jesus", "Walk on water and lava", Category.MOVEMENT);
        INSTANCE = this;
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null) return;
        if ((mc.player.isInWater() || mc.player.isInLava()) && !mc.player.isShiftKeyDown()) {
            var v = mc.player.getDeltaMovement();
            mc.player.setDeltaMovement(v.x, Math.max(v.y, 0.11), v.z);
        }
    }
}
