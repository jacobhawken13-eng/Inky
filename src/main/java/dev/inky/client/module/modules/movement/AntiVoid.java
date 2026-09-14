package dev.inky.client.module.modules.movement;

import dev.inky.client.InkyClient;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.player.LocalPlayer;

/**
 * Saves you from falling out of the world.
 *
 * <p>Once you fall below the bottom of the world (the void starts hurting 64 blocks further
 * down): Fly switches Fly on so you can steer back and land, and turns it off again when you touch
 * the ground; Rise keeps pushing you back up to the bottom of the world while you steer. It stays
 * out of the way when you are already flying, for example with Phase's Void Hover.
 */
public class AntiVoid extends Module {

    public enum Mode { FLY, RISE }

    public final EnumSetting<Mode> mode = register(new EnumSetting<>("Mode",
        "Fly switches Fly on so you can steer back; Rise pushes you back up to the bottom of the world", Mode.FLY));

    private boolean enabledFly;

    public AntiVoid() {
        super("AntiVoid", "Stops you falling into the void", Category.MOVEMENT);
    }

    @Override
    protected void onDisable() {
        if (enabledFly && Fly.INSTANCE != null && Fly.INSTANCE.isEnabled()) Fly.INSTANCE.disable();
        enabledFly = false;
    }

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        Fly fly = Fly.INSTANCE;

        if (enabledFly) {
            if (fly == null || !fly.isEnabled()) enabledFly = false;
            else if (p.onGround()) { fly.disable(); enabledFly = false; }
            return;
        }
        if (p.getY() >= mc.level.getMinY() || p.getDeltaMovement().y >= 0) return;
        if (p.getAbilities().flying || p.isFallFlying() || p.isPassenger()) return;
        if (fly != null && fly.isEnabled()) return;

        switch (mode.getValue()) {
            case FLY -> {
                if (fly == null) return;
                fly.enable();
                enabledFly = true;
                InkyClient.NOTIFICATIONS.push("AntiVoid: Fly is on, steer back and land", true);
            }
            case RISE -> p.setDeltaMovement(p.getDeltaMovement().x, 0.5, p.getDeltaMovement().z);
        }
    }
}
