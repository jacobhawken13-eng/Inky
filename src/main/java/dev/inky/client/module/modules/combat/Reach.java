package dev.inky.client.module.modules.combat;

import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

/** Extends interaction range. The player mixin raises the range attributes while enabled. */
public class Reach extends Module {

    public static Reach INSTANCE;

    public final NumberSetting<Double> entityRange = register(
        new NumberSetting<>("Entity Range", "Entity interaction range", 3.5, 3.0, 6.0));
    public final NumberSetting<Double> blockRange = register(
        new NumberSetting<>("Block Range", "Block interaction range", 4.5, 4.5, 6.0));

    public Reach() {
        super("Reach", "Extends how far you can hit and place", Category.COMBAT);
        INSTANCE = this;
    }

    public double getEntityRange() { return entityRange.asDouble(); }
    public double getBlockRange()  { return blockRange.asDouble(); }
}
