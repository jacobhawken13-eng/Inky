package dev.inky.client.module.modules.render;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.util.Mth;

/**
 * Narrows the field of view.
 *
 * <p>The camera mixin divides the FOV by {@link #currentFactor()}, which eases toward the target
 * zoom every frame (and back out after Zoom turns off). While zoomed, the scroll wheel zooms
 * further in or out, and mouse turning is scaled down so aiming stays steady.
 */
public class Zoom extends Module {

    public static Zoom INSTANCE;

    public final NumberSetting<Float> divisor = register(
        new NumberSetting<>("Divisor", "How far to zoom in", 4.0f, 1.5f, 12.0f));
    public final BooleanSetting scrollZoom = register(new BooleanSetting("Scroll To Zoom",
        "Scroll the mouse wheel to zoom further in or out", true));
    public final BooleanSetting smooth = register(new BooleanSetting("Smooth Zoom",
        "Ease in and out instead of snapping", true));
    public final BooleanSetting lowerSensitivity = register(new BooleanSetting("Lower Sensitivity",
        "Slow the mouse while zoomed, so aiming stays steady", true));

    private float scrollFactor = 1f;
    private float current = 1f;
    private long lastNanos;

    public Zoom() {
        super("Zoom", "Zooms the view in", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    protected void onEnable() { scrollFactor = 1f; }

    /** True while the scroll wheel should zoom instead of changing the hotbar slot. */
    public boolean capturesScroll() {
        return isEnabled() && scrollZoom.get() && mc.gui.screen() == null;
    }

    public void onScroll(double amount) {
        if (amount == 0) return;
        scrollFactor = Mth.clamp(scrollFactor * (amount > 0 ? 1.25f : 0.8f), 0.25f, 8f);
    }

    private float target() {
        return isEnabled() ? Math.max(1f, divisor.asFloat() * scrollFactor) : 1f;
    }

    /** The zoom factor for this frame, eased toward its target. Called once per frame by the camera. */
    public float currentFactor() {
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 0f : Math.min(0.1f, (now - lastNanos) / 1.0e9f);
        lastNanos = now;
        float t = target();
        current = smooth.get() ? current + (t - current) * (1f - (float) Math.exp(-dt * 12f)) : t;
        if (Math.abs(current - t) < 0.001f) current = t;
        return current;
    }

    /** Multiplier for mouse turning: 1 unless zoomed with Lower Sensitivity on. */
    public float sensitivityScale() {
        return lowerSensitivity.get() && current > 1.001f ? 1f / current : 1f;
    }
}
