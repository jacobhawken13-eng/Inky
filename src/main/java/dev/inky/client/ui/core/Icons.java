package dev.inky.client.ui.core;

import com.mojang.blaze3d.platform.NativeImage;
import dev.inky.client.module.Category;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Smooth vector icons.
 *
 * <p>Each icon is a union of simple signed-distance shapes (circles, rings, capsules, rounded
 * boxes) on a 16-unit grid. It is rasterised once per on-screen pixel size with analytic
 * anti-aliasing (coverage from the distance to the edge, in pixels) and drawn 1:1 at native
 * resolution. The previous icons were 8x8 bitmaps scaled up, which is why they looked blocky.
 */
public final class Icons {

    private Icons() {}

    /** Signed distance on the 16-unit icon grid; negative inside. */
    @FunctionalInterface
    public interface Shape { float dist(float x, float y); }

    public record Icon(String name, List<Shape> shapes) {
        float dist(float x, float y) {
            float d = Float.MAX_VALUE;
            for (Shape s : shapes) d = Math.min(d, s.dist(x, y));
            return d;
        }
    }

    // -- Primitives ---------------------------------------------------------------

    static Shape circle(float cx, float cy, float r) {
        return (x, y) -> (float) Math.hypot(x - cx, y - cy) - r;
    }

    static Shape ring(float cx, float cy, float r, float t) {
        return (x, y) -> Math.abs((float) Math.hypot(x - cx, y - cy) - r) - t / 2f;
    }

    static Shape capsule(float ax, float ay, float bx, float by, float r) {
        return (x, y) -> {
            float px = x - ax, py = y - ay, dx = bx - ax, dy = by - ay;
            float h = Math.max(0f, Math.min(1f, (px * dx + py * dy) / (dx * dx + dy * dy)));
            return (float) Math.hypot(px - dx * h, py - dy * h) - r;
        };
    }

    static Shape box(float cx, float cy, float hw, float hh, float r) {
        return (x, y) -> boxDist(x, y, cx, cy, hw, hh, r);
    }

    static Shape boxRing(float cx, float cy, float hw, float hh, float r, float t) {
        return (x, y) -> Math.abs(boxDist(x, y, cx, cy, hw, hh, r)) - t / 2f;
    }

    static Shape ellipseRing(float cx, float cy, float rx, float ry, float t) {
        return (x, y) -> {
            float k = (float) Math.hypot((x - cx) / rx, (y - cy) / ry);
            return Math.abs((k - 1f) * Math.min(rx, ry)) - t / 2f;
        };
    }

    private static float boxDist(float x, float y, float cx, float cy, float hw, float hh, float r) {
        float qx = Math.abs(x - cx) - hw + r, qy = Math.abs(y - cy) - hh + r;
        float outside = (float) Math.hypot(Math.max(qx, 0f), Math.max(qy, 0f));
        float inside = Math.min(Math.max(qx, qy), 0f);
        return outside + inside - r;
    }

    // -- Icons --------------------------------------------------------------------

    private static final float T = 2.1f; // stroke weight

    public static final Icon SWORD = new Icon("sword", List.of(
        capsule(13.0f, 3.0f, 6.4f, 9.6f, 1.45f),
        capsule(3.4f, 8.4f, 7.6f, 12.6f, 1.25f),
        capsule(5.2f, 10.8f, 2.6f, 13.4f, 1.3f)));

    public static final Icon BOOT = new Icon("move", List.of(
        capsule(3.2f, 3.8f, 7.4f, 8.0f, 1.15f), capsule(7.4f, 8.0f, 3.2f, 12.2f, 1.15f),
        capsule(8.6f, 3.8f, 12.8f, 8.0f, 1.15f), capsule(12.8f, 8.0f, 8.6f, 12.2f, 1.15f)));

    public static final Icon EYE = new Icon("eye", List.of(
        ellipseRing(8f, 8f, 6.6f, 4.3f, 1.9f),
        circle(8f, 8f, 2.4f)));

    public static final Icon PERSON = new Icon("person", List.of(
        circle(8f, 4.8f, 3.0f),
        box(8f, 12.6f, 5.0f, 2.9f, 2.6f)));

    public static final Icon LAYOUT = new Icon("layout", List.of(
        boxRing(8f, 8f, 6.2f, 5.7f, 2.0f, 1.9f),
        capsule(2.6f, 6.2f, 13.4f, 6.2f, 0.9f),
        capsule(6.6f, 6.2f, 6.6f, 13.2f, 0.9f)));

    public static final Icon SLIDERS = new Icon("sliders", List.of(
        capsule(2.4f, 5.0f, 13.6f, 5.0f, 0.95f), circle(6.0f, 5.0f, 2.5f),
        capsule(2.4f, 11.0f, 13.6f, 11.0f, 0.95f), circle(10.5f, 11.0f, 2.5f)));

    public static final Icon KEYBOARD = new Icon("keyboard", List.of(
        boxRing(8f, 8f, 6.8f, 4.8f, 1.8f, 1.8f),
        circle(4.9f, 6.5f, 1.05f), circle(8f, 6.5f, 1.05f), circle(11.1f, 6.5f, 1.05f),
        capsule(5.6f, 9.9f, 10.4f, 9.9f, 1.0f)));

    public static final Icon PIN = new Icon("pin", List.of(
        ellipseRing(8f, 6.2f, 4.3f, 4.3f, 1.9f),
        circle(8f, 6.2f, 1.2f),
        capsule(8f, 10.4f, 8f, 14.2f, 1.3f)));

    public static final Icon SEARCH = new Icon("search", List.of(
        ring(6.8f, 6.8f, 4.2f, T),
        capsule(9.9f, 9.9f, 13.6f, 13.6f, 1.25f)));

    public static final Icon CHEVRON_DOWN = new Icon("chevron_down", List.of(
        capsule(4.4f, 6.4f, 8f, 10.0f, 1.15f), capsule(8f, 10.0f, 11.6f, 6.4f, 1.15f)));

    public static final Icon CHEVRON_UP = new Icon("chevron_up", List.of(
        capsule(4.4f, 9.6f, 8f, 6.0f, 1.15f), capsule(8f, 6.0f, 11.6f, 9.6f, 1.15f)));

    public static final Icon CHECK = new Icon("check", List.of(
        capsule(3.6f, 8.6f, 6.6f, 11.6f, 1.2f), capsule(6.6f, 11.6f, 12.6f, 4.8f, 1.2f)));

    public static final Icon CLOSE = new Icon("close", List.of(
        capsule(4.6f, 4.6f, 11.4f, 11.4f, 1.1f), capsule(11.4f, 4.6f, 4.6f, 11.4f, 1.1f)));

    public static Icon forCategory(Category c) {
        return switch (c) {
            case COMBAT   -> SWORD;
            case MOVEMENT -> BOOT;
            case RENDER   -> EYE;
            case PLAYER   -> PERSON;
            case HUD      -> LAYOUT;
            case MISC     -> SLIDERS;
            case BARITONE -> PIN;
        };
    }

    // -- Rasterisation and drawing ------------------------------------------------

    /** Drawn size of an icon, in drawing units. */
    private static final int SIZE = 10;

    private static final Map<String, Identifier> TEXTURES = new HashMap<>();

    private static Identifier texture(Icon icon, int px) {
        String key = icon.name() + "_" + px;
        Identifier id = TEXTURES.get(key);
        if (id != null) return id;

        NativeImage image = new NativeImage(px, px, true);
        float unitsPerPixel = 16f / px;
        for (int y = 0; y < px; y++) {
            for (int x = 0; x < px; x++) {
                float d = icon.dist((x + 0.5f) * unitsPerPixel, (y + 0.5f) * unitsPerPixel);
                float coverage = Math.max(0f, Math.min(1f, 0.5f - d / unitsPerPixel));
                if (coverage <= 0f) continue;
                if (coverage < 1f) coverage = (float) Math.pow(coverage, Draw.SHAPE_GAMMA);
                image.setPixel(x, y, (Math.round(coverage * 255f) << 24) | 0xFFFFFF);
            }
        }
        id = Identifier.fromNamespaceAndPath("inky-client", "icon/" + key);
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "inky icon", image));
        TEXTURES.put(key, id);
        return id;
    }

    /** Draws an icon in an 8x8 drawing-unit box at (x, y). */
    public static void draw(GuiGraphicsExtractor g, Icon icon, int x, int y, int color) {
        color = Draw.fade(color);
        if ((color >>> 24) == 0) return;
        float s = Draw.currentPixelScale();
        int px = Math.max(4, Math.round(SIZE * s));
        int nx = Math.round((x - (SIZE - 8) / 2f) * s), ny = Math.round((y - (SIZE - 8) / 2f) * s);
        Identifier tex = texture(icon, px);
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        g.blit(RenderPipelines.GUI_TEXTURED, tex, nx, ny, 0f, 0f, px, px, px, px, px, px, color);
        g.pose().popMatrix();
    }

    public static void search(GuiGraphicsExtractor g, int x, int y, int color) {
        draw(g, SEARCH, x, y, color);
    }
}
