package dev.inky.client.ui;

import com.mojang.blaze3d.platform.NativeImage;
import dev.inky.client.InkyClient;
import dev.inky.client.core.WaypointManager;
import dev.inky.client.core.map.MapStore;
import dev.inky.client.module.modules.render.WorldMap;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import org.lwjgl.glfw.GLFW;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The full-screen world map. Drag to move, scroll to zoom around the cursor, right-click to put
 * a waypoint there, Space to centre on yourself, M or Esc to close.
 */
public class MapScreen extends Screen {

    private static final float MIN_ZOOM = 0.0625f, MAX_ZOOM = 8f;
    private static final int MAX_TEXTURES = 96;
    private static final int UPLOADS_PER_FRAME = 3;

    /** View kept between openings, per world and dimension. */
    private static String lastKey = "";
    private static double lastX, lastZ;
    private static float lastZoom = 1f;
    private static boolean lastFollow = true;

    private static final class Tex {
        final DynamicTexture texture;
        final Identifier id;
        int version = -1;
        long uploadedAt;

        Tex(long key) {
            texture = new DynamicTexture(() -> "inky map region", MapStore.REGION_SIZE, MapStore.REGION_SIZE, true);
            id = Identifier.fromNamespaceAndPath("inky-client", "map/" + Long.toHexString(key));
            Minecraft.getInstance().getTextureManager().register(id, texture);
        }
    }

    private static final Map<Long, Tex> TEXTURES = new LinkedHashMap<>(16, 0.75f, true);
    private static Identifier arrow;

    private double centerX, centerZ;
    private float zoom;
    private boolean follow;
    private boolean dragging;
    private double mouseX, mouseY;

    public MapScreen() {
        super(Component.literal("World Map"));
        Minecraft mc = Minecraft.getInstance();
        String key = viewKey();
        if (key.equals(lastKey) && mc.player != null) {
            centerX = lastX;
            centerZ = lastZ;
            zoom = lastZoom;
            follow = lastFollow;
        } else {
            zoom = 1f;
            follow = true;
        }
        if (follow && mc.player != null) {
            centerX = mc.player.getX();
            centerZ = mc.player.getZ();
        }
    }

    private static String viewKey() {
        return WaypointManager.worldKey() + "|" + WaypointManager.dimension();
    }

    /** Frees every map texture; called when the world changes. */
    public static void releaseTextures() {
        var tm = Minecraft.getInstance().getTextureManager();
        for (Tex t : TEXTURES.values()) tm.release(t.id);
        TEXTURES.clear();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        g = dev.inky.client.core.streamproof.StreamProofOverlay.redirect(g, mouseX, mouseY);
        g.fill(0, 0, this.width, this.height, 0xFF0A0A0F);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float a) {
        g = dev.inky.client.core.streamproof.StreamProofOverlay.redirect(g, mx, my);
        Minecraft mc = Minecraft.getInstance();
        WorldMap module = WorldMap.INSTANCE;
        MapStore store = module == null ? null : module.store();
        if (mc.player == null || store == null) {
            Draw.strCentered(g, font, "Not in a world", width / 2, height / 2, Palette.TEXT_MID);
            return;
        }
        if (follow) {
            centerX = mc.player.getX();
            centerZ = mc.player.getZ();
        }
        mouseX = mx;
        mouseY = my;

        drawTiles(g, store);
        drawGrid(g);
        if (module.showWaypoints.get()) drawWaypoints(g, mc);
        if (module.showPlayers.get()) drawPlayers(g, mc);
        drawSelf(g, mc);
        drawChrome(g, mc, module, store);
    }

    // -- Tiles ----------------------------------------------------------------------------

    private void drawTiles(GuiGraphicsExtractor g, MapStore store) {
        double halfW = width / 2.0 / zoom, halfH = height / 2.0 / zoom;
        int rx0 = (int) Math.floor(centerX - halfW) >> MapStore.REGION_SHIFT;
        int rx1 = (int) Math.floor(centerX + halfW) >> MapStore.REGION_SHIFT;
        int rz0 = (int) Math.floor(centerZ - halfH) >> MapStore.REGION_SHIFT;
        int rz1 = (int) Math.floor(centerZ + halfH) >> MapStore.REGION_SHIFT;

        int bx = (int) Math.floor(centerX), bz = (int) Math.floor(centerZ);
        g.pose().pushMatrix();
        g.pose().translate(width / 2f, height / 2f);
        g.pose().scale(zoom, zoom);
        g.pose().translate((float) -(centerX - bx), (float) -(centerZ - bz));
        int uploads = UPLOADS_PER_FRAME;
        long now = System.currentTimeMillis();
        try {
            for (int rx = rx0; rx <= rx1; rx++) {
                for (int rz = rz0; rz <= rz1; rz++) {
                    MapStore.Region region = store.region(rx, rz, false);
                    if (region == null) continue;
                    long key = ((long) rx << 32) | (rz & 0xFFFFFFFFL);
                    Tex tex = TEXTURES.get(key);
                    if (tex == null) {
                        if (uploads <= 0) continue;
                        tex = new Tex(key);
                        TEXTURES.put(key, tex);
                        evict();
                    }
                    if (tex.version != region.version && uploads > 0 && now - tex.uploadedAt > 400) {
                        upload(tex, region);
                        tex.uploadedAt = now;
                        uploads--;
                    }
                    if (tex.version < 0) continue;
                    int size = MapStore.REGION_SIZE;
                    g.blit(RenderPipelines.GUI_TEXTURED, tex.id, rx * size - bx, rz * size - bz, 0f, 0f, size, size, size, size);
                }
            }
        } finally {
            g.pose().popMatrix();
        }
    }

    private static void upload(Tex tex, MapStore.Region region) {
        NativeImage pixels = tex.texture.getPixels();
        byte[] colors = region.colors;
        int size = MapStore.REGION_SIZE;
        for (int z = 0; z < size; z++) {
            int row = z * size;
            for (int x = 0; x < size; x++) {
                pixels.setPixel(x, z, MapColor.getColorFromPackedId(colors[row + x]));
            }
        }
        tex.texture.upload();
        tex.version = region.version;
    }

    private static void evict() {
        if (TEXTURES.size() <= MAX_TEXTURES) return;
        var tm = Minecraft.getInstance().getTextureManager();
        Iterator<Map.Entry<Long, Tex>> it = TEXTURES.entrySet().iterator();
        while (TEXTURES.size() > MAX_TEXTURES && it.hasNext()) {
            tm.release(it.next().getValue().id);
            it.remove();
        }
    }

    /** Chunk lines when zoomed in far enough to be useful. */
    private void drawGrid(GuiGraphicsExtractor g) {
        if (zoom < 3f) return;
        int color = 0x16FFFFFF;
        double left = centerX - width / 2.0 / zoom, top = centerZ - height / 2.0 / zoom;
        for (int x = (int) Math.floor(left / 16) * 16; x < left + width / zoom + 16; x += 16) {
            int sx = (int) Math.round(screenX(x));
            g.fill(sx, 0, sx + 1, height, color);
        }
        for (int z = (int) Math.floor(top / 16) * 16; z < top + height / zoom + 16; z += 16) {
            int sy = (int) Math.round(screenY(z));
            g.fill(0, sy, width, sy + 1, color);
        }
    }

    // -- Markers --------------------------------------------------------------------------

    private double screenX(double worldX) { return width / 2.0 + (worldX - centerX) * zoom; }
    private double screenY(double worldZ) { return height / 2.0 + (worldZ - centerZ) * zoom; }
    private double worldX(double sx) { return centerX + (sx - width / 2.0) / zoom; }
    private double worldZ(double sy) { return centerZ + (sy - height / 2.0) / zoom; }

    private void drawWaypoints(GuiGraphicsExtractor g, Minecraft mc) {
        List<WaypointManager.Waypoint> list = WaypointManager.INSTANCE.visibleInDimension();
        for (WaypointManager.Waypoint w : list) {
            int sx = (int) Math.round(screenX(w.x() + 0.5)), sy = (int) Math.round(screenY(w.z() + 0.5));
            if (sx < -40 || sy < -20 || sx > width + 40 || sy > height + 20) continue;
            int c = w.death() ? WaypointManager.DEATH_COLOR : w.color();
            g.fill(sx - 3, sy - 3, sx + 3, sy + 3, 0xFF000000);
            g.fill(sx - 2, sy - 2, sx + 2, sy + 2, c);
            label(g, w.name(), sx, sy + 5, c);
        }
    }

    private void drawPlayers(GuiGraphicsExtractor g, Minecraft mc) {
        for (Player other : mc.level.players()) {
            if (other == mc.player) continue;
            int sx = (int) Math.round(screenX(other.getX())), sy = (int) Math.round(screenY(other.getZ()));
            if (sx < 0 || sy < 0 || sx > width || sy > height) continue;
            g.fill(sx - 2, sy - 2, sx + 2, sy + 2, 0xFF000000);
            g.fill(sx - 1, sy - 1, sx + 1, sy + 1, 0xFFFFFFFF);
            label(g, other.getName().getString(), sx, sy + 4, 0xFFFFFFFF);
        }
    }

    private void label(GuiGraphicsExtractor g, String text, int cx, int y, int color) {
        int w = font.width(text);
        g.fill(cx - w / 2 - 2, y - 1, cx + w / 2 + 2, y + 9, 0xA0000000);
        g.text(font, text, cx - w / 2, y, color, false);
    }

    private void drawSelf(GuiGraphicsExtractor g, Minecraft mc) {
        float sx = (float) screenX(mc.player.getX()), sy = (float) screenY(mc.player.getZ());
        g.pose().pushMatrix();
        g.pose().translate(sx, sy);
        // Yaw 0 faces south, which is down on the map; the arrow texture points up.
        g.pose().rotate((float) Math.toRadians(mc.player.getYRot() + 180f));
        g.blit(RenderPipelines.GUI_TEXTURED, arrowTexture(), -8, -8, 0f, 0f, 16, 16, 12, 12, 12, 12);
        g.pose().popMatrix();
    }

    private static Identifier arrowTexture() {
        if (arrow != null) return arrow;
        int size = 12;
        NativeImage image = new NativeImage(size, size, true);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                // A dart: wide at the bottom, pointed at the top, with a notch in the tail.
                double fx = Math.abs(x + 0.5 - size / 2.0), fy = y + 0.5;
                boolean inside = fx <= fy / 2.0 && fy <= size - fx * 0.9;
                boolean edge = inside && !(fx + 1 <= (fy - 1) / 2.0 && fy + 1.2 <= size - (fx + 1) * 0.9);
                if (inside) image.setPixel(x, y, edge ? 0xFF000000 : 0xFFFFFFFF);
            }
        }
        arrow = Identifier.fromNamespaceAndPath("inky-client", "map/arrow");
        Minecraft.getInstance().getTextureManager().register(arrow, new DynamicTexture(() -> "inky map arrow", image));
        return arrow;
    }

    // -- Chrome ---------------------------------------------------------------------------

    private void drawChrome(GuiGraphicsExtractor g, Minecraft mc, WorldMap module, MapStore store) {
        String dim = WaypointManager.dimension().replace("minecraft:", "").replace('_', ' ');
        String title = "World Map  ·  " + Character.toUpperCase(dim.charAt(0)) + dim.substring(1);
        g.fill(0, 0, width, 16, 0xC0000000);
        g.text(font, title, 6, 4, Palette.accent, false);
        if (!module.isEnabled()) {
            String warn = "World Map is off, so nothing new is being recorded";
            int x = Math.max(width - font.width(warn) - 6, font.width(title) + 18);
            g.text(font, warn, x, 4, 0xFFFF6B6B, false);
        }

        int wx = (int) Math.floor(worldX(mouseX)), wz = (int) Math.floor(worldZ(mouseY));
        String info = String.format(Locale.ROOT, "%d, %d   Zoom %s", wx, wz, zoomText());
        if (store.get(wx, wz) == 0) info += "  (unexplored)";
        g.fill(0, height - 14, width, height, 0xC0000000);
        g.text(font, info, 6, height - 11, 0xFFE0E0E8, false);

        // The longest hint that fits beside the cursor readout.
        int room = width - font.width(info) - 24;
        for (String hint : HINTS) {
            if (font.width(hint) > room) continue;
            g.text(font, hint, width - font.width(hint) - 6, height - 11, 0xFFA0A0B0, false);
            break;
        }
    }

    private static final String[] HINTS = {
        "Drag: move  ·  Scroll: zoom  ·  Right-click: waypoint  ·  Space: centre  ·  M: close",
        "Right-click: waypoint  ·  Space: centre  ·  M: close",
        "Space: centre  ·  M: close"
    };

    private String zoomText() {
        return zoom >= 1 ? String.format(Locale.ROOT, "%dx", Math.round(zoom))
                         : String.format(Locale.ROOT, "1/%dx", Math.round(1 / zoom));
    }

    // -- Input ----------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) {
            dragging = true;
            return true;
        }
        if (event.button() == 1) {
            addWaypoint((int) Math.floor(worldX(event.x())), (int) Math.floor(worldZ(event.y())));
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void addWaypoint(int x, int z) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        int y = mc.level.hasChunk(x >> 4, z >> 4)
            ? mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z)
            : mc.player.getBlockY();
        List<WaypointManager.Waypoint> list = WaypointManager.INSTANCE.current();
        int n = 1;
        while (true) {
            String candidate = "Waypoint " + n;
            if (list.stream().noneMatch(w -> w.name().equalsIgnoreCase(candidate))) break;
            n++;
        }
        var wp = WaypointManager.INSTANCE.add("Waypoint " + n, x, y, z, false);
        InkyClient.NOTIFICATIONS.push(wp.name() + " saved at " + x + ", " + z, true);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!dragging) return super.mouseDragged(event, dx, dy);
        follow = false;
        centerX -= dx / zoom;
        centerZ -= dy / zoom;
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (scrollY == 0) return false;
        double beforeX = worldX(x), beforeZ = worldZ(y);
        float next = scrollY > 0 ? zoom * 2 : zoom / 2;
        zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, next));
        if (!follow) {
            // Keep the spot under the cursor where it is.
            centerX = beforeX - (x - width / 2.0) / zoom;
            centerZ = beforeZ - (y - height / 2.0) / zoom;
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_M) {
            onClose();
            return true;
        }
        if (key == GLFW.GLFW_KEY_SPACE) {
            follow = true;
            return true;
        }
        if (key == GLFW.GLFW_KEY_EQUAL || key == GLFW.GLFW_KEY_KP_ADD) {
            zoom = Math.min(MAX_ZOOM, zoom * 2);
            return true;
        }
        if (key == GLFW.GLFW_KEY_MINUS || key == GLFW.GLFW_KEY_KP_SUBTRACT) {
            zoom = Math.max(MIN_ZOOM, zoom / 2);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        lastKey = viewKey();
        lastX = centerX;
        lastZ = centerZ;
        lastZoom = zoom;
        lastFollow = follow;
        super.onClose();
    }

    /** Sets the zoom; used by the server test. */
    public float debugZoomValue() {
        return zoom;
    }

    public void debugZoom(float value) {
        zoom = value;
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
