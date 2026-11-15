package dev.inky.client.ui;

import dev.inky.client.InkyClient;
import dev.inky.client.schematic.Schematic;
import dev.inky.client.schematic.SchematicPreview;
import dev.inky.client.schematic.SchematicReader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The turning previews in the Schematics menu: each file is read and drawn (SchematicPreview) off the
 * game thread the first time it is hovered, and the last few are kept. One texture shows whichever
 * is on screen, a frame at a time.
 */
final class SchematicPreviews {

    static final int SIZE = 160, FRAMES = 72;
    /** A whole turn takes this long. */
    private static final long TURN_MS = 7000;
    private static final Identifier ID = Identifier.fromNamespaceAndPath("inky-client", "schematic_preview");

    /** A preview being made or made, and what it shows. */
    record Entry(Path file, long modified, SchematicPreview[] preview, String[] info, String[] error) {}

    private static final Map<Path, Entry> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Path, SchematicPreviews.Entry> e) { return size() > 8; }
    };
    private static DynamicTexture texture;
    private static Path shownFile;
    private static int shownFrame = -1;

    private SchematicPreviews() {}

    /** The preview of a file, started if it is not yet. */
    static Entry get(Path file) {
        long modified;
        try {
            modified = Files.getLastModifiedTime(file).toMillis();
        } catch (Exception e) {
            modified = 0;
        }
        Entry e = cache.get(file);
        if (e != null && e.modified() == modified) return e;
        Entry fresh = new Entry(file, modified, new SchematicPreview[1], new String[1], new String[1]);
        cache.put(file, fresh);
        Thread t = new Thread(() -> {
            try {
                Schematic s = SchematicReader.read(file);
                fresh.info()[0] = s.sizeX() + "x" + s.sizeY() + "x" + s.sizeZ() + " · " + s.solidCount() + " blocks";
                fresh.preview()[0] = SchematicPreview.render(s, SIZE, FRAMES);
            } catch (Throwable ex) {
                fresh.error()[0] = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                InkyClient.LOG.debug("No preview for {}", file, ex);
            }
        }, "Inky schematic preview");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
        return fresh;
    }

    /** Draws the preview at (x, y), {@code w} across; a frame that is not ready shows the last one. */
    static void draw(GuiGraphicsExtractor g, Entry e, int x, int y, int w) {
        SchematicPreview p = e.preview()[0];
        if (p == null || p.ready() == 0) return;
        int want = (int) ((System.currentTimeMillis() % TURN_MS) * FRAMES / TURN_MS);
        int frame = Math.min(want, p.ready() - 1);
        Minecraft mc = Minecraft.getInstance();
        if (texture == null) {
            texture = new DynamicTexture(() -> "Inky schematic preview", SIZE, SIZE, true);
            mc.getTextureManager().register(ID, texture);
        }
        if (!e.file().equals(shownFile) || frame != shownFrame) {
            int[] pixels = p.frame(frame);
            var image = texture.getPixels();
            for (int py = 0; py < SIZE; py++)
                for (int px = 0; px < SIZE; px++) image.setPixel(px, py, pixels[py * SIZE + px]);
            texture.upload();
            shownFile = e.file();
            shownFrame = frame;
        }
        g.blit(RenderPipelines.GUI_TEXTURED, ID, x, y, 0, 0, w, w, SIZE, SIZE, SIZE, SIZE);
    }
}
