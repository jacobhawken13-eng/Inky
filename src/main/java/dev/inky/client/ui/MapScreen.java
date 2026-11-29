package dev.inky.client.ui;

import com.mojang.blaze3d.platform.NativeImage;
import dev.inky.client.InkyClient;
import dev.inky.client.core.FriendManager;
import dev.inky.client.core.WaypointManager;
import dev.inky.client.core.map.MapStore;
import dev.inky.client.core.map.OreMemory;
import dev.inky.client.core.map.PlayerTracker;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.module.modules.render.PortalPreview;
import dev.inky.client.module.modules.render.WorldMap;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The full-screen world map.
 *
 * <p>Everything you have explored is drawn from saved regions. Close up each region is a full
 * 512x512 texture; far out it drops to a 64x64 summary built straight from disk, so a view tens of
 * thousands of blocks wide stays cheap. On top: players you can see (with their faces), where you
 * last saw the ones who left your range and the path they took, remembered ores and portals,
 * waypoints, and you. Drag to move, scroll to zoom around the cursor, right-click for a waypoint,
 * middle-click to travel there with Baritone, Space to centre, M or Esc to close.
 */
public class MapScreen extends Screen {

    private static final float MIN_ZOOM = 1 / 64f, MAX_ZOOM = 8f;
    /** Below this zoom (screen pixels per block) regions are drawn from their small summaries. */
    private static final float LOW_ZOOM = 0.25f;
    private static final int LOW_SIZE = 64;
    private static final int MAX_FULL = 96, MAX_LOW = 1500;
    private static final int FULL_UPLOADS_PER_FRAME = 3, LOW_BUILDS_PER_FRAME = 12;

    /** View kept between openings, per world and dimension. */
    private static String lastKey = "";
    private static double lastX, lastZ;
    private static float lastZoom = 1f;
    private static boolean lastFollow = true;

    private static final class Tex {
        final DynamicTexture texture;
        final Identifier id;
        final int size;
        int version = -1;
        long uploadedAt;

        Tex(String kind, long key, int size) {
            this.size = size;
            texture = new DynamicTexture(() -> "inky map " + kind, size, size, true);
            id = Identifier.fromNamespaceAndPath("inky-client", "map/" + kind + "/" + Long.toHexString(key));
            Minecraft.getInstance().getTextureManager().register(id, texture);
        }
    }

    private static final Map<Long, Tex> FULL = new LinkedHashMap<>(16, 0.75f, true);
    private static final Map<Long, Tex> LOW = new LinkedHashMap<>(64, 0.75f, true);
    private static Identifier arrow;

    /** Counts from the last frame, read by the server test. */
    public static int debugRegions, debugBuilt, debugDrawn;

    private double centerX, centerZ;
    private float zoom;
    private boolean follow;
    private boolean dragging;
    private double mouseX, mouseY;
    private String hover;

    private record Chip(String label, BooleanSetting setting, int x0, int x1) {}
    private final List<Chip> chips = new ArrayList<>();

    public MapScreen() {
        super(Component.literal("World Map"));
        Minecraft mc = Minecraft.getInstance();
        if (viewKey().equals(lastKey) && mc.player != null) {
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

    /** Frees every map texture; called when the world or dimension changes. */
    public static void releaseTextures() {
        var tm = Minecraft.getInstance().getTextureManager();
        for (Tex t : FULL.values()) tm.release(t.id);
        for (Tex t : LOW.values()) tm.release(t.id);
        FULL.clear();
        LOW.clear();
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
        hover = null;

        drawTiles(g, store);
        drawGrid(g);
        if (module.showOres.get()) drawOres(g);
        if (module.showPortals.get()) drawPortals(g);
        if (module.showBases.get()) drawBases(g);
        if (module.showWaypoints.get()) drawWaypoints(g);
        if (module.showPlayers.get()) drawPlayers(g, mc, module);
        drawSelf(g, mc);
        drawChrome(g, mc, module, store);
    }

    // -- Tiles ----------------------------------------------------------------------------

    private void drawTiles(GuiGraphicsExtractor g, MapStore store) {
        boolean low = zoom < LOW_ZOOM;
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
        int budget = low ? LOW_BUILDS_PER_FRAME : FULL_UPLOADS_PER_FRAME;
        long now = System.currentTimeMillis();
        int size = MapStore.REGION_SIZE;
        try {
            // Nearest regions first, so zooming out fills in from where you are looking.
            List<long[]> order = new ArrayList<>();
            double crx = centerX / size - 0.5, crz = centerZ / size - 0.5;
            for (int rx = rx0; rx <= rx1; rx++) {
                for (int rz = rz0; rz <= rz1; rz++) {
                    if (store.has(rx, rz)) order.add(new long[]{rx, rz, (long) ((rx - crx) * (rx - crx) + (rz - crz) * (rz - crz))});
                }
            }
            order.sort((p, q) -> Long.compare(p[2], q[2]));
            debugRegions = order.size();
            debugDrawn = 0;
            for (long[] r : order) {
                int rx = (int) r[0], rz = (int) r[1];
                long key = ((long) rx << 32) | (rz & 0xFFFFFFFFL);
                Tex tex = (low ? LOW : FULL).get(key);
                // Against the version the store keeps for every region, in memory or not.
                boolean stale = tex == null || tex.version != store.version(rx, rz);
                if (stale && budget > 0 && (tex == null || now - tex.uploadedAt > 400)) {
                    MapStore.Region region = low ? store.peek(rx, rz) : store.region(rx, rz, false);
                    if (region != null) {
                        if (tex == null) {
                            tex = new Tex(low ? "low" : "full", key, low ? LOW_SIZE : size);
                            (low ? LOW : FULL).put(key, tex);
                            evict(low ? LOW : FULL, low ? MAX_LOW : MAX_FULL);
                        }
                        if (low) buildLow(tex, region);
                        else upload(tex, region);
                        tex.uploadedAt = now;
                        budget--;
                        debugBuilt++;
                    }
                }
                if (tex == null || tex.version < 0) continue;
                debugDrawn++;
                g.blit(RenderPipelines.GUI_TEXTURED, tex.id, rx * size - bx, rz * size - bz, 0f, 0f,
                    size, size, tex.size, tex.size, tex.size, tex.size);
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
            for (int x = 0; x < size; x++) pixels.setPixel(x, z, MapColor.getColorFromPackedId(colors[row + x]));
        }
        tex.texture.upload();
        tex.version = region.version;
    }

    /** One pixel per 8x8 blocks: the middle block, or any explored one when the middle is not. */
    private static void buildLow(Tex tex, MapStore.Region region) {
        NativeImage pixels = tex.texture.getPixels();
        byte[] colors = region.colors;
        int size = MapStore.REGION_SIZE, step = size / LOW_SIZE;
        for (int zi = 0; zi < LOW_SIZE; zi++) {
            for (int xi = 0; xi < LOW_SIZE; xi++) {
                byte c = colors[(xi * step + step / 2) + (zi * step + step / 2) * size];
                for (int j = 0; c == 0 && j < step * step; j++) {
                    c = colors[(xi * step + j % step) + (zi * step + j / step) * size];
                }
                pixels.setPixel(xi, zi, MapColor.getColorFromPackedId(c));
            }
        }
        tex.texture.upload();
        tex.version = region.version;
    }

    private static void evict(Map<Long, Tex> cache, int max) {
        if (cache.size() <= max) return;
        var tm = Minecraft.getInstance().getTextureManager();
        Iterator<Map.Entry<Long, Tex>> it = cache.entrySet().iterator();
        while (cache.size() > max && it.hasNext()) {
            tm.release(it.next().getValue().id);
            it.remove();
        }
    }

    /** Chunk lines close up, region lines far out. */
    private void drawGrid(GuiGraphicsExtractor g) {
        int step;
        int color;
        if (zoom >= 3f) { step = 16; color = 0x16FFFFFF; }
        else if (zoom <= 1 / 8f) { step = MapStore.REGION_SIZE * 8; color = 0x10FFFFFF; }
        else return;
        double left = centerX - width / 2.0 / zoom, top = centerZ - height / 2.0 / zoom;
        for (long x = (long) Math.floor(left / step) * step; x < left + width / zoom + step; x += step) {
            int sx = (int) Math.round(screenX(x));
            g.fill(sx, 16, sx + 1, height - 14, color);
        }
        for (long z = (long) Math.floor(top / step) * step; z < top + height / zoom + step; z += step) {
            int sy = (int) Math.round(screenY(z));
            g.fill(0, sy, width, sy + 1, color);
        }
    }

    // -- Markers --------------------------------------------------------------------------

    private double screenX(double worldX) { return width / 2.0 + (worldX - centerX) * zoom; }
    private double screenY(double worldZ) { return height / 2.0 + (worldZ - centerZ) * zoom; }
    private double worldX(double sx) { return centerX + (sx - width / 2.0) / zoom; }
    private double worldZ(double sy) { return centerZ + (sy - height / 2.0) / zoom; }

    private boolean onScreen(double sx, double sy, int margin) {
        return sx >= -margin && sy >= -margin && sx <= width + margin && sy <= height + margin;
    }

    private boolean hovered(double sx, double sy, int r) {
        return Math.abs(mouseX - sx) <= r && Math.abs(mouseY - sy) <= r;
    }

    private void drawOres(GuiGraphicsExtractor g) {
        // Diamonds are in every chunk underground, so far out they would only be noise.
        if (zoom < 0.5f) return;
        OreMemory.INSTANCE.sync();
        int s = zoom >= 4 ? 5 : 3;
        OreMemory.INSTANCE.forEachVein(v -> {
            if (!v.ore().mapWorthy()) return;
            if (v.ore() == OreMemory.Ore.DIAMOND && zoom < 2f) return; // in every chunk: only worth showing close up
            double sx = screenX(v.x() + 0.5), sy = screenY(v.z() + 0.5);
            if (!onScreen(sx, sy, 4)) return;
            int x = (int) Math.round(sx) - s / 2, y = (int) Math.round(sy) - s / 2;
            g.fill(x - 1, y - 1, x + s + 1, y + s + 1, 0xC0000000);
            g.fill(x, y, x + s, y + s, v.ore().color);
            if (zoom >= 4 && v.count() > 1) g.text(font, "×" + v.count(), x + s + 2, y - 1, v.ore().color, true);
            if (hover == null && hovered(sx, sy, Math.max(3, s))) {
                hover = v.ore().label + (v.count() > 1 ? " ×" + v.count() : "") + " at " + v.x() + ", " + v.y() + ", " + v.z();
            }
        });
    }

    private void drawPortals(GuiGraphicsExtractor g) {
        PortalPreview preview = PortalPreview.INSTANCE;
        if (preview == null) return;
        LongOpenHashSet blocks = preview.portalsIn(WaypointManager.dimension());
        // One marker per portal: blocks within a few blocks of each other are the same portal.
        LongOpenHashSet drawn = new LongOpenHashSet();
        var it = blocks.iterator();
        while (it.hasNext()) {
            long p = it.nextLong();
            int x = BlockPos.getX(p), y = BlockPos.getY(p), z = BlockPos.getZ(p);
            long cell = ((long) (x >> 3) << 32) | ((z >> 3) & 0xFFFFFFFFL);
            if (!drawn.add(cell)) continue;
            double sx = screenX(x + 0.5), sy = screenY(z + 0.5);
            if (!onScreen(sx, sy, 8)) continue;
            int ix = (int) Math.round(sx), iy = (int) Math.round(sy);
            g.fill(ix - 4, iy - 4, ix + 4, iy + 4, 0xFF000000);
            g.fill(ix - 3, iy - 3, ix + 3, iy + 3, 0xFF8A2BE2);
            g.fill(ix - 1, iy - 2, ix + 1, iy + 2, 0xFFD9B3FF);
            if (hover == null && hovered(sx, sy, 5)) {
                boolean nether = WaypointManager.dimension().endsWith("the_nether");
                hover = "Nether portal at " + x + ", " + y + ", " + z + "  →  "
                    + (nether ? "Overworld about " + x * 8 + ", " + z * 8 : "Nether about " + Math.floorDiv(x, 8) + ", " + Math.floorDiv(z, 8));
            }
        }
    }

    /** BaseFinder's places: a ring sized by how sure it is, with the percentage, and its reasons on hover. */
    private void drawBases(GuiGraphicsExtractor g) {
        var finder = dev.inky.client.module.modules.render.BaseFinder.INSTANCE;
        if (finder == null || !finder.isEnabled()) return;
        for (var c : finder.shown()) {
            double sx = screenX(c.ax() + 0.5), sy = screenY(c.az() + 0.5);
            if (!onScreen(sx, sy, 30)) continue;
            int ix = (int) Math.round(sx), iy = (int) Math.round(sy);
            boolean structure = c.structure() != dev.inky.client.module.modules.render.BaseScoring.Structure.NONE;
            int col = structure ? 0xFF8A8A96 : c.confidence() >= 75 ? Palette.accent : Palette.WARN;
            int r = c.confidence() >= 75 ? 6 : 5;
            g.fill(ix - r - 1, iy - r - 1, ix + r + 1, iy + r + 1, 0xFF000000);
            g.fill(ix - r, iy - r, ix + r, iy + r, col);
            g.fill(ix - r + 2, iy - r + 2, ix + r - 2, iy + r - 2, 0xFF101014);
            g.fill(ix - 1, iy - 1, ix + 1, iy + 1, col);
            // Above the marker: a waypoint made from this place puts its own name below.
            label(g, c.confidence() + "%" + (structure ? " " + c.structure().label : ""), ix, iy - r - 12, col);
            if (hover == null && hovered(sx, sy, r + 2)) {
                hover = (structure ? "Probably " + c.structure().label : "Possible base " + c.confidence() + "%")
                    + " at " + c.ax() + ", " + c.ay() + ", " + c.az() + ": " + c.summary();
            }
        }
    }

    private void drawWaypoints(GuiGraphicsExtractor g) {
        for (WaypointManager.Waypoint w : WaypointManager.INSTANCE.visibleInDimension()) {
            double sx = screenX(w.x() + 0.5), sy = screenY(w.z() + 0.5);
            if (!onScreen(sx, sy, 40)) continue;
            int ix = (int) Math.round(sx), iy = (int) Math.round(sy);
            int c = w.death() ? WaypointManager.DEATH_COLOR : w.color();
            g.fill(ix - 3, iy - 3, ix + 3, iy + 3, 0xFF000000);
            g.fill(ix - 2, iy - 2, ix + 2, iy + 2, c);
            label(g, w.name(), ix, iy + 5, c);
            if (hover == null && hovered(sx, sy, 5)) hover = w.name() + " at " + w.x() + ", " + w.y() + ", " + w.z();
        }
    }

    private void drawPlayers(GuiGraphicsExtractor g, Minecraft mc, WorldMap module) {
        long now = System.currentTimeMillis();
        List<PlayerTracker.Seen> seen = PlayerTracker.INSTANCE.recent(module.rememberMinutes.asInt());

        if (module.showTrails.get()) {
            for (PlayerTracker.Seen s : seen) {
                int base = playerColor(s) & 0xFFFFFF;
                for (PlayerTracker.Point pt : s.trail) {
                    double sx = screenX(pt.x()), sy = screenY(pt.z());
                    if (!onScreen(sx, sy, 2)) continue;
                    // Fades over two minutes, so you can read which way they were going.
                    float age = Math.min(1f, (now - pt.time()) / 120_000f);
                    int alpha = (int) (200 * (1 - age)) + 30;
                    int ix = (int) Math.round(sx), iy = (int) Math.round(sy);
                    g.fill(ix - 1, iy - 1, ix + 1, iy + 1, (alpha << 24) | base);
                }
            }
        }

        for (PlayerTracker.Seen s : seen) {
            double sx = screenX(s.x), sy = screenY(s.z);
            int color = playerColor(s);
            double dist = Math.sqrt(Math.pow(s.x - mc.player.getX(), 2) + Math.pow(s.z - mc.player.getZ(), 2));
            if (!onScreen(sx, sy, 0)) {
                drawEdgeMarker(g, s, sx, sy, color, dist);
                continue;
            }
            int ix = (int) Math.round(sx), iy = (int) Math.round(sy);
            drawFace(g, s, ix, iy, 10, color, s.visible ? 0xFFFFFFFF : 0x88FFFFFF);
            String text;
            if (s.visible) {
                int dy = (int) Math.round(s.y - mc.player.getY());
                String height = dy == 0 ? "" : (dy > 0 ? "  " + dy + " up" : "  " + (-dy) + " down");
                text = s.name + height + "  " + Math.round(dist) + "m";
            } else {
                text = s.name + "  seen " + PlayerTracker.ago(s.lastSeen) + " ago";
            }
            boolean over = hovered(sx, sy, 6);
            if (zoom >= LOW_ZOOM || over) label(g, text, ix, iy + 7, s.visible ? color : 0xFF9A9AA8);
            if (hover == null && over) {
                hover = s.name + (s.visible ? " is here now" : " was last seen here " + PlayerTracker.ago(s.lastSeen) + " ago")
                    + " (" + (int) Math.floor(s.x) + ", " + (int) Math.floor(s.y) + ", " + (int) Math.floor(s.z) + ")";
            }
        }
    }

    /** A small face pinned to the screen edge, pointing at a player who is off the map view. */
    private void drawEdgeMarker(GuiGraphicsExtractor g, PlayerTracker.Seen s, double sx, double sy, int color, double dist) {
        double cx = width / 2.0, cy = height / 2.0;
        double dx = sx - cx, dy = sy - cy;
        double scale = Math.min((cx - 12) / Math.max(1e-6, Math.abs(dx)), (cy - 26) / Math.max(1e-6, Math.abs(dy)));
        int ex = (int) Math.round(cx + dx * scale), ey = (int) Math.round(cy + dy * scale);
        drawFace(g, s, ex, ey, 8, color, s.visible ? 0xFFFFFFFF : 0x88FFFFFF);
        String text = Math.round(dist) + "m";
        int tx = Math.max(2, Math.min(width - font.width(text) - 2, ex - font.width(text) / 2));
        int ty = ey + (dy > 0 ? -16 : 6);
        g.fill(tx - 1, ty - 1, tx + font.width(text) + 1, ty + 9, 0xA0000000);
        g.text(font, text, tx, ty, s.visible ? color : 0xFF9A9AA8, false);
        if (hover == null && hovered(ex, ey, 5)) hover = s.name + " is off the view, " + Math.round(dist) + " blocks away";
    }

    private static void drawFace(GuiGraphicsExtractor g, PlayerTracker.Seen s, int cx, int cy, int size, int border, int tint) {
        int h = size / 2;
        g.fill(cx - h - 1, cy - h - 1, cx + h + 1, cy + h + 1, border);
        if (s.skin != null) PlayerFaceExtractor.extractRenderState(g, s.skin, cx - h, cy - h, size, tint);
        else g.fill(cx - h, cy - h, cx + h, cy + h, 0xFF404048);
    }

    /** Friends in green; everyone else a steady colour from their name, so the same player keeps it. */
    private static int playerColor(PlayerTracker.Seen s) {
        if (FriendManager.INSTANCE != null && FriendManager.INSTANCE.isFriend(s.name)) return 0xFF3DD68C;
        float hue = (s.name.hashCode() & 0xFFFF) / 65535f;
        return 0xFF000000 | (java.awt.Color.HSBtoRGB(hue, 0.55f, 1f) & 0xFFFFFF);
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

    /** The arrow drawn for you on the map; the Minimap uses it too. */
    public static Identifier arrowTexture() {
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
        String dimId = WaypointManager.dimension();
        String dim = dimId.replace("minecraft:", "").replace('_', ' ');
        String title = "World Map  ·  " + Character.toUpperCase(dim.charAt(0)) + dim.substring(1);
        g.fill(0, 0, width, 16, 0xC0000000);
        g.text(font, title, 6, 4, Palette.accent, false);

        // Toggle chips, right-aligned.
        chips.clear();
        String[] labels = { "Players", "Trails", "Ores", "Portals", "Bases", "Waypoints" };
        BooleanSetting[] settings = { module.showPlayers, module.showTrails, module.showOres, module.showPortals, module.showBases, module.showWaypoints };
        int x = width - 4;
        for (int i = labels.length - 1; i >= 0; i--) {
            int w = font.width(labels[i]) + 8;
            if (x - w < font.width(title) + 16) break;
            x -= w;
            boolean on = settings[i].get();
            g.fill(x, 2, x + w - 2, 14, on ? Palette.alpha(Palette.accent, 0.35f) : 0x40FFFFFF);
            g.text(font, labels[i], x + 3, 4, on ? 0xFFF4F4F7 : 0xFF808090, false);
            chips.add(new Chip(labels[i], settings[i], x, x + w - 2));
            x -= 2;
        }

        int wx = (int) Math.floor(worldX(mouseX)), wz = (int) Math.floor(worldZ(mouseY));
        StringBuilder info = new StringBuilder(String.format(Locale.ROOT, "%d, %d", wx, wz));
        if (dimId.endsWith("the_nether")) info.append(String.format(Locale.ROOT, "  (Overworld %d, %d)", wx * 8, wz * 8));
        else if (dimId.endsWith("overworld")) info.append(String.format(Locale.ROOT, "  (Nether %d, %d)", Math.floorDiv(wx, 8), Math.floorDiv(wz, 8)));
        info.append("   Zoom ").append(zoomText());
        if (zoom >= LOW_ZOOM && store.get(wx, wz) == 0) info.append("  unexplored");
        String line = hover != null ? hover : info.toString();
        g.fill(0, height - 14, width, height, 0xC0000000);
        g.text(font, line, 6, height - 11, hover != null ? 0xFFFFFFFF : 0xFFE0E0E8, false);

        if (!module.isEnabled()) {
            String warn = "World Map is off: nothing new is recorded";
            g.text(font, warn, width - font.width(warn) - 6, height - 11, 0xFFFF6B6B, false);
            return;
        }
        int room = width - font.width(line) - 24;
        for (String hint : hints()) {
            if (font.width(hint) > room) continue;
            g.text(font, hint, width - font.width(hint) - 6, height - 11, 0xFFA0A0B0, false);
            break;
        }
    }

    private static List<String> hints() {
        boolean baritone = dev.inky.client.baritone.BaritoneBridge.available();
        List<String> out = new ArrayList<>();
        out.add("Drag  ·  Scroll: zoom  ·  Right-click: waypoint" + (baritone ? "  ·  Middle-click: go there" : "")
            + "  ·  Space: centre  ·  M: close");
        out.add("Right-click: waypoint" + (baritone ? "  ·  Middle: go" : "") + "  ·  Space: centre");
        out.add("Space: centre  ·  M: close");
        return out;
    }

    private String zoomText() {
        return zoom >= 1 ? String.format(Locale.ROOT, "%dx", Math.round(zoom))
                         : String.format(Locale.ROOT, "1/%dx", Math.round(1 / zoom));
    }

    // -- Input ----------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.y() < 16 && event.button() == 0) {
            for (Chip c : chips) {
                if (event.x() >= c.x0() && event.x() < c.x1()) {
                    c.setting().setValue(!c.setting().get());
                    InkyClient.CONFIG.markDirty();
                    return true;
                }
            }
        }
        int wx = (int) Math.floor(worldX(event.x())), wz = (int) Math.floor(worldZ(event.y()));
        switch (event.button()) {
            case 0 -> { dragging = true; return true; }
            case 1 -> { addWaypoint(wx, wz); return true; }
            case 2 -> {
                if (dev.inky.client.baritone.BaritoneBridge.available()
                    && dev.inky.client.baritone.BaritoneBridge.command("goto " + wx + " " + wz)) {
                    InkyClient.NOTIFICATIONS.push("Baritone: going to " + wx + ", " + wz, true);
                }
                return true;
            }
            default -> { return super.mouseClicked(event, doubleClick); }
        }
    }

    private void addWaypoint(int x, int z) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        int y = mc.level.getChunkSource().hasChunk(x >> 4, z >> 4) // ClientLevel.hasChunk is always true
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
        zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, scrollY > 0 ? zoom * 2 : zoom / 2));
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
    public void debugZoom(float value) {
        zoom = value;
    }

    public float debugZoomValue() {
        return zoom;
    }

    /** Moves the view; used by the server test. */
    public void debugCenter(double x, double z) {
        follow = false;
        centerX = x;
        centerZ = z;
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
