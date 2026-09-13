package dev.inky.client.ui;

import dev.inky.client.InkyClient;
import dev.inky.client.mixin.AbstractContainerScreenAccessor;
import dev.inky.client.module.modules.player.ChestSorter;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Adds a Sort button to the title bar of sortable container screens. */
public final class ChestSorterHook {

    private static final int W = 34, H = 11;

    private ChestSorterHook() {}

    public static void init() {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?> cs) || !ChestSorter.isSortable(cs.getMenu())) return;
            ChestSorter sorter = InkyClient.MODULE_MANAGER.get(ChestSorter.class);
            if (!sorter.isEnabled()) return;

            var pos = (AbstractContainerScreenAccessor) cs;
            int x = pos.inky$leftPos() + pos.inky$imageWidth() - W - 6;
            int y = pos.inky$topPos() + 4;
            Screens.getWidgets(screen).add(new SortButton(x, y, sorter));

            // Screens re-initialise on resize; only auto-sort the first time a container opens.
            if (sorter.autoSort.get() && !sorter.isSorting() && cs.getMenu().containerId != lastAutoSorted) {
                lastAutoSorted = cs.getMenu().containerId;
                sorter.startSort();
            }
        });
    }

    private static int lastAutoSorted = -1;

    private static final class SortButton extends AbstractWidget {
        private final ChestSorter sorter;

        SortButton(int x, int y, ChestSorter sorter) {
            super(x, y, W, H, Component.literal("Sort"));
            this.sorter = sorter;
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            if (!sorter.isSorting()) sorter.startSort();
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
            g = dev.inky.client.core.streamproof.StreamProofOverlay.redirect(g, mouseX, mouseY);
            // Other Inky screens leave their own UI scale behind; this button draws in GUI units.
            float prevScale = Draw.currentPixelScale() / Draw.guiScale();
            Draw.setUiScale(1f);
            boolean busy = sorter.isSorting();
            int bg = busy ? Palette.accent : (isHovered() ? Palette.HOVER : Palette.SURFACE_2);
            Draw.round(g, getX(), getY(), getWidth(), getHeight(), 3, bg);
            String label = busy ? "..." : "Sort";
            var font = Minecraft.getInstance().font;
            int tx = getX() + (getWidth() - Draw.width(font, label)) / 2;
            Draw.str(g, font, label, tx, getY() + 2, busy ? Palette.on(Palette.accent) : Palette.TEXT_HI);
            Draw.setUiScale(prevScale);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            output.add(NarratedElementType.TITLE, Component.literal("Sort container"));
        }
    }
}
