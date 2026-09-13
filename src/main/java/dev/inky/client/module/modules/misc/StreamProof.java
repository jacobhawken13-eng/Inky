package dev.inky.client.module.modules.misc;

import dev.inky.client.InkyClient;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.core.streamproof.StreamProofOverlay;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

/**
 * Keeps client visuals out of streams, recordings, screen shares and screenshots.
 *
 * <p>While enabled, the ClickGUI, HUD, notifications and world ESP are drawn into a private render
 * target instead of the game frame. That target is shown in a click-through window laid over the
 * game and excluded from capture by Windows, so you see everything while OBS, Discord and
 * screenshots only see the plain game.
 */
public class StreamProof extends Module {

    public static StreamProof INSTANCE;

    public final NumberSetting<Integer> overlayFps = register(
        new NumberSetting<>("Overlay FPS", "How often the hidden overlay refreshes; lower costs less FPS", 60, 15, 240)
    );
    public final BooleanSetting privateBrightness = register(
        new BooleanSetting("Private Fullbright",
            "Fullbright and XRay brightness show only on your screen; costs some FPS and adds slight view lag", true)
    );
    public final BooleanSetting hideUnfocused = register(
        new BooleanSetting("Hide When Tabbed Out", "Hide the overlay while the game is not the active window", true)
    );

    public StreamProof() {
        super("StreamProof", "Hides client visuals from OBS, Discord and screenshots while you still see them", Category.MISC);
        INSTANCE = this;
    }

    /** True when this frame's client visuals should go to the hidden overlay. */
    public static boolean active() {
        return INSTANCE != null && INSTANCE.isEnabled() && StreamProofOverlay.usable();
    }

    @Override
    protected void onEnable() {
        if (!StreamProofOverlay.supported()) {
            InkyClient.NOTIFICATIONS.push("StreamProof needs Windows", false);
            disable();
        }
    }

    @Override
    protected void onDisable() {
        StreamProofOverlay.shutdown();
    }
}
