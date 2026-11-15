package dev.inky.client.module.modules.misc;

import dev.inky.client.InkyClient;
import dev.inky.client.core.AntiCheatDetector;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.module.modules.combat.Criticals;
import dev.inky.client.module.modules.combat.Hitbox;
import dev.inky.client.module.modules.combat.KillAura;
import dev.inky.client.module.modules.combat.Reach;
import dev.inky.client.module.modules.combat.Velocity;
import dev.inky.client.module.modules.movement.BoatFly;
import dev.inky.client.module.modules.movement.ElytraFly;
import dev.inky.client.module.modules.movement.EntityFly;
import dev.inky.client.module.modules.movement.Fly;
import dev.inky.client.module.modules.movement.Jesus;
import dev.inky.client.module.modules.movement.NoFall;
import dev.inky.client.module.modules.movement.NoSlow;
import dev.inky.client.module.modules.movement.Phase;
import dev.inky.client.module.modules.movement.Scaffold;
import dev.inky.client.module.modules.movement.Speed;
import dev.inky.client.module.modules.movement.Spider;
import dev.inky.client.module.modules.movement.Step;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Notices when a server runs an anti-cheat and makes the client safe there.
 *
 * <p>Detection uses {@link AntiCheatDetector}: the commands the server sends, and anti-cheat alerts
 * in chat. On detection it notifies you once, then (per the settings) switches Velocity to Jump
 * Reset with pushing allowed, turns off Phase clipping, puts modules that have a safe way of doing
 * their job into it (NoFall places, Criticals jumps, SafeWalk crouches, KillAura keeps to vanilla
 * reach), and pauses movement or combat modules that anti-cheats flag whatever they do. Everything it changed is put back when you leave the server or turn this off;
 * anything you switch back on yourself in the meantime is left as you set it.
 */
public class AntiCheatAware extends Module {

    public static AntiCheatAware INSTANCE;

    public final BooleanSetting fromCommands = register(new BooleanSetting("Detect From Commands",
        "Look for anti-cheat commands the server exposes", true));
    public final BooleanSetting fromAlerts = register(new BooleanSetting("Detect From Alerts",
        "Recognise anti-cheat alerts in chat, such as \"Grim > ... failed\"", true));
    public final BooleanSetting safeVelocity = register(new BooleanSetting("Safe Velocity",
        "Switch Velocity to Jump Reset and allow pushing, which anti-cheats cannot tell from normal play", true));
    public final BooleanSetting safeModes = register(new BooleanSetting("Safe Modes",
        "Switch NoFall to Place, Criticals to Jump, SafeWalk to Sneak At Edge and keep KillAura to vanilla reach", true));
    public final BooleanSetting pauseClips = register(new BooleanSetting("Pause Clips",
        "Turn off Phase vertical and wall clips (Auto Doors keeps working)", true));
    public final BooleanSetting pauseMovement = register(new BooleanSetting("Pause Movement",
        "Turn off Fly, BoatFly, EntityFly, ElytraFly, Speed, Step, Spider, Jesus, NoSlow, Scaffold, AntiHunger, Rewind, AntiVoid, GhostBridge and ClickTP", true));
    public final BooleanSetting pauseCombat = register(new BooleanSetting("Pause Reach Hacks",
        "Turn off Reach, Hitbox and Burrow, which anti-cheats catch whatever they do; the other combat modules aim and hit the way a player does", true));

    private static final List<Class<? extends Module>> MOVEMENT = List.of(
        Fly.class, BoatFly.class, EntityFly.class, ElytraFly.class, Speed.class, Step.class,
        Spider.class, Jesus.class, NoSlow.class, Scaffold.class,
        dev.inky.client.module.modules.player.AntiHunger.class, dev.inky.client.module.modules.movement.Rewind.class,
        dev.inky.client.module.modules.movement.AntiVoid.class, dev.inky.client.module.modules.movement.GhostBridge.class,
        dev.inky.client.module.modules.movement.ClickTP.class);
    /**
     * Only what cannot be done the way a player does it: Reach and Hitbox hit past what the server
     * allows, and Burrow fakes a jump with extra movement packets. The rest aim through the
     * movement packet and click after it, which such servers accept (tested against Grim).
     */
    private static final List<Class<? extends Module>> COMBAT = List.of(
        Reach.class, Hitbox.class, dev.inky.client.module.modules.combat.Burrow.class);

    private static final int SCAN_EVERY = 20;

    /** Undo steps for what was changed on this server, applied newest first. */
    private final Deque<Runnable> restores = new ArrayDeque<>();
    private AntiCheatDetector.Known detected;
    private int lastCommandCount = -1;
    private int scanTimer;

    public AntiCheatAware() {
        super("AntiCheatAware", "Detects anti-cheats and pauses risky modules on those servers", Category.MISC);
        INSTANCE = this;
        enable();

        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay || !isEnabled() || !fromAlerts.get() || detected != null) return;
            AntiCheatDetector.Known k = AntiCheatDetector.matchAlert(message.getString());
            if (k != null) mc.execute(() -> onDetected(k, "an alert in chat"));
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(this::reset));
    }

    /** The anti-cheat found on this server, or null. */
    public String detectedName() {
        return detected == null ? null : detected.name();
    }

    @Override
    protected void onDisable() {
        reset();
    }

    @Override
    public void onWorldChanged() {
        // Moving between worlds on the same server keeps the detection; leaving is handled by DISCONNECT.
    }

    public void onEvent(TickEvent event) {
        var connection = mc.getConnection();
        if (connection == null || mc.player == null || detected != null || !fromCommands.get()) return;
        if (++scanTimer < SCAN_EVERY) return;
        scanTimer = 0;

        // The server can send or update its command list after joining; scan again whenever it changes.
        int count = AntiCheatDetector.commandCount(connection);
        if (count == lastCommandCount) return;
        lastCommandCount = count;
        AntiCheatDetector.Known k = AntiCheatDetector.scanCommands(connection);
        if (k != null) onDetected(k, "its commands");
    }

    private void onDetected(AntiCheatDetector.Known k, String source) {
        if (detected != null || !isEnabled()) return;
        detected = k;
        InkyClient.LOG.info("AntiCheatAware: {} detected from {}", k.name(), source);

        int paused = makeSafe();
        InkyClient.NOTIFICATIONS.push(k.name() + " anti-cheat detected" + (paused > 0 ? ", " + paused + " changes made" : ""), false);
    }

    /** Applies the safety settings. Returns how many changes it made. */
    private int makeSafe() {
        int changes = 0;

        Velocity velocity = InkyClient.MODULE_MANAGER.get(Velocity.class);
        if (safeVelocity.get() && velocity != null && velocity.isEnabled()) {
            Velocity.Mode mode = velocity.mode.getValue();
            boolean entity = velocity.noEntityPush.get(), water = velocity.noWaterPush.get(), block = velocity.noBlockPush.get();
            if (mode != Velocity.Mode.JUMP_RESET || entity || water || block) {
                velocity.mode.setValueByName("JUMP_RESET");
                velocity.noEntityPush.setValue(false);
                velocity.noWaterPush.setValue(false);
                velocity.noBlockPush.setValue(false);
                restores.push(() -> {
                    velocity.mode.setValueByName(mode.name());
                    velocity.noEntityPush.setValue(entity);
                    velocity.noWaterPush.setValue(water);
                    velocity.noBlockPush.setValue(block);
                });
                changes++;
            }
        }

        if (safeModes.get()) changes += safeModes();

        Phase phase = InkyClient.MODULE_MANAGER.get(Phase.class);
        if (pauseClips.get() && phase != null && phase.isEnabled() && (phase.verticalClip.get() || phase.wallClip.get())) {
            boolean vertical = phase.verticalClip.get(), wall = phase.wallClip.get();
            phase.verticalClip.setValue(false);
            phase.wallClip.setValue(false);
            restores.push(() -> {
                phase.verticalClip.setValue(vertical);
                phase.wallClip.setValue(wall);
            });
            changes++;
        }

        if (pauseMovement.get()) changes += pause(MOVEMENT);
        if (pauseCombat.get()) changes += pause(COMBAT);
        return changes;
    }

    /**
     * Modes that do the same job in a way the server sees as normal play: NoFall places its
     * landing item instead of faking the ground, Criticals jumps instead of faking a hop, and
     * SafeWalk crouches for real at edges instead of holding you back on your side only.
     */
    private int safeModes() {
        int changes = 0;
        var noFall = InkyClient.MODULE_MANAGER.get(dev.inky.client.module.modules.movement.NoFall.class);
        if (noFall != null && noFall.mode.getValue() != dev.inky.client.module.modules.movement.NoFall.Mode.PLACE) {
            String was = noFall.mode.getValue().name();
            noFall.mode.setValueByName("PLACE");
            restores.push(() -> noFall.mode.setValueByName(was));
            changes++;
        }
        var crits = InkyClient.MODULE_MANAGER.get(Criticals.class);
        if (crits != null && crits.mode.getValue() != Criticals.Mode.JUMP) {
            String was = crits.mode.getValue().name();
            crits.mode.setValueByName("JUMP");
            restores.push(() -> crits.mode.setValueByName(was));
            changes++;
        }
        // Past the vanilla reach of 3 blocks, or through a wall, every hit is flagged.
        var aura = InkyClient.MODULE_MANAGER.get(KillAura.class);
        if (aura != null && (aura.range.asDouble() > 3.0 || aura.wallRange.asDouble() > 0)) {
            double range = aura.range.asDouble(), walls = aura.wallRange.asDouble();
            aura.range.setValueRaw(Math.min(range, 3.0));
            aura.wallRange.setValueRaw(0);
            restores.push(() -> { aura.range.setValueRaw(range); aura.wallRange.setValueRaw(walls); });
            changes++;
        }
        var safeWalk = InkyClient.MODULE_MANAGER.get(dev.inky.client.module.modules.movement.SafeWalk.class);
        if (safeWalk != null && !safeWalk.sneakAtEdge.get()) {
            safeWalk.sneakAtEdge.setValue(true);
            restores.push(() -> safeWalk.sneakAtEdge.setValue(false));
            changes++;
        }
        return changes;
    }

    private int pause(List<Class<? extends Module>> classes) {
        int changes = 0;
        for (Class<? extends Module> cls : classes) {
            Module m = InkyClient.MODULE_MANAGER.get(cls);
            if (m == null || !m.isEnabled()) continue;
            m.disable();
            // Re-enable on restore only if it is still off, so a module you switched on yourself is untouched.
            restores.push(() -> { if (!m.isEnabled()) m.enable(); });
            changes++;
        }
        return changes;
    }

    /** Puts back everything changed on this server and forgets the detection. */
    private void reset() {
        boolean hadChanges = !restores.isEmpty();
        while (!restores.isEmpty()) restores.pop().run();
        if (hadChanges) InkyClient.LOG.info("AntiCheatAware: restored modules after leaving {}", detectedName());
        detected = null;
        lastCommandCount = -1;
        scanTimer = 0;
    }
}
