package dev.inky.client.module.modules.baritone;

import dev.inky.client.InkyClient;
import dev.inky.client.baritone.BaritoneBridge;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

/**
 * A Baritone job as a module: turning it on starts the job, turning it off stops Baritone.
 *
 * <p>Only one job runs at a time; starting another hands over without a stop in between, so
 * Baritone goes straight to the new job. When Baritone finishes (or you stop it with its own
 * {@code #stop}), the module turns itself off.
 */
public abstract class BaritoneTask extends Module {

    private static BaritoneTask running;

    private boolean started;
    private int ticksRunning, idleChecks;

    protected BaritoneTask(String name, String description) {
        super(name, description, Category.BARITONE);
    }

    /** The Baritone command that starts this job, or null after telling the player why it cannot start. */
    protected abstract String command();

    /** The {@code IBaritone} getter for the process that runs this job. */
    protected abstract String processGetter();

    /** Jobs like Follow never end on their own; the message then says stopped rather than finished. */
    protected boolean finishes() { return true; }

    protected void note(String message) {
        InkyClient.NOTIFICATIONS.push(message, false);
    }

    /** Stops whatever Baritone is doing, including jobs started with its own # commands. */
    public static void stopAll() {
        if (running != null && running.isEnabled()) running.disable();
        else BaritoneBridge.command("stop");
    }

    @Override
    protected void onEnable() {
        started = false;
        ticksRunning = 0;
        idleChecks = 0;
        if (mc.player == null) {
            note(getName() + ": join a world first");
            disable();
            return;
        }
        BaritoneSettings.pushAll();
        String command = command();
        if (command == null) {
            disable();
            return;
        }
        if (running != null && running != this && running.isEnabled()) running.handOver();
        if (!BaritoneBridge.command(command)) {
            note(getName() + ": Baritone did not accept \"" + command + "\"");
            disable();
            return;
        }
        running = this;
        started = true;
    }

    @Override
    protected void onDisable() {
        if (started && running == this) {
            BaritoneBridge.command("stop");
            running = null;
        }
        started = false;
    }

    /** Turns off without stopping Baritone, because another job is taking over. */
    private void handOver() {
        started = false;
        if (running == this) running = null;
        disable();
    }

    @Override
    public void onWorldChanged() {
        if (isEnabled()) handOver();
    }

    public void onEvent(TickEvent event) {
        if (!started || mc.player == null) return;
        // Give Baritone a couple of seconds to plan before judging whether the job has ended.
        if (++ticksRunning < 40 || ticksRunning % 10 != 0) return;
        if (BaritoneBridge.processActive(processGetter()) || BaritoneBridge.isPathing()) {
            idleChecks = 0;
            return;
        }
        if (++idleChecks < 2) return;
        note(getName() + (finishes() ? " finished" : " stopped"));
        handOver();
    }
}
