package dev.inky.client.module.modules.baritone;

import dev.inky.client.core.setting.NumberSetting;

/** Harvests ripe crops and replants them, using seeds from your inventory. */
public class Farm extends BaritoneTask {

    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range",
        "How far from where you start to farm, in blocks; 0 has no limit", 32, 0, 256));

    public Farm() {
        super("Farm", "Harvests ripe crops around you and replants them");
    }

    @Override
    protected String command() {
        return range.asInt() > 0 ? "farm " + range.asInt() : "farm";
    }

    @Override
    protected String processGetter() {
        return "getFarmProcess";
    }

    @Override
    public String getInfo() {
        return range.asInt() > 0 ? range.asInt() + "m" : null;
    }
}
