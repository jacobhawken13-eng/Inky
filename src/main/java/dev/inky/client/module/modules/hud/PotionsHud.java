package dev.inky.client.module.modules.hud;

import dev.inky.client.module.HudModule;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.effect.MobEffectInstance;

public class PotionsHud extends HudModule {

    public PotionsHud() {
        super("Potions", "Active status effects", Anchor.TOP_RIGHT, -4, 90);
    }

    @Override public int height() { return 40; }

    @Override
    public void renderHud(GuiGraphicsExtractor g, Font font) {
        if (mc.player == null) return;
        int yy = y();
        for (MobEffectInstance effect : mc.player.getActiveEffects()) {
            String name = effect.getEffect().value().getDisplayName().getString();
            int amp = effect.getAmplifier() + 1;
            yy = line(g, font, yy, name + " " + amp + " &7" + formatDuration(effect.getDuration()), Palette.accent);
        }
    }

    private static String formatDuration(int ticks) {
        if (ticks > 1_000_000) return "inf";
        int seconds = ticks / 20;
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }
}
