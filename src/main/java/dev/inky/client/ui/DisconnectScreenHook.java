package dev.inky.client.ui;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.misc.AutoReconnect;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.network.chat.Component;

/**
 * Adds an AutoReconnect toggle and a live countdown to the vanilla disconnect screen.
 *
 * <p>Both are plain widgets added on init. Vanilla clears a screen widgets whenever it
 * re-initialises (on every resize), so they are rebuilt exactly once each time. The previous
 * hook registered a new render listener on every init instead, so each resize stacked another
 * copy of the countdown on top of the last.
 */
public final class DisconnectScreenHook {

    private DisconnectScreenHook() {}

    public static void init() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) ->
            reconnect().setLastServer(client.getCurrentServer()));

        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof DisconnectedScreen)) return;
            AutoReconnect module = reconnect();

            Button toggle = Button.builder(label(module), button -> {
                module.toggle();
                InkyClient.CONFIG.markDirty();
                button.setMessage(label(module));
            }).bounds(width / 2 - 100, height - 52, 200, 20).build();

            Screens.getWidgets(screen).add(toggle);
            Screens.getWidgets(screen).add(new Countdown(width / 2 - 100, height - 70, 200, 12, module));
        });
    }

    private static AutoReconnect reconnect() {
        return InkyClient.MODULE_MANAGER.get(AutoReconnect.class);
    }

    private static Component label(AutoReconnect module) {
        return Component.literal("AutoReconnect: " + (module.isEnabled() ? "ON" : "OFF"));
    }

    /** Text-only widget that redraws the remaining seconds each frame. */
    private static final class Countdown extends AbstractWidget {
        private final AutoReconnect module;

        Countdown(int x, int y, int w, int h, AutoReconnect module) {
            super(x, y, w, h, Component.empty());
            this.module = module;
            this.active = false; // purely decorative: never takes focus or clicks
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
            g = dev.inky.client.core.streamproof.StreamProofOverlay.redirect(g, mouseX, mouseY);
            int remaining = module.remainingSeconds();
            if (remaining < 0) return;
            String text = "Reconnecting in " + remaining + "s";
            var font = net.minecraft.client.Minecraft.getInstance().font;
            Draw.strCentered(g, font, text, getX() + getWidth() / 2, getY() + 2, Palette.accent);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {}
    }
}
