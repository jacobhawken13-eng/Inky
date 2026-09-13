package dev.inky.client.module.modules.movement;

import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

public class SafeWalk extends Module {

    public static SafeWalk INSTANCE;

    public SafeWalk() {
        super("SafeWalk", "Stops you walking off ledges", Category.MOVEMENT);
        INSTANCE = this;
    }
}
