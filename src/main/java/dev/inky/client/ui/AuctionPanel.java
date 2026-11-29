package dev.inky.client.ui;

import dev.inky.client.mixin.AbstractContainerScreenAccessor;
import dev.inky.client.module.modules.misc.AuctionLooker;
import dev.inky.client.module.modules.misc.AuctionPrices;
import dev.inky.client.module.modules.misc.AuctionPrices.Listing;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * A panel beside an auction page while it is open: the priciest listings read so far, the best
 * easy money, and a button to the full auction looker. It sits in the space right of the chest
 * window and stays out of the way when there is none.
 */
public final class AuctionPanel {

    private static final int W = 150, PAD = 8, ROW = 13;

    private AuctionPanel() {}

    public static void init() {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?> cs)) return;
            AuctionLooker looker = AuctionLooker.INSTANCE;
            if (looker == null || !looker.isEnabled() || !looker.panel.get()) return;
            var pos = (AbstractContainerScreenAccessor) cs;
            int x = pos.inky$leftPos() + pos.inky$imageWidth() + 6;
            if (x + W > width - 4) return; // no room beside the window
            Screens.getWidgets(screen).add(new Panel(cs, x, Math.max(4, pos.inky$topPos())));
        });
    }

    private static final class Panel extends AbstractWidget {
        private final AbstractContainerScreen<?> screen;
        private int buttonY = -1;

        Panel(AbstractContainerScreen<?> screen, int x, int y) {
            super(x, y, W, 190, Component.literal("Auction looker"));
            this.screen = screen;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
            AuctionLooker looker = AuctionLooker.INSTANCE;
            // The title is only known for sure once the page has filled in.
            if (looker == null || !looker.isAuction(screen)) { buttonY = -1; return; }
            g = dev.inky.client.core.streamproof.StreamProofOverlay.redirect(g, mouseX, mouseY);
            float prev = Draw.currentPixelScale() / Draw.guiScale();
            Draw.setUiScale(1f);
            try {
                draw(g, looker, mouseX, mouseY);
            } finally {
                Draw.setUiScale(prev);
            }
        }

        private void draw(GuiGraphicsExtractor g, AuctionLooker looker, int mx, int my) {
            Font font = Minecraft.getInstance().font;
            List<Listing> all = looker.listings();
            List<Listing> top = AuctionPrices.mostExpensive(all, 5);
            List<AuctionPrices.EasyMoney> easy = AuctionPrices.easyMoney(all, 3);
            int x = getX(), y = getY();
            int h = PAD + 12 + 4 + Math.max(1, top.size()) * ROW + 6 + 12 + 4 + Math.max(1, easy.size()) * ROW + 8 + 18 + PAD;
            setHeight(h);
            Draw.shadow(g, x, y, W, h, 10, 6, Palette.WINDOW_SHADOW);
            Draw.round(g, x, y, W, h, 10, Palette.BORDER);
            Draw.round(g, x + 1, y + 1, W - 2, h - 2, 9, Palette.WINDOW | 0xFF000000);
            int cy = y + PAD;

            Draw.str(g, font, "Most expensive", x + PAD, cy, Palette.TEXT_HI, Draw.Face.BOLD_SM);
            Draw.strRight(g, font, all.size() + " read", x + W - PAD, cy, Palette.TEXT_LO, Draw.Face.SM);
            cy += 16;
            if (top.isEmpty()) {
                Draw.str(g, font, "Reading this page...", x + PAD, cy + 2, Palette.TEXT_LO, Draw.Face.SM);
                cy += ROW;
            }
            for (Listing l : top) {
                AuctionScreen.icon(g, l.itemId(), x + PAD - 2, cy - 2);
                String price = AuctionPrices.money(l.price());
                int pw = Draw.width(font, price, Draw.Face.BOLD_SM);
                Draw.str(g, font, clip(font, l.name(), W - PAD * 2 - 18 - pw - 4), x + PAD + 14, cy + 1, Palette.TEXT_MID, Draw.Face.SM);
                Draw.strRight(g, font, price, x + W - PAD, cy + 1, Palette.TEXT_HI, Draw.Face.BOLD_SM);
                cy += ROW;
            }
            cy += 6;
            Draw.hairline(g, x + PAD, x + W - PAD, cy - 3, Palette.BORDER);
            Draw.str(g, font, "Easy money", x + PAD, cy + 2, Palette.TEXT_HI, Draw.Face.BOLD_SM);
            cy += 16;
            if (easy.isEmpty()) {
                Draw.str(g, font, "Nothing you can gather yet", x + PAD, cy + 2, Palette.TEXT_LO, Draw.Face.SM);
                cy += ROW;
            }
            for (AuctionPrices.EasyMoney e : easy) {
                AuctionScreen.icon(g, e.stats().itemId(), x + PAD - 2, cy - 2);
                String rate = AuctionPrices.money(e.score()) + "/h";
                int rw = Draw.width(font, rate, Draw.Face.BOLD_SM);
                Draw.str(g, font, clip(font, e.stats().name(), W - PAD * 2 - 18 - rw - 4), x + PAD + 14, cy + 1, Palette.TEXT_MID, Draw.Face.SM);
                Draw.strRight(g, font, rate, x + W - PAD, cy + 1, Palette.TEXT_HI, Draw.Face.BOLD_SM);
                cy += ROW;
            }
            cy += 8;
            buttonY = cy;
            boolean over = mx >= x + PAD && mx < x + W - PAD && my >= cy && my < cy + 18;
            Draw.round(g, x + PAD, cy, W - PAD * 2, 18, 5, over ? Palette.HOVER : Palette.SURFACE_3);
            Draw.strCentered(g, font, "Open auction looker", x + W / 2, cy + 5, Palette.TEXT_HI);
        }

        private static String clip(Font font, String s, int max) {
            if (Draw.width(font, s, Draw.Face.SM) <= max) return s;
            while (s.length() > 1 && Draw.width(font, s + "…", Draw.Face.SM) > max) s = s.substring(0, s.length() - 1);
            return s + "…";
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            if (buttonY >= 0 && event.y() >= buttonY && event.y() < buttonY + 18) {
                Minecraft.getInstance().gui.setScreen(new AuctionScreen().view(1));
            }
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            output.add(NarratedElementType.TITLE, Component.literal("Auction looker"));
        }
    }
}
