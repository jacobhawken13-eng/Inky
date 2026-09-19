package dev.inky.client.module.modules.combat;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.world.InteractionHand;

import java.util.Random;

/** Clicks for you while the mouse button is held, at a randomised rate. */
public class AutoClicker extends Module {

    public final NumberSetting<Float> minCps = register(new NumberSetting<>("Min CPS", "Minimum clicks per second", 8f, 1f, 20f));
    public final NumberSetting<Float> maxCps = register(new NumberSetting<>("Max CPS", "Maximum clicks per second", 12f, 1f, 20f));
    public final BooleanSetting rightClick = register(new BooleanSetting("Right Click", "Drive the use button instead", false));

    private final Random random = new Random();
    private long lastClick;
    private long delay;

    public AutoClicker() {
        super("AutoClicker", "Clicks automatically while held", Category.COMBAT);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.options == null || mc.gui.screen() != null) return;

        boolean held = rightClick.get() ? mc.options.keyUse.isDown() : mc.options.keyAttack.isDown();
        if (!held) return;

        long now = System.currentTimeMillis();
        if (now - lastClick < delay) return;
        lastClick = now;
        delay = rollDelay();

        if (rightClick.get()) {
            if (mc.gameMode != null) mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        } else if (mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult hit) {
            if (Criticals.INSTANCE != null && !Criticals.INSTANCE.allowAttack(hit.getEntity())) {
                lastClick = 0; // not a click spent: hit on the way down
                return;
            }
            if (mc.gameMode != null) mc.gameMode.attack(mc.player, hit.getEntity());
            mc.player.swing(InteractionHand.MAIN_HAND);
        } else {
            mc.player.swing(InteractionHand.MAIN_HAND);
        }
    }

    private long rollDelay() {
        float lo = Math.min(minCps.asFloat(), maxCps.asFloat());
        float hi = Math.max(minCps.asFloat(), maxCps.asFloat());
        float cps = lo + random.nextFloat() * (hi - lo);
        return (long) (1000f / Math.max(0.1f, cps));
    }
}
