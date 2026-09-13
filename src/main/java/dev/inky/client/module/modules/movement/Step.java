package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;

/** Walk straight up full blocks by raising the step-height attribute. */
public class Step extends Module {

    private static final double VANILLA_STEP = 0.6;

    public final NumberSetting<Float> height = register(
        new NumberSetting<>("Height", "Step-up height in blocks", 1.0f, 0.6f, 3.0f));

    public Step() {
        super("Step", "Walk up full blocks as if they were slabs", Category.MOVEMENT);
    }

    public void onEvent(TickEvent event) { setStep(height.asFloat()); }

    @Override
    protected void onDisable() { setStep(VANILLA_STEP); }

    @Override
    public void onWorldChanged() { setStep(VANILLA_STEP); }

    private void setStep(double value) {
        if (mc.player == null) return;
        AttributeInstance inst = mc.player.getAttribute(Attributes.STEP_HEIGHT);
        if (inst != null) inst.setBaseValue(value);
    }
}
