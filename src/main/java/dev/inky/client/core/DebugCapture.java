package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.ui.ClickGuiScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;

/**
 * Development aid, off unless launched with {@code -Dinky.captureGui=true}: opens the ClickGUI on
 * the title screen in a fixed state, saves an exact framebuffer screenshot to
 * {@code run/screenshots}, and closes the game. Used to inspect text and shape rendering at true
 * pixels, without screenshot tools rescaling the image.
 */
public final class DebugCapture {

    private static final boolean HUD = Boolean.getBoolean("inky.captureHud");
    private static final boolean ENABLED = Boolean.getBoolean("inky.captureGui") || HUD;

    private static int stage, ticks;

    private DebugCapture() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED) return;
        switch (stage) {
            case 0 -> {
                if (mc.gui.screen() instanceof TitleScreen && ++ticks > 20) {
                    if (Boolean.getBoolean("inky.streamProof")) dev.inky.client.module.modules.misc.StreamProof.INSTANCE.enable();
                    if (Boolean.getBoolean("inky.captureFullbright")) dev.inky.client.module.modules.render.Fullbright.INSTANCE.enable();
                    if (HUD) {
                        mc.gui.setScreen(new dev.inky.client.ui.HudPreviewScreen());
                        InkyClient.NOTIFICATIONS.push("ESP enabled", true);
                        InkyClient.NOTIFICATIONS.push("AutoFish disabled", false);
                    } else {
                        ClickGuiScreen screen = new ClickGuiScreen();
                        screen.debugPreset();
                        mc.gui.setScreen(screen);
                    }
                    stage = 1;
                    ticks = 0;
                }
            }
            case 1 -> {
                if (++ticks >= 40) {
                    if (mc.gui.screen() instanceof ClickGuiScreen cg) InkyClient.LOG.info("[capture] layout {}", cg.debugLayout());
                    Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                            msg -> InkyClient.LOG.info("[capture] {}", msg.getString()));
                    if (dev.inky.client.module.modules.misc.StreamProof.active()) dev.inky.client.core.streamproof.StreamProofOverlay.requestDump();
                    stage = 2;
                    ticks = 0;
                }
            }
            case 2 -> {
                if (++ticks >= 40 + 20 * Integer.getInteger("inky.captureHoldSeconds", 0)) {
                    InkyClient.LOG.info("[capture] done");
                    stage = 3;
                    mc.stop();
                }
            }
            default -> { }
        }
    }
}
