package dev.inky.client.module.modules.hud;

import dev.inky.client.module.HudModule;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.phys.Vec3;

public class SpeedHud extends HudModule {

    public SpeedHud() {
        super("Speedometer", "Horizontal speed in blocks per second", Anchor.TOP_LEFT, 4, 104);
    }

    @Override
    public void renderHud(GuiGraphicsExtractor g, Font font) {
        if (mc.player == null) return;
        Vec3 v = mc.player.getDeltaMovement();
        double bps = Math.sqrt(v.x * v.x + v.z * v.z) * 20.0;
        line(g, font, y(), "Speed &f" + String.format("%.1f", bps) + " bps", Palette.accent);
    }
}
