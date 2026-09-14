package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Better elytra flight.
 *
 * <ul>
 *   <li><b>Control</b>: exact movement while gliding, like Fly's Motion mode. You go where you press,
 *       hover when you let go, Jump rises and Sneak dives. Applied in {@code Entity.move}.</li>
 *   <li><b>Boost</b>: normal gliding with an extra push along your view while holding forward,
 *       capped at Flight Speed.</li>
 * </ul>
 * Auto Takeoff opens the elytra as soon as you start falling, and Firework Boost uses a firework
 * from your hotbar whenever you slow down.
 */
public class ElytraFly extends Module {

    public static ElytraFly INSTANCE;

    public enum Mode { CONTROL, BOOST }

    public final EnumSetting<Mode> mode = register(new EnumSetting<>("Mode",
        "Control moves exactly where you press; Boost adds a push to normal gliding", Mode.CONTROL));
    public final NumberSetting<Float> flightSpeed = register(new NumberSetting<>("Flight Speed",
        "Speed in blocks per second", 30f, 5f, 100f));
    public final NumberSetting<Float> verticalSpeed = register(new NumberSetting<>("Vertical Speed",
        "Rise and dive speed in blocks per second (Jump / Sneak)", 12f, 1f, 40f));
    public final NumberSetting<Float> boostStrength = register(new NumberSetting<>("Boost Strength",
        "Extra push per tick while holding forward", 0.05f, 0.01f, 0.2f));
    public final BooleanSetting autoTakeoff = register(new BooleanSetting("Auto Takeoff",
        "Open the elytra automatically when you start falling", true));
    public final BooleanSetting fireworks = register(new BooleanSetting("Firework Boost",
        "Use a firework from your hotbar when you slow down", false));
    public final NumberSetting<Float> fireworkDelay = register(new NumberSetting<>("Firework Delay",
        "Seconds between fireworks", 3f, 1f, 10f));

    private int takeoffCooldown, fireworkCooldown;

    public ElytraFly() {
        super("ElytraFly", "Exact elytra control, auto takeoff and firework boosts", Category.MOVEMENT);
        INSTANCE = this;
        verticalSpeed.visibleWhen(() -> mode.getValue() == Mode.CONTROL);
        boostStrength.visibleWhen(() -> mode.getValue() == Mode.BOOST);
        fireworkDelay.visibleWhen(fireworks::get);
    }

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null) return;
        if (takeoffCooldown > 0) takeoffCooldown--;
        if (fireworkCooldown > 0) fireworkCooldown--;

        if (autoTakeoff.get() && takeoffCooldown == 0 && !p.onGround() && !p.isFallFlying() && !p.isPassenger()
                && !p.getAbilities().flying && !p.isInWater() && p.getDeltaMovement().y < -0.25) {
            takeoffCooldown = 10;
            // The same two steps vanilla takes when you press jump in mid-air.
            if (p.tryToStartFallFlying()) {
                p.connection.send(new ServerboundPlayerCommandPacket(p, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
            }
        }
        if (!p.isFallFlying()) return;

        if (mode.getValue() == Mode.BOOST && p.input.keyPresses.forward()) {
            Vec3 v = p.getDeltaMovement().add(p.getLookAngle().scale(boostStrength.asDouble()));
            double max = flightSpeed.asDouble() / 20.0;
            if (v.length() > max) v = v.normalize().scale(max);
            p.setDeltaMovement(v);
        }

        Vec3 v = p.getDeltaMovement();
        if (fireworks.get() && fireworkCooldown == 0 && Math.hypot(v.x, v.z) < flightSpeed.asDouble() / 40.0) {
            int slot = InventoryUtil.findItemHotbar(Items.FIREWORK_ROCKET);
            if (slot >= 0) {
                int previous = p.getInventory().getSelectedSlot();
                InventoryUtil.switchToSlot(slot);
                mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
                InventoryUtil.switchToSlot(previous);
                fireworkCooldown = Math.round(fireworkDelay.asFloat() * 20);
            }
        }
    }

    /** Control mode: the movement to use while gliding, or null to leave it alone. */
    public Vec3 modify(Vec3 delta) {
        LocalPlayer p = mc.player;
        if (!isEnabled() || p == null || !p.isFallFlying() || mode.getValue() != Mode.CONTROL) return null;
        var keys = p.input.keyPresses;
        double forward = (keys.forward() ? 1 : 0) - (keys.backward() ? 1 : 0);
        double strafe = (keys.left() ? 1 : 0) - (keys.right() ? 1 : 0);
        double len = Math.sqrt(forward * forward + strafe * strafe);
        if (len > 1) { forward /= len; strafe /= len; }
        double h = flightSpeed.asDouble() / 20.0;
        double yaw = Math.toRadians(p.getYRot());
        double x = (-Math.sin(yaw) * forward + Math.cos(yaw) * strafe) * h;
        double z = (Math.cos(yaw) * forward + Math.sin(yaw) * strafe) * h;
        double vs = verticalSpeed.asDouble() / 20.0;
        double y = keys.jump() && !keys.shift() ? vs : (keys.shift() && !keys.jump() ? -vs : 0);
        Vec3 out = new Vec3(x, y, z);
        p.setDeltaMovement(out);
        return out;
    }
}
