package dev.inky.client.module.modules.movement;

import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

public class NoSlow extends Module {

    public static NoSlow INSTANCE;

    public NoSlow() {
        super("NoSlow", "Removes the slowdown from using items", Category.MOVEMENT);
        INSTANCE = this;
    }
}
