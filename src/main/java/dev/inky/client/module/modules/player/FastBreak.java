package dev.inky.client.module.modules.player;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

/**
 * Speeds up mining by multiplying the local player's per-tick break progress.
 *
 * <p>Using a multiplier rather than forcing a flat 1.0 keeps unbreakable blocks unbreakable: their
 * progress is 0, and 0 times anything is still 0. Instant Soft Blocks breaks a block on the first
 * hit when it would take only a few ticks anyway. The server checks how long a break took, so it
 * may put a block back that broke much faster than it should.
 */
public class FastBreak extends Module {

    public static FastBreak INSTANCE;

    public final NumberSetting<Float> speed = register(
        new NumberSetting<>("Speed", "Break-speed multiplier", 5.0f, 1.0f, 12.0f));
    public final BooleanSetting instantSoft = register(new BooleanSetting("Instant Soft Blocks",
        "Break blocks at once when they would take only a few ticks (servers may put them back)", false));
    public final NumberSetting<Integer> instantTicks = register(new NumberSetting<>("Instant Under",
        "Blocks that would break in this many ticks or fewer break instantly", 3, 1, 10));

    public FastBreak() {
        super("FastBreak", "Mine blocks significantly faster", Category.PLAYER);
        INSTANCE = this;
        instantTicks.visibleWhen(instantSoft::get);
    }

    public float getMultiplier() { return speed.asFloat(); }

    /** The per-tick break progress to use in place of vanilla's for the local player. */
    public float adjust(float real) {
        if (!isEnabled() || real <= 0f) return real;
        float boosted = real * speed.asFloat();
        if (instantSoft.get() && boosted * instantTicks.asInt() >= 1f) return 1f;
        return boosted;
    }
}
