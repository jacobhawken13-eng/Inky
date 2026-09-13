package dev.inky.client.module.modules.misc;

import dev.inky.client.InkyClient;
import dev.inky.client.core.AntiCheatDetector;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.module.modules.combat.AimBot;
import dev.inky.client.module.modules.combat.AutoAnchor;
import dev.inky.client.module.modules.combat.AutoClicker;
import dev.inky.client.module.modules.combat.AutoCrystal;
import dev.inky.client.module.modules.combat.BowAimbot;
import dev.inky.client.module.modules.combat.Criticals;
import dev.inky.client.module.modules.combat.Hitbox;
import dev.inky.client.module.modules.combat.KillAura;
import dev.inky.client.module.modules.combat.Reach;
import dev.inky.client.module.modules.combat.TriggerBot;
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
 * Reset with pushing allowed, turns off Phase clipping, and pauses movement or combat modules that
 * anti-cheats flag. Everything it changed is put back when you leave the server or turn this off;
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
    public final BooleanSetting pauseClips = register(new BooleanSetting("Pause Clips",
        "Turn off Phase vertical and wall clips (Auto Doors keeps working)", true));
    public final BooleanSetting pauseMovement = register(new BooleanSetting("Pause Movement",
        "Turn off Fly, BoatFly, EntityFly, ElytraFly, Speed, Step, Spider, Jesus, NoSlow, NoFall and Scaffold", true));
    public final BooleanSetting pauseCombat = register(new BooleanSetting("Pause Combat",
        "Turn off KillAura, AimBot, TriggerBot, Reach, Hitbox, Criticals, AutoCrystal, AutoAnchor, BowAimbot and AutoClicker", false));

    private static final List<Class<? extends Module>> MOVEMENT = List.of(
        Fly.class, BoatFly.class, EntityFly.class, ElytraFly.class, Speed.class, Step.class,
        Spider.class, Jesus.class, NoSlow.class, NoFall.class, Scaffold.class);
    private static final List<Class<? extends Module>> COMBAT = List.of(
        KillAura.class, AimBot.class, TriggerBot.class, Reach.class, Hitbox.class, Criticals.class,
        AutoCrystal.class, AutoAnchor.class, BowAimbot.class, AutoClicker.class);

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
