package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Walk up full blocks as if they were slabs, and optionally snap down off ledges. */
public class Step extends Module {

    public static Step INSTANCE;

    private static final double VANILLA_STEP = 0.6;

    public final NumberSetting<Float> height = register(new NumberSetting<>("Height",
        "Step-up height in blocks", 1.0f, 0.6f, 3.0f));
    public final BooleanSetting onlySprinting = register(new BooleanSetting("Only While Sprinting",
        "Step up only while sprinting", false));
    public final BooleanSetting pauseSneaking = register(new BooleanSetting("Pause While Sneaking",
        "Normal step height while sneaking", true));
    public final BooleanSetting reverseStep = register(new BooleanSetting("Reverse Step",
        "Snap straight down when you walk off a ledge, instead of falling", false));
    public final NumberSetting<Float> reverseHeight = register(new NumberSetting<>("Reverse Height",
        "Largest drop to snap down, in blocks", 2.0f, 0.6f, 4.0f));

    public Step() {
        super("Step", "Walk up full blocks as if they were slabs", Category.MOVEMENT);
        INSTANCE = this;
        reverseHeight.visibleWhen(reverseStep::get);
    }

    private boolean active(LocalPlayer p) {
        return isEnabled() && p != null
            && (!onlySprinting.get() || p.isSprinting())
            && (!pauseSneaking.get() || !p.isShiftKeyDown());
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null) return;
        setStep(active(mc.player) ? height.asFloat() : VANILLA_STEP);
    }

    @Override
    protected void onDisable() { setStep(VANILLA_STEP); }

    @Override
    public void onWorldChanged() { setStep(VANILLA_STEP); }

    private void setStep(double value) {
        if (mc.player == null) return;
        AttributeInstance inst = mc.player.getAttribute(Attributes.STEP_HEIGHT);
        if (inst != null && inst.getBaseValue() != value) inst.setBaseValue(value);
    }

    /**
     * Reverse Step: when this move would take you off a ledge onto ground no more than Reverse
     * Height below, move straight down onto it. Collision stops the move on the ground, so the
     * drop never overshoots. Returns null to leave the move alone.
     */
    public Vec3 modify(Vec3 delta) {
        LocalPlayer p = mc.player;
        if (!active(p) || !reverseStep.get() || !p.onGround() || delta.y > 0) return null;
        if (p.input.keyPresses.jump() || p.isInWater() || p.isInLava() || p.onClimbable() || p.isPassenger()) return null;

        AABB moved = p.getBoundingBox().move(delta.x, 0, delta.z);
        if (!p.level().noCollision(p, moved.move(0, -0.1, 0))) return null;             // still on ground after this move
        double drop = reverseHeight.asDouble();
        if (p.level().noCollision(p, moved.expandTowards(0, -drop, 0))) return null;    // nothing within range: a real fall
        return new Vec3(delta.x, -drop, delta.z);
    }
}
