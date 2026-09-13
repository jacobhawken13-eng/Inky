package dev.inky.client.module.modules.misc;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.world.InteractionHand;

import java.util.Random;

/** Performs small periodic actions so the server does not kick you for inactivity. */
public class AntiAFK extends Module {

    public final NumberSetting<Integer> interval = register(new NumberSetting<>("Interval", "Seconds between actions", 20, 2, 120));
    public final BooleanSetting swing  = register(new BooleanSetting("Swing",  "Swing your arm",  true));
    public final BooleanSetting rotate = register(new BooleanSetting("Rotate", "Twitch the view", true));
    public final BooleanSetting jump   = register(new BooleanSetting("Jump",   "Hop in place",    false));

    private final Random random = new Random();
    private int ticks;
    /** Ticks until the jump key is released. The old version pressed it and never let go. */
    private int jumpRelease;

    public AntiAFK() {
        super("AntiAFK", "Avoids inactivity kicks with small movements", Category.MISC);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.options == null) return;

        if (jumpRelease > 0 && --jumpRelease == 0) mc.options.keyJump.setDown(false);

        if (++ticks < interval.asInt() * 20) return;
        ticks = 0;

        if (swing.get())  mc.player.swing(InteractionHand.MAIN_HAND);
        if (rotate.get()) mc.player.setYRot(mc.player.getYRot() + (random.nextFloat() * 20f - 10f));
        if (jump.get() && mc.player.onGround()) {
            mc.options.keyJump.setDown(true);
            jumpRelease = 2;
        }
    }

    @Override
    protected void onDisable() {
        if (mc.options != null && jumpRelease > 0) mc.options.keyJump.setDown(false);
        jumpRelease = 0;
    }
}
