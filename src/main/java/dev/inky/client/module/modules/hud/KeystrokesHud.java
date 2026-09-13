package dev.inky.client.module.modules.hud;

import dev.inky.client.module.HudModule;
import dev.inky.client.ui.ArrayListHud;
import dev.inky.client.ui.core.Anim;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** WASD, mouse buttons and space, as glass keys that light up smoothly when pressed. */
public class KeystrokesHud extends HudModule {

    private static final int KEY = 20, GAP = 3;

    public KeystrokesHud() {
        super("Keystrokes", "WASD and mouse-button overlay", Anchor.BOTTOM_LEFT, 6, -60);
    }

    @Override public int width()  { return KEY * 3 + GAP * 2; }
    @Override public int height() { return KEY * 3 + GAP * 3 + 8; }

    @Override
    public void renderHud(GuiGraphicsExtractor g, Font font) {
        if (mc.options == null) return;
        int bx = x(), by = y(), wide = width();

        key(g, font, bx + KEY + GAP, by, KEY, KEY, "W", mc.options.keyUp.isDown());
        key(g, font, bx, by + KEY + GAP, KEY, KEY, "A", mc.options.keyLeft.isDown());
        key(g, font, bx + KEY + GAP, by + KEY + GAP, KEY, KEY, "S", mc.options.keyDown.isDown());
        key(g, font, bx + (KEY + GAP) * 2, by + KEY + GAP, KEY, KEY, "D", mc.options.keyRight.isDown());

        int half = (wide - GAP) / 2;
        key(g, font, bx, by + (KEY + GAP) * 2, half, KEY, "LMB", mc.options.keyAttack.isDown());
        key(g, font, bx + half + GAP, by + (KEY + GAP) * 2, half, KEY, "RMB", mc.options.keyUse.isDown());
        key(g, font, bx, by + (KEY + GAP) * 3, wide, 8, "", mc.options.keyJump.isDown());
    }

    private void key(GuiGraphicsExtractor g, Font font, int kx, int ky, int kw, int kh, String label, boolean pressed) {
        float t = Anim.to("key" + label + kx + ky, pressed ? 1f : 0f, Anim.FAST);
        ArrayListHud.panel(g, kx, ky, kw, kh, 5);
        if (t > 0.01f) Draw.round(g, kx, ky, kw, kh, 5, Palette.alpha(Palette.accent, 0.9f * t));
        if (!label.isEmpty()) {
            int color = Palette.blend(Palette.TEXT_HI, Palette.on(Palette.accent), t);
            Draw.str(g, font, label, kx + (kw - Draw.width(font, label, Draw.Face.SM)) / 2, ky + (kh - 7) / 2, color, Draw.Face.SM);
        }
    }
}
