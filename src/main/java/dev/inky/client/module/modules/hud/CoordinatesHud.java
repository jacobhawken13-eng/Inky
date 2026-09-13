package dev.inky.client.module.modules.hud;

import dev.inky.client.module.HudModule;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

public class CoordinatesHud extends HudModule {

    public CoordinatesHud() {
        super("Coordinates", "Shows XYZ, facing and biome", Anchor.TOP_LEFT, 4, 40);
    }

    @Override public int height() { return 32; }

    @Override
    public void renderHud(GuiGraphicsExtractor g, Font font) {
        if (mc.player == null || mc.level == null) return;
        BlockPos p = mc.player.blockPosition();
        int yy = y();
        yy = line(g, font, yy, "XYZ &f" + p.getX() + ", " + p.getY() + ", " + p.getZ(), Palette.accent);
        yy = line(g, font, yy, "Facing &f" + facing(mc.player.getYRot()), Palette.accent);
        String biome = mc.level.getBiome(p).unwrapKey().map(k -> k.identifier().getPath()).orElse("unknown");
        line(g, font, yy, "Biome &f" + biome, Palette.accent);
    }

    private static String facing(float yaw) {
        return switch (Direction.fromYRot(yaw)) {
            case NORTH -> "North (-Z)";
            case SOUTH -> "South (+Z)";
            case WEST  -> "West (-X)";
            case EAST  -> "East (+X)";
            default    -> "?";
        };
    }
}
