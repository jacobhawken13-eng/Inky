package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

/** Holds the forward key for you. The movement input mixin applies it. */
public class AutoWalk extends Module {

    public static AutoWalk INSTANCE;

    public final BooleanSetting pauseInMenus = register(new BooleanSetting("Pause In Menus",
        "Stop walking while a menu is open", true));

    public AutoWalk() {
        super("AutoWalk", "Walks forward for you", Category.MOVEMENT);
        INSTANCE = this;
    }

    public boolean active() {
        return isEnabled() && mc.player != null && (!pauseInMenus.get() || mc.gui.screen() == null);
    }
}
