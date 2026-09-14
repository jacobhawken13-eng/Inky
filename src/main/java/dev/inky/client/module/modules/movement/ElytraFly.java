package dev.inky.client.module.modules.movement;

import dev.inky.client.InkyClient;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Better elytra flight.
 *
 * <p>How vanilla gliding works, for reference: every tick gravity pulls you down, lift from your
 * pitch turns some of that fall into forward speed (looking down speeds you up, looking up trades
 * speed for height), your velocity is steered 10% of the way toward where you look, and drag keeps
 * 99% horizontally and 98% vertically. Gliding ends on the ground, in water, on a ladder, or when
 * the elytra has one use left. The server allows three times the usual movement per packet while
 * gliding.
 *
 * <ul>
 *   <li><b>Control</b>: exact movement while gliding. You go where you press, hover when you let
 *       go, Jump rises and Sneak dives. Applied in {@code Entity.move}.</li>
 *   <li><b>Boost</b>: normal gliding with an extra push along your view while holding forward,
 *       capped at Flight Speed.</li>
 *   <li><b>Glide</b>: vanilla gliding, untouched, for use with the helpers below.</li>
 * </ul>
 * Auto Takeoff opens the elytra as soon as you start falling, Firework Boost uses a firework from
 * your hotbar when you slow down, Auto Replace swaps in a fresh elytra before yours breaks, and
 * Avoid Unloaded Chunks stops you flying into terrain that has not loaded yet.
 *
 * <p>Fake Fireworks gives the rocket boost without a rocket. Vanilla movement is decided by the
 * client: the server never checks whether a rocket is pushing you. It only caps gliding moves at
 * 300 squared blocks per packet, and a rocket's top speed of about 1.7 blocks per tick is far
 * below that. So repeating a rocket's exact push for a rocket's exact lifetime looks the same
 * as real firework flight to a vanilla server, and no item is used. Anti-cheat plugins that track
 * rocket entities can still tell, because no rocket is ever spawned.
 */
public class ElytraFly extends Module {

    public static ElytraFly INSTANCE;

    public enum Mode { CONTROL, BOOST, GLIDE }
    public enum FakeTrigger { SLOW, CLICK, CHAIN }

    public final EnumSetting<Mode> mode = register(new EnumSetting<>("Mode",
        "Control moves exactly where you press; Boost adds a push to normal gliding; Glide leaves gliding alone", Mode.CONTROL));
    public final NumberSetting<Float> flightSpeed = register(new NumberSetting<>("Flight Speed",
        "Speed in blocks per second", 30f, 5f, 100f));
    public final NumberSetting<Float> verticalSpeed = register(new NumberSetting<>("Vertical Speed",
        "Rise and dive speed in blocks per second (Jump / Sneak)", 12f, 1f, 40f));
    public final NumberSetting<Float> boostStrength = register(new NumberSetting<>("Boost Strength",
        "Extra push per tick while holding forward", 0.05f, 0.01f, 0.2f));
    public final BooleanSetting autoPilot = register(new BooleanSetting("Auto Pilot",
        "Fly forward without holding the key", false));
    public final BooleanSetting autoTakeoff = register(new BooleanSetting("Auto Takeoff",
        "Open the elytra automatically when you start falling", true));
    public final BooleanSetting fireworks = register(new BooleanSetting("Firework Boost",
        "Use a firework from your hotbar when you slow down", false));
    public final NumberSetting<Float> fireworkDelay = register(new NumberSetting<>("Firework Delay",
        "Seconds between fireworks", 3f, 1f, 10f));
    public final BooleanSetting fakeFireworks = register(new BooleanSetting("Fake Fireworks",
        "Rocket boosts without a firework: the exact push a real rocket gives, for as long as one burns", false));
    public final EnumSetting<FakeTrigger> fakeTrigger = register(new EnumSetting<>("Fake Trigger",
        "Slow: when you slow down. Click: right-click while gliding. Chain: a new rocket as soon as one burns out", FakeTrigger.CLICK));
    public final NumberSetting<Integer> fakeFlight = register(new NumberSetting<>("Fake Flight Duration",
        "Matches a rocket's flight duration; each level burns about half a second longer", 3, 1, 3));
    public final BooleanSetting fakeEffects = register(new BooleanSetting("Fake Effects",
        "Swing your arm and play the launch sound and spark trail, like a real rocket", true));
    public final BooleanSetting autoReplace = register(new BooleanSetting("Auto Replace",
        "Put on a fresh elytra from your inventory before the one you wear breaks", true));
    public final NumberSetting<Integer> replaceAt = register(new NumberSetting<>("Replace At",
        "Uses left at which the elytra is swapped (it stops working at 1)", 5, 2, 50));
    public final BooleanSetting noUnloaded = register(new BooleanSetting("Avoid Unloaded Chunks",
        "Stop before flying into chunks that have not loaded, where you would hit terrain you cannot see", true));
    public final BooleanSetting stopInWater = register(new BooleanSetting("Stop In Water",
        "Let go of Control mode in water and lava", true));

    private int takeoffCooldown, fireworkCooldown, replaceCooldown;
    /** Ticks left on the fake rocket currently pushing, or 0. */
    private int fakeRocketTicks;

    public ElytraFly() {
        super("ElytraFly", "Exact elytra control, auto takeoff, real or fake firework boosts and elytra swapping", Category.MOVEMENT);
        INSTANCE = this;
        verticalSpeed.visibleWhen(() -> mode.getValue() == Mode.CONTROL);
        boostStrength.visibleWhen(() -> mode.getValue() == Mode.BOOST);
        fireworkDelay.visibleWhen(() -> fireworks.get() || (fakeActive() && fakeTrigger.getValue() == FakeTrigger.SLOW));
        fakeFireworks.visibleWhen(() -> mode.getValue() != Mode.CONTROL);
        fakeTrigger.visibleWhen(this::fakeActive);
        fakeFlight.visibleWhen(this::fakeActive);
        fakeEffects.visibleWhen(this::fakeActive);
        replaceAt.visibleWhen(autoReplace::get);
        noUnloaded.visibleWhen(() -> mode.getValue() == Mode.CONTROL);
        stopInWater.visibleWhen(() -> mode.getValue() == Mode.CONTROL);
    }

    private boolean forwardHeld(LocalPlayer p) {
        return autoPilot.get() || p.input.keyPresses.forward();
    }

    private static int usesLeft(ItemStack stack) {
        return stack.getMaxDamage() - stack.getDamageValue();
    }

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null) return;
        if (takeoffCooldown > 0) takeoffCooldown--;
        if (fireworkCooldown > 0) fireworkCooldown--;
        if (replaceCooldown > 0) replaceCooldown--;

        if (autoReplace.get() && replaceCooldown == 0 && mc.gui.screen() == null) replaceElytra(p);

        if (autoTakeoff.get() && takeoffCooldown == 0 && !p.onGround() && !p.isFallFlying() && !p.isPassenger()
                && !p.getAbilities().flying && !p.isInWater() && p.getDeltaMovement().y < -0.25) {
            takeoffCooldown = 10;
            // The same two steps vanilla takes when you press jump in mid-air.
            if (p.tryToStartFallFlying()) {
                p.connection.send(new ServerboundPlayerCommandPacket(p, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
            }
        }
        if (!p.isFallFlying()) {
            fakeRocketTicks = 0;
            return;
        }

        if (fakeActive()) {
            Vec3 now = p.getDeltaMovement();
            if (fakeRocketTicks == 0 && fireworkCooldown == 0) {
                boolean launch = switch (fakeTrigger.getValue()) {
                    case SLOW -> Math.hypot(now.x, now.z) < flightSpeed.asDouble() / 40.0;
                    case CHAIN -> true;
                    case CLICK -> false; // launched from the right-click hook
                };
                if (launch) {
                    launchFakeRocket(p);
                    if (fakeTrigger.getValue() == FakeTrigger.SLOW) fireworkCooldown = Math.round(fireworkDelay.asFloat() * 20);
                }
            }
            if (fakeRocketTicks > 0) {
                fakeRocketTicks--;
                pushLikeRocket(p);
                debugFakeTicks++;
            }
        }

        if (mode.getValue() == Mode.BOOST && forwardHeld(p) && fakeRocketTicks == 0) {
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

    private boolean fakeActive() {
        return fakeFireworks.get() && mode.getValue() != Mode.CONTROL;
    }

    /**
     * Starts a fake rocket with the lifetime a real one would get:
     * {@code 10 * (flight + 1) + random(6) + random(7)} ticks ({@code FireworkRocketEntity}).
     */
    private void launchFakeRocket(LocalPlayer p) {
        var random = p.getRandom();
        fakeRocketTicks = 10 * (fakeFlight.asInt() + 1) + random.nextInt(6) + random.nextInt(7);
        if (fakeEffects.get()) {
            p.swing(InteractionHand.MAIN_HAND);
            mc.level.playLocalSound(p.getX(), p.getY(), p.getZ(), SoundEvents.FIREWORK_ROCKET_LAUNCH,
                SoundSource.AMBIENT, 3.0F, 1.0F, false);
        }
    }

    /**
     * One tick of a rocket attached to a gliding player, exactly as {@code FireworkRocketEntity.tick}
     * does it: the velocity moves halfway toward 1.5 blocks per tick along your view, plus a
     * tenth of your view. Run at the end of the client tick, after the player has moved, which is
     * where a real rocket's tick lands too.
     */
    private void pushLikeRocket(LocalPlayer p) {
        Vec3 look = p.getLookAngle();
        Vec3 v = p.getDeltaMovement();
        p.setDeltaMovement(v.add(
            look.x * 0.1 + (look.x * 1.5 - v.x) * 0.5,
            look.y * 0.1 + (look.y * 1.5 - v.y) * 0.5,
            look.z * 0.1 + (look.z * 1.5 - v.z) * 0.5));
        if (fakeEffects.get()) {
            var random = p.getRandom();
            mc.level.addParticle(ParticleTypes.FIREWORK, p.getX(), p.getY(), p.getZ(),
                random.nextGaussian() * 0.05, -p.getDeltaMovement().y * 0.5, random.nextGaussian() * 0.05);
        }
    }

    /** Right-click hook. Returns true when the click launched a fake rocket, so the real use is skipped. */
    public boolean fakeFireworkClick() {
        LocalPlayer p = mc.player;
        if (!isEnabled() || p == null || !p.isFallFlying() || !fakeActive() || fakeTrigger.getValue() != FakeTrigger.CLICK) return false;
        launchFakeRocket(p);
        return true;
    }

    /** Fake rocket ticks applied since launch; read by the server test. */
    public static int debugFakeTicks;

    /** Swaps a nearly broken worn elytra for the best one in the inventory: pick up, click the chest slot, put back. */
    private void replaceElytra(LocalPlayer p) {
        ItemStack worn = p.getItemBySlot(EquipmentSlot.CHEST);
        if (!worn.is(Items.ELYTRA) || usesLeft(worn) > replaceAt.asInt()) return;
        var inv = p.getInventory();
        int best = -1;
        for (int s = 0; s < 36; s++) {
            ItemStack stack = inv.getItem(s);
            if (stack.is(Items.ELYTRA) && usesLeft(stack) > replaceAt.asInt()
                    && (best < 0 || usesLeft(stack) > usesLeft(inv.getItem(best)))) {
                best = s;
            }
        }
        if (best < 0) return;
        int screenSlot = InventoryUtil.toScreenSlot(best);
        InventoryUtil.clickSlot(screenSlot);
        InventoryUtil.clickSlot(6); // chest armour slot in the player inventory menu
        InventoryUtil.clickSlot(screenSlot);
        replaceCooldown = 20;
        InkyClient.NOTIFICATIONS.push("ElytraFly: swapped in a fresh elytra", true);
    }

    /** Control mode: the movement to use while gliding, or null to leave it alone. */
    public Vec3 modify(Vec3 delta) {
        LocalPlayer p = mc.player;
        if (!isEnabled() || p == null || !p.isFallFlying() || mode.getValue() != Mode.CONTROL) return null;
        if (stopInWater.get() && (p.isInWater() || p.isInLava())) return null;
        var keys = p.input.keyPresses;
        double forward = (forwardHeld(p) ? 1 : 0) - (keys.backward() ? 1 : 0);
        double strafe = (keys.left() ? 1 : 0) - (keys.right() ? 1 : 0);
        double len = Math.sqrt(forward * forward + strafe * strafe);
        if (len > 1) { forward /= len; strafe /= len; }
        double h = flightSpeed.asDouble() / 20.0;
        double yaw = Math.toRadians(p.getYRot());
        double x = (-Math.sin(yaw) * forward + Math.cos(yaw) * strafe) * h;
        double z = (Math.cos(yaw) * forward + Math.sin(yaw) * strafe) * h;
        if (noUnloaded.get() && (x != 0 || z != 0)) {
            // Half a second ahead: an unloaded chunk has no blocks on your side, so you would fly
            // straight into terrain the server does have.
            BlockPos ahead = BlockPos.containing(p.getX() + x * 10, p.getY(), p.getZ() + z * 10);
            if (!mc.level.hasChunkAt(ahead)) { x = 0; z = 0; }
        }
        double vs = verticalSpeed.asDouble() / 20.0;
        double y = keys.jump() && !keys.shift() ? vs : (keys.shift() && !keys.jump() ? -vs : 0);
        Vec3 out = new Vec3(x, y, z);
        p.setDeltaMovement(out);
        return out;
    }
}
