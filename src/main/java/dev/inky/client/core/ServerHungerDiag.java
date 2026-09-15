package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.movement.AutoWalk;
import dev.inky.client.module.modules.movement.ElytraFly;
import dev.inky.client.module.modules.movement.Sprint;
import dev.inky.client.module.modules.player.AntiHunger;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.Locale;

/**
 * Development aid, off unless launched with {@code -Dinky.testHungerDiag=true} straight into a
 * local dedicated server (flat world, operator). Measures the server's exact exhaustion for short
 * controlled actions: standing, walking, sprinting, jumping and sprint-jumping, each for 100 ticks
 * with AntiHunger off and then on. Before and after each phase it reads
 * {@code foodSaturationLevel} and {@code foodExhaustionLevel} with {@code /data get} and the
 * server's jump, sprint, walk and damage statistics through scoreboard objectives; the answers
 * land in the client log as chat lines right after each {@code [hungerdiag] mark} line. Mobs are
 * killed before each phase. Ends by opening an elytra with AntiHunger on.
 */
public final class ServerHungerDiag {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testHungerDiag");
    private static final String[] PHASES = { "stand", "walk", "sprint", "jump", "sprint-jump" };
    private static final String[] STATS = { "jump", "sprint_one_cm", "walk_one_cm", "fly_one_cm", "damage_taken" };
    private static final int PHASE_TICKS = 100, GAP = 30;

    private static int ticks, lastLoggedHurt = -1;
    private static BlockPos base;
    private static boolean stopped;

    private ServerHungerDiag() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || stopped || mc.player == null || mc.getConnection() == null) return;
        var p = mc.player;
        ++ticks;
        if (p.hurtTime == p.hurtDuration && p.hurtDuration > 0 && lastLoggedHurt != p.tickCount) {
            lastLoggedHurt = p.tickCount;
            InkyClient.LOG.info("[hungerdiag] HURT by {} (on ground {})", p.getLastDamageSource(), p.onGround());
        }
        if (ticks == 100) {
            base = p.blockPosition();
            command(mc, "gamemode survival");
            command(mc, "difficulty easy");
            command(mc, "time set noon");
            command(mc, "effect clear @s");
            for (String stat : STATS) command(mc, "scoreboard objectives add " + stat + " minecraft.custom:minecraft." + stat);
        }
        int start = 140;
        int slot = PHASES.length * (PHASE_TICKS + GAP);
        for (int round = 0; round < 2; round++) {
            for (int i = 0; i < PHASES.length; i++) {
                int t0 = start + round * slot + i * (PHASE_TICKS + GAP);
                String label = (round == 0 ? "OFF " : "ON ") + PHASES[i];
                if (ticks == t0 - 20) {
                    command(mc, "kill @e[type=!minecraft:player]");
                    command(mc, "effect give @s minecraft:saturation 1 255 true");
                    command(mc, f("tp @s %d.5 %d %d.5 -90 0", base.getX(), base.getY(), base.getZ() + round * 8 + i * 3));
                    AntiHunger.INSTANCE.setEnabled(round == 1);
                } else if (ticks == t0) {
                    mark(mc, label + " start");
                    boolean walk = i == 1 || i == 2 || i == 4, sprint = i == 2 || i == 4, jump = i == 3 || i == 4;
                    if (sprint) Sprint.INSTANCE.enable();
                    if (walk) AutoWalk.INSTANCE.enable();
                    if (jump) mc.options.keyJump.setDown(true);
                } else if (ticks == t0 + PHASE_TICKS) {
                    mc.options.keyJump.setDown(false);
                    AutoWalk.INSTANCE.disable();
                    Sprint.INSTANCE.disable();
                    p.setSprinting(false);
                } else if (ticks == t0 + PHASE_TICKS + 10) {
                    mark(mc, label + " end");
                }
            }
        }
        int end = start + 2 * slot;
        if (ticks == end + 10) {
            // Elytra takeoff with AntiHunger on: the server has to agree you are off the ground.
            AntiHunger.INSTANCE.enable();
            command(mc, "item replace entity @s armor.chest with minecraft:elytra");
            command(mc, f("tp @s %d.5 %d %d.5 -90 0", base.getX(), base.getY() + 40, base.getZ() - 10));
            ElytraFly elytra = ElytraFly.INSTANCE;
            elytra.mode.setValue(ElytraFly.Mode.GLIDE);
            elytra.autoTakeoff.setValue(true);
            elytra.fakeFireworks.setValue(false);
            elytra.enable();
        } else if (ticks == end + 90) {
            InkyClient.LOG.info("[hungerdiag] elytra with AntiHunger on: gliding {} (expected true)", p.isFallFlying());
            ElytraFly.INSTANCE.disable();
            command(mc, "item replace entity @s armor.chest with minecraft:air");
        } else if (ticks == end + 100) {
            AntiHunger.INSTANCE.disable();
            InkyClient.LOG.info("[hungerdiag] done");
            stopped = true;
            mc.stop();
        }
    }

    private static void mark(Minecraft mc, String label) {
        InkyClient.LOG.info("[hungerdiag] mark {}", label);
        command(mc, "data get entity @s foodSaturationLevel");
        command(mc, "data get entity @s foodExhaustionLevel");
        for (String stat : STATS) command(mc, "scoreboard players get @s " + stat);
    }

    private static void command(Minecraft mc, String command) {
        mc.getConnection().sendCommand(command);
    }

    private static String f(String format, Object... args) {
        return String.format(Locale.ROOT, format, args);
    }
}
