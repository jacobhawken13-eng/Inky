package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/**
 * Shared flight for vehicles the local player steers.
 *
 * <p>A vehicle you control is simulated by your own client, which then reports its position to
 * the server. Every tick the vehicle calls {@code Entity.move(SELF, delta)}; the mixin swaps that
 * delta for the one computed here, so collisions still apply but gravity, water drag and ground
 * friction do not.
 *
 * <p>Vanilla server checks this has to live with, and how:
 * <ul>
 *   <li>"moved too quickly": more than 10 blocks in one tick is rejected, so speeds are capped
 *       well below that.</li>
 *   <li>"floating a vehicle too long": a controlled vehicle in open air that does not descend by
 *       more than 1/32 of a block per tick for about four seconds gets you kicked. Anti Kick dips
 *       the vehicle slightly every two seconds and restores the height on the next tick. Glide
 *       mode sinks continuously, so it never triggers the check at all.</li>
 * </ul>
 * Servers with a stricter anti-cheat may still pull you back.
 */
public abstract class VehicleFlyModule extends Module {

    public enum Mode { FLY, GLIDE, SPEED }

    public final EnumSetting<Mode> mode = register(new EnumSetting<>("Mode",
        "Fly holds your height; Glide sinks slowly and never needs anti-kick; Speed keeps gravity and only makes you faster", Mode.FLY));
    public final NumberSetting<Float> speed = register(new NumberSetting<>("Speed",
        "Horizontal speed in blocks per second", 30f, 2f, 150f));
    public final NumberSetting<Float> verticalSpeed = register(new NumberSetting<>("Vertical Speed",
        "Up and down speed in blocks per second (Jump rises, Sprint key descends)", 14f, 1f, 40f));
    public final NumberSetting<Float> glideFall = register(new NumberSetting<>("Glide Fall",
        "How fast Glide sinks, in blocks per second", 1.2f, 0.7f, 10f));
    public final NumberSetting<Float> smoothing = register(new NumberSetting<>("Smoothing",
        "Ease speed changes; 0 is instant, higher feels floatier", 0.35f, 0f, 0.9f));
    public final BooleanSetting antiKick = register(new BooleanSetting("Anti Kick",
        "Tiny dip every 2 seconds so the server does not kick you for floating", true));
    public final BooleanSetting noFall = register(new BooleanSetting("No Fall",
        "Clear fall distance for you and the vehicle while flying", true));

    /** Ticks between anti-kick dips (the server kicks after 80 floating ticks). */
    private static final int KICK_INTERVAL = 40;
    /** Just over the server's 1/32 block descent threshold. */
    private static final double KICK_DIP = 0.05;
    private static final double MAX_STEP = 9.0; // blocks per tick; the server rejects 10+

    private Vec3 velocity = Vec3.ZERO;
    private int kickTicks;
    private boolean restoreDip;
    private Entity lastVehicle;

    protected VehicleFlyModule(String name, String description) {
        super(name, description, Category.MOVEMENT);
        glideFall.visibleWhen(() -> mode.getValue() == Mode.GLIDE);
        antiKick.visibleWhen(() -> mode.getValue() == Mode.FLY);
        verticalSpeed.visibleWhen(() -> mode.getValue() != Mode.SPEED);
    }

    /** Whether this module flies the given vehicle. */
    protected abstract boolean handles(Entity vehicle);

    /** Called each tick while this module is flying the vehicle, before it moves. */
    protected void beforeMove(LocalPlayer player, Entity vehicle) {}

    @Override
    protected void onEnable() { reset(); }

    @Override
    public void onWorldChanged() { reset(); }

    private void reset() {
        velocity = Vec3.ZERO;
        kickTicks = 0;
        restoreDip = false;
        lastVehicle = null;
    }

    /**
     * The movement to use instead of the vehicle's own for this tick, or null to leave it alone.
     * Called from {@code Entity.move} for the entity the local player is riding.
     */
    public Vec3 modify(Entity vehicle, Vec3 delta) {
        LocalPlayer p = mc.player;
        if (!isEnabled() || p == null || p.getVehicle() != vehicle || vehicle.getControllingPassenger() != p
                || !handles(vehicle)) {
            return null;
        }
        if (vehicle != lastVehicle) {
            // Start from the vehicle's current motion, so mounting mid-air or mid-water feels natural.
            reset();
            lastVehicle = vehicle;
            velocity = vehicle.getDeltaMovement();
        }
        beforeMove(p, vehicle);

        // Horizontal input relative to where you are looking.
        Vec2 input = p.input.getMoveVector();
        double forward = input.y, strafe = input.x;
        double len = Math.sqrt(forward * forward + strafe * strafe);
        if (len > 1) { forward /= len; strafe /= len; }
        double h = speed.asDouble() / 20.0;
        double yaw = Math.toRadians(p.getYRot());
        double tx = (-Math.sin(yaw) * forward + Math.cos(yaw) * strafe) * h;
        double tz = ( Math.cos(yaw) * forward + Math.sin(yaw) * strafe) * h;

        if (mode.getValue() == Mode.SPEED) {
            // Horizontal control only; gravity, water and the ground still decide the height.
            double ease = 1.0 - smoothing.asDouble();
            velocity = new Vec3(velocity.x + (tx - velocity.x) * ease, delta.y, velocity.z + (tz - velocity.z) * ease);
            return new Vec3(velocity.x, delta.y, velocity.z);
        }

        // Vertical: Jump rises, the Sprint key descends (Sneak would dismount).
        double v = verticalSpeed.asDouble() / 20.0;
        boolean up = p.input.keyPresses.jump();
        boolean down = mc.options.keySprint.isDown();
        double ty = up && !down ? v : (down && !up ? -v : 0);
        if (mode.getValue() == Mode.GLIDE && ty == 0) ty = -glideFall.asDouble() / 20.0;

        double k = 1.0 - smoothing.asDouble();
        velocity = new Vec3(
            velocity.x + (tx - velocity.x) * k,
            velocity.y + (ty - velocity.y) * k,
            velocity.z + (tz - velocity.z) * k);

        Vec3 out = velocity;
        if (mode.getValue() == Mode.FLY && antiKick.get() && !Fly.floatingIsFree(vehicle)) {
            if (restoreDip) {
                out = out.add(0, KICK_DIP, 0);
                restoreDip = false;
            } else if (++kickTicks >= KICK_INTERVAL && out.y > -KICK_DIP) {
                // One tick of real descent resets the server's floating counter.
                out = new Vec3(out.x, -KICK_DIP, out.z);
                restoreDip = velocity.y >= 0;
                kickTicks = 0;
            }
        } else {
            kickTicks = 0; // the server's count starts again whenever the vehicle is not floating
        }

        double step = out.length();
        if (step > MAX_STEP) out = out.scale(MAX_STEP / step);

        if (noFall.get()) {
            vehicle.fallDistance = 0;
            p.fallDistance = 0;
        }
        return out;
    }
}
