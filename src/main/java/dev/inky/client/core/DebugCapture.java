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
    /** Captures the ClickGUI and HUD once per theme, in a single launch. */
    private static final boolean THEMES = Boolean.getBoolean("inky.captureThemes");
    private static final boolean ENABLED = Boolean.getBoolean("inky.captureGui") || HUD || THEMES;
    private static final String[] THEME_MODULES = { "ESP", "Tracers", "Nametags", "Chams", "BlockESP" };

    private static int stage, ticks, themeIndex;

    private DebugCapture() {}

    private static void startTheme(Minecraft mc) {
        dev.inky.client.ui.core.Theme t = dev.inky.client.ui.core.Theme.values()[themeIndex];
        dev.inky.client.module.modules.misc.Interface.INSTANCE.theme.setValue(t);
        ClickGuiScreen screen = new ClickGuiScreen();
        screen.debugPreset();
        mc.gui.setScreen(screen);
    }

    private static void grab(Minecraft mc, String label) {
        String theme = dev.inky.client.ui.core.Palette.theme.name();
        Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                msg -> InkyClient.LOG.info("[capture] {} {}: {}", theme, label, msg.getString()));
    }

    private static void setModules(boolean on) {
        for (String name : THEME_MODULES) {
            var m = InkyClient.MODULE_MANAGER.getByName(name);
            if (m != null) m.setEnabled(on);
        }
    }

    public static void tick(Minecraft mc) {
        if (!ENABLED) return;
        switch (stage) {
            case 10 -> {
                if (++ticks >= 40) {
                    grab(mc, "gui");
                    mc.gui.setScreen(new dev.inky.client.ui.HudPreviewScreen());
                    stage = 11;
                    ticks = 0;
                }
            }
            case 11 -> {
                if (++ticks >= 40) {
                    grab(mc, "hud");
                    if (++themeIndex < dev.inky.client.ui.core.Theme.values().length) {
                        startTheme(mc);
                        stage = 10;
                    } else {
                        setModules(false);
                        dev.inky.client.module.modules.misc.Interface.INSTANCE.theme.setValue(dev.inky.client.ui.core.Theme.INKY);
                        stage = 2;
                    }
                    ticks = 0;
                }
            }
            case 0 -> {
                if (THEMES && mc.gui.screen() instanceof TitleScreen && ++ticks > 20) {
                    setModules(true);
                    startTheme(mc);
                    stage = 10;
                    ticks = 0;
                } else if (!THEMES && mc.gui.screen() instanceof TitleScreen && ++ticks > 20) {
                    if (Boolean.getBoolean("inky.streamProof")) dev.inky.client.module.modules.misc.StreamProof.INSTANCE.enable();
                    if (Boolean.getBoolean("inky.captureFullbright")) dev.inky.client.module.modules.render.Fullbright.INSTANCE.enable();
                    if (HUD) {
                        mc.gui.setScreen(new dev.inky.client.ui.HudPreviewScreen());
                        InkyClient.NOTIFICATIONS.push("ESP enabled", true);
                        InkyClient.NOTIFICATIONS.push("AutoFish disabled", false);
                    } else if (Boolean.getBoolean("inky.captureModern")) {
                        dev.inky.client.ui.ModernGuiScreen screen = new dev.inky.client.ui.ModernGuiScreen();
                        screen.debugPreset();
                        mc.gui.setScreen(screen);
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
