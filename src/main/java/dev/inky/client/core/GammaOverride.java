package dev.inky.client.core;

import dev.inky.client.mixin.OptionInstanceAccessor;
import dev.inky.client.mixin.OptionsAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;

/**
 * Single owner of the gamma override.
 *
 * <p>Fullbright and XRay both want full brightness, and both used to save and restore the value
 * independently. Enabling one while the other was active captured the already-boosted value as
 * the original, so turning them off in the wrong order left gamma permanently pinned at maximum
 * and wrote that into options.txt.
 *
 * <p>Here the real value is captured once, when the first claimant appears, and restored once,
 * when the last one releases.
 *
 * <p>Claims are counted even before the game options exist. Modules restored as enabled from the
 * config are enabled during start-up, and that claim used to be dropped silently, so Fullbright
 * showed as on but never applied until toggled. {@link #tick()} applies a pending claim as soon as
 * the options are available.
 */
public final class GammaOverride {

    private static double savedGamma;
    private static boolean captured;
    private static int claims;
    private static double desired = 16.0;
    /** While true (StreamProof active) the real gamma stays applied; claims are remembered. */
    private static boolean suspended;

    private GammaOverride() {}

    @SuppressWarnings("unchecked")
    private static OptionInstance<Double> option() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null) return null;
        return ((OptionsAccessor) (Object) mc.options).inky$gamma();
    }

    @SuppressWarnings("unchecked")
    private static void write(OptionInstance<Double> opt, double value) {
        ((OptionInstanceAccessor<Double>) (Object) opt).inky$setValue(value);
    }

    /** Captures the real value on first use, then writes whatever should currently apply. */
    private static void apply() {
        if (claims <= 0) return;
        OptionInstance<Double> opt = option();
        if (opt == null) return;
        if (!captured) {
            savedGamma = opt.get();
            captured = true;
        }
        write(opt, suspended ? savedGamma : desired);
    }

    /** Registers a claim on full brightness. Balanced by {@link #release()}. */
    public static void claim(double value) {
        claims++;
        desired = value;
        apply();
    }

    /** Updates the brightness while at least one claim is active. */
    public static void update(double value) {
        desired = value;
        apply();
    }

    /** Drops one claim, restoring the original value when the last one goes. */
    public static void release() {
        if (claims <= 0) return;
        claims--;
        if (claims == 0 && captured) {
            OptionInstance<Double> opt = option();
            if (opt != null) write(opt, savedGamma);
            captured = false;
        }
    }

    /** Applies a claim made before the game options existed. Cheap; called every client tick. */
    public static void tick() {
        if (claims > 0 && !captured) apply();
    }

    /**
     * Suspends or resumes the override without dropping claims. StreamProof suspends it so the
     * captured frame is lit normally; the overlay shows the brightened view instead.
     */
    public static void setSuspended(boolean value) {
        if (suspended == value) return;
        suspended = value;
        apply();
    }

    /** True while anything is holding the override. */
    public static boolean active() { return claims > 0; }

    public static double desired() { return desired; }
}
