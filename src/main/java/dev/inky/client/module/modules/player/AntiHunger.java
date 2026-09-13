package dev.inky.client.module.modules.player;

import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

/**
 * Reduces hunger drain. The connection mixin forces the onGround flag true on outgoing movement
 * packets while this is enabled, so the server does not register the jumps and landings that
 * cause movement exhaustion.
 */
public class AntiHunger extends Module {

    public static AntiHunger INSTANCE;

    public AntiHunger() {
        super("AntiHunger", "Reduces hunger lost from jumping and moving", Category.PLAYER);
        INSTANCE = this;
    }
}
