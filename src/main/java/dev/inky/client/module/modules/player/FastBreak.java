package dev.inky.client.module.modules.player;

import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

/**
 * Speeds up mining by multiplying the per-tick break delta.
 *
 * <p>Using a multiplier rather than forcing a flat 1.0 keeps unbreakable blocks unbreakable:
 * their delta is 0, and 0 times anything is still 0, which avoids the ghost-block desync a
 * forced value causes.
 */
public class FastBreak extends Module {

    public static FastBreak INSTANCE;

    public final NumberSetting<Float> speed = register(
        new NumberSetting<>("Speed", "Break-speed multiplier", 5.0f, 1.0f, 12.0f)
    );

    public FastBreak() {
        super("FastBreak", "Mine blocks significantly faster", Category.PLAYER);
        INSTANCE = this;
    }

    public float getMultiplier() { return speed.asFloat(); }
}
