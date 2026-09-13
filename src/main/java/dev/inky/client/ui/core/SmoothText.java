package dev.inky.client.ui.core;

import com.mojang.blaze3d.platform.NativeImage;
import dev.inky.client.InkyClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.font.providers.FreeTypeUtil;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.freetype.FT_Bitmap;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FT_GlyphSlot;
import org.lwjgl.util.freetype.FT_Vector;
import org.lwjgl.util.freetype.FreeType;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Smooth UI text rendered directly with FreeType.
 *
 * <p>Vanilla's TrueType provider hints glyphs, snaps every advance to whole atlas pixels, has no
 * kerning, and samples its atlas with nearest filtering. At UI sizes that gives uneven letter
 * spacing and jagged stems. This renderer instead:
 * <ul>
 *   <li>rasterises glyphs <b>unhinted</b>, so outlines keep their true shape;</li>
 *   <li>keeps <b>fractional advances</b> and applies the font's <b>kerning</b>;</li>
 *   <li>positions each glyph at one of three <b>sub-pixel</b> offsets, so spacing is even;</li>
 *   <li>rasterises at the exact on-screen pixel size and draws glyphs 1:1 at native resolution.</li>
 * </ul>
 *
 * <p>Glyphs are packed lazily into atlas pages per font and pixel size. If FreeType cannot be
 * initialised the renderer reports itself unavailable and callers fall back to vanilla text.
 */
public final class SmoothText {

    private SmoothText() {}

    private static final int SUBPIXEL = 3;
    private static final int PAGE = 1024;
    /** Slight gamma lift so thin stems on dark backgrounds do not look washed out. */
    private static final double GAMMA = Double.parseDouble(System.getProperty("inky.textGamma", "0.85"));

    /**
     * Light hinting aligns stems and the x-height to the vertical pixel grid only, which is what
     * makes small desktop text look crisp, while horizontal shapes and spacing stay exact.
     */
    private static final boolean LIGHT_HINTING = !"none".equals(System.getProperty("inky.textHint", "light"));

    /** Outline emboldening in pixels; a touch of weight keeps light text on dark panels smooth. */
    private static final float EMBOLDEN = Float.parseFloat(System.getProperty("inky.textBold", "0.25"));

    private static boolean failed;

    private static final class FontFile {
        FT_Face face;
        ByteBuffer data;
        boolean kerning;
    }

    private static final class Page {
        final Identifier id;
        final NativeImage image;
        final DynamicTexture texture;
        int penX = 1, penY = 1, rowH;
        boolean dirty;

        Page(Identifier id) {
            this.id = id;
            this.image = new NativeImage(PAGE, PAGE, true);
            this.texture = new DynamicTexture(() -> "inky text", image);
            Minecraft.getInstance().getTextureManager().register(id, texture);
        }
    }

    private record Glyph(int index, Page page, int u, int v, int w, int h, int left, int top, float advance) {}

    private static final class SizedFace {
        final FontFile file;
        final int em;
        final float ascender;
        final Map<Long, Glyph> glyphs = new HashMap<>();
        final List<Page> pages = new ArrayList<>();
        final String key;

        SizedFace(FontFile file, int em, float ascender, String key) {
            this.file = file;
            this.em = em;
            this.ascender = ascender;
            this.key = key;
        }
    }

    private static final Map<String, FontFile> FILES = new HashMap<>();
    private static final Map<String, SizedFace> FACES = new HashMap<>();

    private static final Map<String, Float> WIDTHS = new LinkedHashMap<>(512, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Float> e) { return size() > 4096; }
    };

    public static boolean available() {
        return !failed;
    }

    // -- Loading ------------------------------------------------------------------

    private static FontFile file(String name) {
        FontFile f = FILES.get(name);
        if (f != null) return f;
        try (InputStream in = SmoothText.class.getResourceAsStream("/assets/inky-client/font/" + name)) {
            if (in == null) throw new IllegalStateException("missing font " + name);
            byte[] bytes = in.readAllBytes();
            ByteBuffer data = MemoryUtil.memAlloc(bytes.length);
            data.put(bytes).flip();
            f = new FontFile();
            synchronized (FreeTypeUtil.LIBRARY_LOCK) {
                try (MemoryStack stack = MemoryStack.stackPush()) {
                    PointerBuffer out = stack.mallocPointer(1);
                    int err = FreeType.FT_New_Memory_Face(FreeTypeUtil.getLibrary(), data, 0L, out);
                    if (err != 0) throw new IllegalStateException("FT_New_Memory_Face failed: " + err);
                    f.face = FT_Face.create(out.get(0));
                }
            }
            f.data = data;
            f.kerning = FreeType.FT_HAS_KERNING(f.face);
        } catch (Exception e) {
            failed = true;
            InkyClient.LOG.error("Smooth text unavailable, falling back to vanilla text", e);
            return null;
        }
        FILES.put(name, f);
        return f;
    }

    private static SizedFace face(String fileName, int em) {
        String key = fileName + "@" + em;
        SizedFace sf = FACES.get(key);
        if (sf != null) return sf;
        FontFile file = file(fileName);
        if (file == null) return null;
        synchronized (FreeTypeUtil.LIBRARY_LOCK) {
            FreeType.FT_Set_Pixel_Sizes(file.face, 0, em);
            float ascender = file.face.size().metrics().ascender() / 64f;
            sf = new SizedFace(file, em, ascender, key);
        }
        FACES.put(key, sf);
        return sf;
    }

    private static Glyph glyph(SizedFace sf, int codepoint, int bin) {
        long key = ((long) codepoint << 2) | bin;
        Glyph g = sf.glyphs.get(key);
        if (g != null) return g;

        synchronized (FreeTypeUtil.LIBRARY_LOCK) {
            FT_Face face = sf.file.face;
            FreeType.FT_Set_Pixel_Sizes(face, 0, sf.em);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                FT_Vector shift = FreeTypeUtil.setVector(FT_Vector.malloc(stack), bin / (float) SUBPIXEL, 0f);
                FreeType.FT_Set_Transform(face, null, shift);
                int index = FreeType.FT_Get_Char_Index(face, codepoint);
                int loadFlags = LIGHT_HINTING ? FreeType.FT_FT_LOAD_TARGET_LIGHT : FreeType.FT_LOAD_NO_HINTING;
                int err = FreeType.FT_Load_Glyph(face, index, loadFlags | FreeType.FT_LOAD_NO_BITMAP);
                if (err == 0 && EMBOLDEN > 0f && face.glyph().format() == FreeType.FT_GLYPH_FORMAT_OUTLINE) {
                    FreeType.FT_Outline_Embolden(face.glyph().outline(), Math.round(EMBOLDEN * 64f));
                }
                if (err == 0) {
                    err = FreeType.FT_Render_Glyph(face.glyph(),
                            LIGHT_HINTING ? FreeType.FT_RENDER_MODE_LIGHT : FreeType.FT_RENDER_MODE_NORMAL);
                }
                FreeType.FT_Set_Transform(face, null, FreeTypeUtil.setVector(FT_Vector.malloc(stack), 0f, 0f));
                if (err != 0) {
                    g = new Glyph(index, null, 0, 0, 0, 0, 0, 0, sf.em * 0.5f);
                    sf.glyphs.put(key, g);
                    return g;
                }

                FT_GlyphSlot slot = face.glyph();
                FT_Bitmap bitmap = slot.bitmap();
                int w = bitmap.width(), h = bitmap.rows(), pitch = bitmap.pitch();
                // Unhinted, unrounded advance (16.16), so spacing stays exact even with light hinting.
                float advance = slot.linearHoriAdvance() / 65536f;

                if (w == 0 || h == 0) {
                    g = new Glyph(index, null, 0, 0, 0, 0, 0, 0, advance);
                } else {
                    Page page = place(sf, w, h);
                    ByteBuffer buf = bitmap.buffer(Math.abs(pitch) * h);
                    int stride = Math.abs(pitch);
                    for (int y = 0; y < h; y++) {
                        int row = pitch >= 0 ? y : h - 1 - y;
                        for (int x = 0; x < w; x++) {
                            int a = buf.get(row * stride + x) & 0xFF;
                            if (a == 0) continue;
                            int lifted = (int) Math.round(Math.pow(a / 255.0, GAMMA) * 255.0);
                            page.image.setPixel(page.penX + x, page.penY + y, (lifted << 24) | 0xFFFFFF);
                        }
                    }
                    g = new Glyph(index, page, page.penX, page.penY, w, h, slot.bitmap_left(), slot.bitmap_top(), advance);
                    page.penX += w + 2;
                    page.rowH = Math.max(page.rowH, h);
                    page.dirty = true;
                }
            }
        }
        sf.glyphs.put(key, g);
        return g;
    }

    /** Reserves space for a w x h glyph, opening a new page when the current one is full. */
    private static Page place(SizedFace sf, int w, int h) {
        Page page = sf.pages.isEmpty() ? null : sf.pages.get(sf.pages.size() - 1);
        if (page != null && page.penX + w + 1 >= PAGE) {
            page.penX = 1;
            page.penY += page.rowH + 2;
            page.rowH = 0;
        }
        if (page == null || page.penY + h + 1 >= PAGE) {
            String safe = sf.key.replace(".ttf", "").replace('@', '_').toLowerCase(java.util.Locale.ROOT);
            page = new Page(Identifier.fromNamespaceAndPath("inky-client", "text/" + safe + "_" + sf.pages.size()));
            sf.pages.add(page);
        }
        return page;
    }

    private static float kern(SizedFace sf, int left, int right) {
        if (!sf.file.kerning || left == 0 || right == 0) return 0f;
        synchronized (FreeTypeUtil.LIBRARY_LOCK) {
            FreeType.FT_Set_Pixel_Sizes(sf.file.face, 0, sf.em);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                FT_Vector v = FT_Vector.malloc(stack);
                FreeType.FT_Get_Kerning(sf.file.face, left, right, FreeType.FT_KERNING_UNFITTED, v);
                return v.x() / 64f;
            }
        }
    }

    private static void flush(SizedFace sf) {
        for (Page p : sf.pages) {
            if (p.dirty) {
                p.texture.upload();
                p.dirty = false;
            }
        }
    }

    // -- API ----------------------------------------------------------------------

    /** Width of {@code s} in drawing units at the given pixel scale. */
    public static float width(String s, String fileName, float size, float pixelScale) {
        String cacheKey = fileName + '|' + size + '|' + pixelScale + '|' + s;
        Float cached = WIDTHS.get(cacheKey);
        if (cached != null) return cached;

        int em = Math.max(1, Math.round(size * pixelScale));
        SizedFace sf = face(fileName, em);
        if (sf == null) return s.length() * size * 0.55f;

        float pen = 0f;
        int prev = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            Glyph g = glyph(sf, cp, 0);
            pen += kern(sf, prev, g.index()) + g.advance();
            prev = g.index();
        }
        flush(sf);
        float w = pen / pixelScale * (size * pixelScale / em);
        WIDTHS.put(cacheKey, w);
        return w;
    }

    /**
     * Draws {@code s} with its top-left at ({@code x}, {@code y}) in drawing units. The baseline
     * sits where vanilla text's would for a line of the same size, so existing layouts line up.
     */
    public static void draw(GuiGraphicsExtractor g, String s, float x, float y, int color,
                            String fileName, float size, float pixelScale) {
        int em = Math.max(1, Math.round(size * pixelScale));
        SizedFace sf = face(fileName, em);
        if (sf == null) return;
        float unit = em / size; // screen pixels per drawing unit for this face

        float penX = x * unit;
        int baseline = Math.round(y * unit + em * 0.86f);

        g.pose().pushMatrix();
        g.pose().scale(1f / unit, 1f / unit);
        int prev = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);

            Glyph probe = glyph(sf, cp, 0);
            penX += kern(sf, prev, probe.index());
            int ix = (int) Math.floor(penX);
            int bin = Math.min(SUBPIXEL - 1, (int) ((penX - ix) * SUBPIXEL));
            Glyph gl = bin == 0 ? probe : glyph(sf, cp, bin);

            if (gl.page() != null) {
                g.blit(RenderPipelines.GUI_TEXTURED, gl.page().id, ix + gl.left(), baseline - gl.top(),
                        gl.u(), gl.v(), gl.w(), gl.h(), gl.w(), gl.h(), PAGE, PAGE, color);
            }
            penX += probe.advance();
            prev = probe.index();
        }
        g.pose().popMatrix();
        flush(sf);
    }
}
