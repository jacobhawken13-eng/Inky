package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

public class Sprint extends Module {

    public final BooleanSetting omni = register(
        new BooleanSetting("Omnidirectional", "Sprint sideways and backwards too", false));

    public Sprint() {
        super("Sprint", "Sprints automatically whenever you move", Category.MOVEMENT);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null) return;
        var move = mc.player.input.getMoveVector();
        boolean moving = omni.get() ? (move.x != 0 || move.y != 0) : move.y > 0;
        if (moving && !mc.player.isUsingItem()) mc.player.setSprinting(true);
    }

    @Override
    protected void onDisable() {
        if (mc.player != null) mc.player.setSprinting(false);
    }
}
