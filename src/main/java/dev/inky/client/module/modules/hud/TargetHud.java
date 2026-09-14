package dev.inky.client.module.modules.hud;

import dev.inky.client.core.TargetTracker;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.module.HudModule;
import dev.inky.client.ui.ArrayListHud;
import dev.inky.client.ui.core.Anim;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;

import java.util.List;

/** Current combat target: name, health bar with a damage trail, armour, held item and distance. */
public class TargetHud extends HudModule {

    public final BooleanSetting showArmor = register(new BooleanSetting("Show Armor",
        "Armour and held item under the health bar", true));
    public final BooleanSetting showDistance = register(new BooleanSetting("Show Distance",
        "Distance to the target", true));
    public final BooleanSetting damageTrail = register(new BooleanSetting("Damage Trail",
        "Recent damage lingers as a lighter part of the bar", true));

    private static final List<EquipmentSlot> ARMOR = List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);

    private int lastTargetId = Integer.MIN_VALUE;
    private float trail = 1f;
    private long lastFrameMs;

    public TargetHud() {
        super("TargetHUD", "Shows your current combat target", Anchor.MIDDLE_CENTER, 70, -40);
    }

    @Override public int width()  { return 150; }
    @Override public int height() { return showArmor.get() ? 56 : 42; }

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
        float shown = Anim.to("targetHp" + t.getId(), frac, Anim.MEDIUM);

        // The trail starts where the health was and drains slowly toward it, so a hit shows as a
        // lighter section of the bar for a moment.
        long now = System.currentTimeMillis();
        float dt = lastFrameMs == 0 ? 0f : Math.min(0.1f, (now - lastFrameMs) / 1000f);
        lastFrameMs = now;
        if (t.getId() != lastTargetId) { lastTargetId = t.getId(); trail = frac; }
        trail = frac > trail ? frac : Math.max(frac, trail - dt * 0.5f);

        int color = Palette.blend(Palette.blend(Palette.DANGER, Palette.WARN, Math.min(1f, frac * 2f)),
                Palette.SUCCESS, Math.max(0f, frac * 2f - 1f));
        Draw.strRight(g, font, String.format("%.1f", t.getHealth() + t.getAbsorptionAmount()), x + w - 10, y + 9, color, Draw.Face.SM);

        int barX = x + 10, barY = y + 24, barW = w - 20;
        Draw.pill(g, barX, barY, barW, 5, Palette.alpha(0xFFFFFFFF, 0.08f));
        if (damageTrail.get() && trail > shown + 0.005f) {
            Draw.pill(g, barX, barY, Math.max(5, Math.round(barW * trail)), 5, Palette.alpha(0xFFFFFFFF, 0.35f));
        }
        if (shown > 0.01f) Draw.pill(g, barX, barY, Math.max(5, Math.round(barW * shown)), 5, color);

        String distance = String.format("%.1f m", mc.player.distanceTo(t));
        if (showArmor.get()) {
            int ix = x + 10, iy = y + 34;
            for (EquipmentSlot slot : ARMOR) ix = drawItem(g, t.getItemBySlot(slot), ix, iy);
            drawItem(g, t.getMainHandItem(), ix + 4, iy);
            if (showDistance.get()) Draw.strRight(g, font, distance, x + w - 10, iy + 3, Palette.TEXT_LO, Draw.Face.SM);
        } else if (showDistance.get()) {
            Draw.str(g, font, distance, x + 10, y + h - 11, Palette.TEXT_LO, Draw.Face.SM);
        }
    }

    /** Draws an item at 10 units square; returns the next x. Empty slots still take their space. */
    private static int drawItem(GuiGraphicsExtractor g, ItemStack stack, int x, int y) {
        if (!stack.isEmpty()) {
            g.pose().pushMatrix();
            g.pose().translate(x, y);
            g.pose().scale(0.625f, 0.625f);
            g.item(stack, 0, 0);
            g.pose().popMatrix();
        }
        return x + 12;
    }
}
