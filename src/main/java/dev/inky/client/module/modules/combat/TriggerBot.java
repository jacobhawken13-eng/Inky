package dev.inky.client.module.modules.combat;

import dev.inky.client.core.TargetTracker;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;

/** Attacks whatever the crosshair is already on. */
public class TriggerBot extends Module {

    public final NumberSetting<Integer> delay = register(
        new NumberSetting<>("Delay", "Ticks between attacks", 2, 0, 20));
    public final BooleanSetting syncCooldown = register(
        new BooleanSetting("Sync Cooldown", "Wait for the vanilla attack cooldown", true));

    private int ticks;

    public TriggerBot() {
        super("TriggerBot", "Attacks whatever you are looking at", Category.COMBAT);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.gameMode == null) return;
        if (++ticks < delay.asInt()) return;
        ticks = 0;

        if (syncCooldown.get() && mc.player.getAttackStrengthScale(0f) < 1.0f) return;
        if (!(mc.hitResult instanceof EntityHitResult hit)) return;
        if (!(hit.getEntity() instanceof LivingEntity target) || target == mc.player) return;
        if (!target.isAlive()) return;
        if (dev.inky.client.core.FriendManager.INSTANCE.isFriend(target)) return;

        TargetTracker.set(target);
        if (Criticals.INSTANCE != null && !Criticals.INSTANCE.allowAttack(target)) return; // hit on the way down
        mc.gameMode.attack(mc.player, target);
        mc.player.swing(InteractionHand.MAIN_HAND);
    }
}
