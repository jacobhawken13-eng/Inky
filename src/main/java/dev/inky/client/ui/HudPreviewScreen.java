package dev.inky.client.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Capture-only screen: draws the HUD over a sky-like backdrop so it can be screenshotted off-world. */
public class HudPreviewScreen extends Screen {

    public HudPreviewScreen() {
        super(Component.literal("HUD Preview"));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        g.fillGradient(0, 0, this.width, this.height / 2, 0xFF6F95C8, 0xFFA9C4E3);
        g.fillGradient(0, this.height / 2, this.width, this.height, 0xFF3B5E2E, 0xFF22361B);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        HudLayer.draw(g);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
