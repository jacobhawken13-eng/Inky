package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Flight with four feels and anti-kick.
 *
 * <ul>
 *   <li><b>Vanilla</b>: creative-style flight with its normal drift, at your chosen speed.</li>
 *   <li><b>Motion</b>: exact control. You go where you press, hover when you let go, and stop
 *       dead (or ease, with Smoothing).</li>
 *   <li><b>Glide</b>: like Motion but sinks slowly when you are not rising, so the server never
 *       sees you floating.</li>
 *   <li><b>Jetpack</b>: normal walking physics and gravity, with thrust while Jump is held.</li>
 * </ul>
 *
 * <p>Movement is applied in {@code Entity.move} through a mixin, so collisions still apply but
 * gravity and air drag do not fight the controls. Vanilla servers kick a player who floats
 * without descending for about four seconds; Anti Kick dips you a fraction of a block every two
 * seconds and restores the height on the next tick. Moves are capped below the server's
 * 10-blocks-per-tick limit. Servers with an anti-cheat plugin will still catch flight.
 */
public class Fly extends Module {

    public static Fly INSTANCE;

    public enum Mode { VANILLA, MOTION, GLIDE, JETPACK }

    public final EnumSetting<Mode> mode = register(new EnumSetting<>("Mode",
        "Vanilla drifts like creative, Motion is exact, Glide sinks slowly, Jetpack thrusts on Jump", Mode.MOTION));
    public final NumberSetting<Float> speed = register(new NumberSetting<>("Fly Speed",
        "Horizontal speed in blocks per second", 20f, 1f, 150f));
    public final NumberSetting<Float> verticalSpeed = register(new NumberSetting<>("Up/Down Speed",
        "Rise and sink speed in blocks per second (Jump up, Sneak down)", 12f, 1f, 60f));
    public final NumberSetting<Float> sprintBoost = register(new NumberSetting<>("Sprint Boost",
        "Speed multiplier while the Sprint key is held", 1.8f, 1f, 4f));
    public final NumberSetting<Float> smoothing = register(new NumberSetting<>("Smoothing",
        "Ease speed changes; 0 is instant, higher feels floatier", 0.3f, 0f, 0.9f));
    public final NumberSetting<Float> glideFall = register(new NumberSetting<>("Glide Fall",
        "How fast Glide sinks, in blocks per second", 1.5f, 0.7f, 10f));
    public final NumberSetting<Float> thrust = register(new NumberSetting<>("Jetpack Thrust",
        "Rising speed while Jump is held, in blocks per second", 10f, 2f, 40f));
    public final BooleanSetting antiKick = register(new BooleanSetting("Anti Kick",
        "Tiny dip every 2 seconds so the server does not kick you for floating", true));
    public final NumberSetting<Integer> antiKickInterval = register(new NumberSetting<>("Anti Kick Interval",
        "Ticks between dips; the server kicks after 80 ticks of floating", 40, 10, 75));
    public final BooleanSetting noFall = register(new BooleanSetting("No Fall",
        "Tell the server you are on the ground while flying, so landing does not hurt", true));
    public final BooleanSetting stopOnDisable = register(new BooleanSetting("Stop On Disable",
        "Drop your momentum when Fly turns off instead of shooting forward", true));
    public final BooleanSetting landToDisable = register(new BooleanSetting("Land To Disable",
        "Turn Fly off when you touch the ground", false));

    private static final double KICK_DIP = 0.05;   // just over the server's 1/32 block descent threshold
    private static final double MAX_STEP = 9.0;    // blocks per tick; the server rejects 10+

    private Vec3 velocity = Vec3.ZERO;
    private int kickTicks;
    private boolean restoreDip;
    private int airTicks;

    // Creative-flight state saved while Vanilla mode borrows it.
    private boolean vanillaApplied, savedMayfly, savedFlying;
    private float savedFlySpeed;

    public Fly() {
        super("Fly", "Fly with exact control, anti-kick and no fall damage", Category.MOVEMENT);
        INSTANCE = this;
        smoothing.visibleWhen(() -> mode.getValue() == Mode.MOTION || mode.getValue() == Mode.GLIDE);
        glideFall.visibleWhen(() -> mode.getValue() == Mode.GLIDE);
        thrust.visibleWhen(() -> mode.getValue() == Mode.JETPACK);
        verticalSpeed.visibleWhen(() -> mode.getValue() != Mode.JETPACK);
        antiKick.visibleWhen(() -> mode.getValue() == Mode.VANILLA || mode.getValue() == Mode.MOTION);
        antiKickInterval.visibleWhen(() -> antiKick.get() && (mode.getValue() == Mode.VANILLA || mode.getValue() == Mode.MOTION));
    }

    @Override
    protected void onEnable() {
        velocity = mc.player != null ? mc.player.getDeltaMovement() : Vec3.ZERO;
        kickTicks = 0;
        restoreDip = false;
        airTicks = 0;
    }

    @Override
    protected void onDisable() {
        releaseVanilla();
        if (mc.player != null && stopOnDisable.get()) {
            Vec3 v = mc.player.getDeltaMovement();
            mc.player.setDeltaMovement(0, Math.min(v.y, 0), 0);
        }
    }

    @Override
    public void onWorldChanged() {
        vanillaApplied = false;
        velocity = Vec3.ZERO;
    }

    private boolean flying(LocalPlayer p) {
        return isEnabled() && p != null && !p.isPassenger() && !p.isFallFlying() && !p.isSpectator();
    }

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p == null) return;

        if (mode.getValue() == Mode.VANILLA && flying(p)) applyVanilla(p);
        else releaseVanilla();

        if (flying(p) && noFall.get()) p.fallDistance = 0;

        if (landToDisable.get() && flying(p)) {
            // Ignore the first moments, so taking off from the ground does not immediately disable.
            airTicks = p.onGround() ? airTicks : airTicks + 1;
            if (p.onGround() && airTicks > 10) disable();
        }
    }

    private void applyVanilla(LocalPlayer p) {
        var abilities = p.getAbilities();
        if (!vanillaApplied) {
            savedMayfly = abilities.mayfly;
            savedFlying = abilities.flying;
            savedFlySpeed = abilities.getFlyingSpeed();
            vanillaApplied = true;
        }
        abilities.mayfly = true;
        abilities.flying = true;
        // Vanilla creative flight covers about 11 blocks per second at a flying speed of 0.05.
        float boost = mc.options.keySprint.isDown() ? sprintBoost.asFloat() : 1f;
        abilities.setFlyingSpeed(speed.asFloat() * boost * 0.0046f);
    }

    private void releaseVanilla() {
        if (!vanillaApplied) return;
        vanillaApplied = false;
        LocalPlayer p = mc.player;
        if (p == null) return;
        var abilities = p.getAbilities();
        abilities.mayfly = savedMayfly || p.isCreative() || p.isSpectator();
        abilities.flying = savedFlying && abilities.mayfly;
        abilities.setFlyingSpeed(savedFlySpeed);
    }

    /**
     * True when the server is not counting this as floating at all, so no dip is needed.
     *
     * <p>Its check ({@code ServerGamePacketListenerImpl.noBlocksAround}) only counts you as
     * floating when every block in your box, widened by a sixteenth and reaching 0.55 below your
     * feet, is air. Flying along a wall, over a roof or just above the ground is therefore free,
     * and so is flying while you may fly anyway, gliding, levitating or spectating. Dipping only
     * when it is really needed keeps the flight smooth.
     */
    static boolean floatingIsFree(net.minecraft.world.entity.Entity entity) {
        if (entity instanceof LocalPlayer p
                && (p.getAbilities().mayfly || p.isSpectator() || p.isFallFlying() || p.hasEffect(MobEffects.LEVITATION))) {
            return true;
        }
        AABB around = entity.getBoundingBox().inflate(0.0625).expandTowards(0, -0.55, 0);
        return !entity.level().getBlockStates(around).allMatch(net.minecraft.world.level.block.state.BlockState::isAir);
    }

    /** True while the packet mixin should report being on the ground. */
    public boolean shouldSpoofGround() {
        LocalPlayer p = mc.player;
        return flying(p) && noFall.get() && !p.onGround();
    }

    /**
     * The movement to use instead of the player's own for this move, or null to leave it alone.
     * Called from {@code Entity.move} for the local player.
     */
    public Vec3 modify(Vec3 delta) {
        LocalPlayer p = mc.player;
        if (!flying(p)) return null;

        var keys = p.input.keyPresses;
        boolean up = keys.jump(), down = keys.shift();
        Vec3 out;

        switch (mode.getValue()) {
            case VANILLA -> out = delta;
            case JETPACK -> out = up ? new Vec3(delta.x, Math.max(delta.y, thrust.asDouble() / 20.0), delta.z) : delta;
            default -> {
                double forward = (keys.forward() ? 1 : 0) - (keys.backward() ? 1 : 0);
                double strafe = (keys.left() ? 1 : 0) - (keys.right() ? 1 : 0);
                double len = Math.sqrt(forward * forward + strafe * strafe);
                if (len > 1) { forward /= len; strafe /= len; }
                double boost = mc.options.keySprint.isDown() ? sprintBoost.asDouble() : 1.0;
                double h = speed.asDouble() / 20.0 * boost;
                double yaw = Math.toRadians(p.getYRot());
                double tx = (-Math.sin(yaw) * forward + Math.cos(yaw) * strafe) * h;
                double tz = ( Math.cos(yaw) * forward + Math.sin(yaw) * strafe) * h;

                double v = verticalSpeed.asDouble() / 20.0;
                double ty = up && !down ? v : (down && !up ? -v : 0);
                if (mode.getValue() == Mode.GLIDE && ty == 0) ty = -glideFall.asDouble() / 20.0;

                double k = 1.0 - smoothing.asDouble();
                velocity = new Vec3(
                    velocity.x + (tx - velocity.x) * k,
                    velocity.y + (ty - velocity.y) * k,
                    velocity.z + (tz - velocity.z) * k);
                out = velocity;
            }
        }

        boolean needsAntiKick = mode.getValue() == Mode.VANILLA || mode.getValue() == Mode.MOTION;
        if (needsAntiKick && antiKick.get() && !p.onGround() && !floatingIsFree(p)) {
            if (restoreDip) {
                out = out.add(0, KICK_DIP, 0);
                restoreDip = false;
            } else if (++kickTicks >= antiKickInterval.asInt() && out.y > -KICK_DIP) {
                // One tick of real descent resets the server's floating counter. Give the height
                // back next tick unless you are deliberately sinking (smoothing leaves a hover a
                // hair below zero, which must still count as hovering).
                restoreDip = out.y > -0.01;
                out = new Vec3(out.x, -KICK_DIP, out.z);
                kickTicks = 0;
            }
        } else if (needsAntiKick) {
            kickTicks = 0; // the server's count starts again whenever you are not floating
        }

        double step = out.length();
        if (step > MAX_STEP) out = out.scale(MAX_STEP / step);

        if (mode.getValue() == Mode.MOTION || mode.getValue() == Mode.GLIDE) {
            // Keep the engine's own velocity in step, so nothing else (gravity, drag) builds up.
            p.setDeltaMovement(out);
        }
        if (noFall.get()) p.fallDistance = 0;
        debugMoves++;
        return out;
    }

    /** Moves this module has replaced since launch; read by the self-test. */
    public static int debugMoves;
}
