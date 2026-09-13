package dev.inky.client.module.modules.hud;

import dev.inky.client.core.TargetTracker;
import dev.inky.client.module.HudModule;
import dev.inky.client.ui.ArrayListHud;
import dev.inky.client.ui.core.Anim;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;

/** Current combat target: name, health bar and distance on a glass card. */
public class TargetHud extends HudModule {

    public TargetHud() {
        super("TargetHUD", "Shows your current combat target", Anchor.MIDDLE_CENTER, 70, -40);
    }

    @Override public int width()  { return 140; }
    @Override public int height() { return 42; }

    @Override
    public void renderHud(GuiGraphicsExtractor g, Font font) {
        if (mc.player == null) return;

        LivingEntity t = TargetTracker.get();
        if (t == null && mc.hitResult instanceof EntityHitResult hit
                && hit.getEntity() instanceof LivingEntity le && le != mc.player) {
            t = le;
        }
        if (t == null) return;

        int x = x(), y = y(), w = width(), h = height();
        ArrayListHud.panel(g, x, y, w, h, 8);

        Draw.str(g, font, t.getName().getString(), x + 10, y + 8, Palette.TEXT_HI, Draw.Face.BOLD);

        float max = Math.max(1f, t.getMaxHealth());
        float frac = Mth.clamp(t.getHealth() / max, 0f, 1f);
        float shown = Anim.to("targetHp", frac, Anim.MEDIUM);
        int color = Palette.blend(Palette.blend(Palette.DANGER, Palette.WARN, Math.min(1f, frac * 2f)),
                Palette.SUCCESS, Math.max(0f, frac * 2f - 1f));

        Draw.strRight(g, font, String.format("%.1f", t.getHealth()), x + w - 10, y + 9, color, Draw.Face.SM);

        int barX = x + 10, barY = y + 24, barW = w - 20;
        Draw.pill(g, barX, barY, barW, 5, Palette.alpha(0xFFFFFFFF, 0.08f));
        if (shown > 0.01f) Draw.pill(g, barX, barY, Math.max(5, Math.round(barW * shown)), 5, color);

        Draw.str(g, font, String.format("%.1f m", mc.player.distanceTo(t)), x + 10, y + h - 11, Palette.TEXT_LO, Draw.Face.SM);
    }
}
