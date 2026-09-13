package dev.inky.client.module.modules.render;

import dev.inky.client.core.GammaOverride;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

/** Forces the gamma past the vanilla cap so the world is fully lit. */
public class Fullbright extends Module {

    public static Fullbright INSTANCE;

    public final NumberSetting<Double> gamma = register(
        new NumberSetting<>("Gamma", "Brightness level, vanilla maximum is 1.0", 16.0, 1.0, 16.0));

    public Fullbright() {
        super("Fullbright", "Removes darkness without torches", Category.RENDER);
        INSTANCE = this;
    }

    @Override protected void onEnable()  { GammaOverride.claim(gamma.asDouble()); }
    @Override protected void onDisable() { GammaOverride.release(); }

    @Override
    protected void onSettingChanged() {
        if (isEnabled()) GammaOverride.update(gamma.asDouble());
    }
}
