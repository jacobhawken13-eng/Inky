package dev.inky.client.module.modules.player;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.mixin.FishingHookAccessor;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;

import java.util.Random;

/**
 * Automatic fishing.
 *
 * <p>Bites are read from the hook synced bite flag, which the server sets at exactly the moment
 * a fish takes the bait. The previous version guessed from bobber velocity, which also fires on
 * waves, splashes and the hook landing, so it reeled in early.
 */
public class AutoFish extends Module {

    public final NumberSetting<Integer> recastDelay = register(new NumberSetting<>("Recast Delay", "Ticks before recasting", 14, 4, 60));
    public final BooleanSetting fastRecast = register(new BooleanSetting("Fast Recast",
        "Cast again almost immediately after reeling in, about 5% more catches an hour", false));
    public final BooleanSetting autoCast = register(new BooleanSetting("Auto Cast", "Cast automatically when idle", true));
    public final BooleanSetting background = register(new BooleanSetting("Work In Background",
        "Keep fishing while the game is tabbed out, without opening the pause menu", true));

    public static AutoFish INSTANCE;

    private final Random random = new Random();
    private int cooldown;

    public AutoFish() {
        super("AutoFish", "Catches fish automatically and recasts", Category.PLAYER);
        INSTANCE = this;
        recastDelay.visibleWhen(() -> !fastRecast.get());
    }

    @Override protected void onEnable() { cooldown = 0; }

    public void onEvent(TickEvent event) {
        // No screen check: casting and reeling need no mouse input, so a menu (including the pause
        // menu a server shows when you tab out) must not stop a bite being reeled in.
        if (mc.player == null || mc.gameMode == null) return;
        if (cooldown > 0) { cooldown--; return; }

        InteractionHand hand = rodHand();
        if (hand == null) return;

        var hook = mc.player.fishing;
        if (hook == null) {
            if (autoCast.get()) use(hand, 10);
            return;
        }

        if (((FishingHookAccessor) hook).inky$isBiting()) {
            use(hand, fastRecast.get() ? 3 + random.nextInt(2) : recastDelay.asInt() + random.nextInt(6));
        }
    }

    private void use(InteractionHand hand, int wait) {
        mc.gameMode.useItem(mc.player, hand);
        mc.player.swing(hand);
        cooldown = wait;
    }

    /** True while the lost-focus pause should be skipped so fishing continues in the background. */
    public boolean keepRunningUnfocused() {
        return isEnabled() && background.get();
    }

    private InteractionHand rodHand() {
        if (mc.player.getMainHandItem().is(Items.FISHING_ROD)) return InteractionHand.MAIN_HAND;
        if (mc.player.getOffhandItem().is(Items.FISHING_ROD)) return InteractionHand.OFF_HAND;
        return null;
    }
}
