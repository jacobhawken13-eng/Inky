package dev.inky.client.module.modules.render;

import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

/** Narrows the field of view. The game-renderer mixin divides the FOV while enabled. */
public class Zoom extends Module {

    public static Zoom INSTANCE;

    public final NumberSetting<Float> divisor = register(
        new NumberSetting<>("Divisor", "How far to zoom in", 4.0f, 1.5f, 12.0f));

    public Zoom() {
        super("Zoom", "Zooms the view in", Category.RENDER);
        INSTANCE = this;
    }

    public float getDivisor() { return divisor.asFloat(); }
}
