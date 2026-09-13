package dev.inky.client.module.modules.combat;

import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

/** Grows the targeting margin used by ray casts, making entities easier to hit. */
public class Hitbox extends Module {

    public static Hitbox INSTANCE;

    public final NumberSetting<Float> expand = register(
        new NumberSetting<>("Expand", "Extra targeting margin in blocks", 0.3f, 0.05f, 1.0f));

    public Hitbox() {
        super("Hitbox", "Expands entity hitboxes for targeting", Category.COMBAT);
        INSTANCE = this;
    }

    public float getExpand() { return expand.asFloat(); }
}
