package dev.inky.client.module.modules.hud;

import com.mojang.blaze3d.platform.NativeImage;
import dev.inky.client.core.WaypointManager;
import dev.inky.client.core.map.MapStore;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.HudModule;
import dev.inky.client.module.modules.render.WorldMap;
import dev.inky.client.ui.MapScreen;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.material.MapColor;

/**
 * A small map in the corner, drawn from what the World Map has recorded, north up, with you in
 * the middle, other players you can see and your waypoints.
 *
 * <p>The map is a texture of one pixel per block around you, rebuilt a few times a second from
 * the World Map's store; pixels outside the round or rounded-square shape are left transparent,
 * so the shape needs no clipping.
 */
public class Minimap extends HudModule {

    public enum Shape { ROUND, SQUARE }

    public final NumberSetting<Integer> size = register(new NumberSetting<>("Size", "Width of the map on screen", 110, 60, 220));
    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range", "Blocks from you to the edge of the map", 64, 24, 192));
    public final EnumSetting<Shape> shape = register(new EnumSetting<>("Shape", "Round or rounded square", Shape.ROUND));
    public final BooleanSetting players = register(new BooleanSetting("Players", "Show other players you can see", true));
    public final BooleanSetting waypoints = register(new BooleanSetting("Waypoints", "Show your waypoints; ones out of range sit on the edge", true));
    public final BooleanSetting coords = register(new BooleanSetting("Coordinates", "Show your coordinates under the map", true));

    private static final Identifier ID = Identifier.fromNamespaceAndPath("inky-client", "minimap");
    private static final long REBUILD_MS = 250;

    private DynamicTexture texture;
    private int texSize, texRadius;
    private Shape texShape;
    private MapStore texStore;
    private int centreX, centreZ;
    private long builtAt;

    public Minimap() {
        super("Minimap", "A small World Map in the corner", Anchor.TOP_RIGHT, -4, 4);
    }

    @Override public int width()  { return size.asInt(); }
    @Override public int height() { return size.asInt() + (coords.get() ? 14 : 0); }

    @Override
    protected void onDisable() {
        release();
    }

    @Override
    public void renderHud(GuiGraphicsExtractor g, Font font) {
        if (mc.player == null || mc.level == null) return;
        WorldMap map = WorldMap.INSTANCE;
        MapStore store = map != null && map.isEnabled() ? map.store() : null;

        int s = size.asInt(), x = x(), y = y();
        boolean round = shape.getValue() == Shape.ROUND;
        int corner = round ? s / 2 : 10;

        Draw.shadow(g, x, y, s, s, corner, 5, 0x80000000);
        Draw.round(g, x, y, s, s, corner, 0x60000000 | (Palette.accent & 0xFFFFFF)); // rim
        Draw.round(g, x + 1, y + 1, s - 2, s - 2, Math.max(0, corner - 1), 0xFF0E0E13);

        int inner = s - 4, ix = x + 2, iy = y + 2;
        if (store != null) {
            rebuild(store);
            if (texture != null) {
                g.blit(RenderPipelines.GUI_TEXTURED, ID, ix, iy, 0f, 0f, inner, inner, texSize, texSize, texSize, texSize);
            }
        } else {
            centreX = mc.player.getBlockX();
            centreZ = mc.player.getBlockZ();
            String off = "Turn on World Map";
            Draw.str(g, font, off, x + (s - Draw.width(font, off)) / 2, y + s / 2 - 4, Palette.TEXT_LO);
        }

        double perBlock = inner / (double) (texSize > 0 ? texSize : range.asInt() * 2);
        double cx = ix + inner / 2.0, cy = iy + inner / 2.0;
        double radius = inner / 2.0;

        if (waypoints.get()) {
            for (var w : WaypointManager.INSTANCE.visibleInDimension()) {
                double dx = (w.x() + 0.5 - centreX) * perBlock, dz = (w.z() + 0.5 - centreZ) * perBlock;
                double[] p = keepInside(dx, dz, radius - 3, round);
                int c = w.death() ? WaypointManager.DEATH_COLOR : w.color();
                Draw.dot(g, (int) Math.round(cx + p[0]) - 2, (int) Math.round(cy + p[1]) - 2, 5, 0xFF000000);
                Draw.dot(g, (int) Math.round(cx + p[0]) - 1, (int) Math.round(cy + p[1]) - 1, 3, c);
            }
        }

        if (players.get()) {
            for (Player p : mc.level.players()) {
                if (p == mc.player || p.isSpectator()) continue;
                double dx = (p.getX() - centreX) * perBlock, dz = (p.getZ() - centreZ) * perBlock;
                if (!inside(dx, dz, radius - 2, round)) continue;
                boolean friend = dev.inky.client.core.FriendManager.INSTANCE.isFriend(p);
                int px = (int) Math.round(cx + dx), pz = (int) Math.round(cy + dz);
                Draw.dot(g, px - 2, pz - 2, 5, 0xFF000000);
                Draw.dot(g, px - 1, pz - 1, 3, friend ? Palette.SUCCESS : Palette.DANGER);
            }
        }

        // You: the World Map's arrow, where you are now within the last rebuild.
        double sx = cx + (mc.player.getX() - centreX) * perBlock, sz = cy + (mc.player.getZ() - centreZ) * perBlock;
        g.pose().pushMatrix();
        g.pose().translate((float) sx, (float) sz);
        g.pose().rotate((float) Math.toRadians(mc.player.getYRot() + 180f));
        g.blit(RenderPipelines.GUI_TEXTURED, MapScreen.arrowTexture(), -5, -5, 0f, 0f, 10, 10, 12, 12, 12, 12);
        g.pose().popMatrix();

        // North marker on the top edge.
        int nx = x + s / 2, ny = y + 1;
        Draw.round(g, nx - 5, ny - 1, 10, 10, 5, 0xE0121218);
        Draw.str(g, font, "N", nx - Draw.width(font, "N", Draw.Face.SM) / 2, ny + 1, Palette.accent, Draw.Face.SM);

        if (coords.get()) {
            String text = mc.player.getBlockX() + ", " + mc.player.getBlockY() + ", " + mc.player.getBlockZ();
            int tw = Draw.width(font, text) + 12;
            int tx = x + (s - tw) / 2, ty = y + s + 3;
            Draw.round(g, tx, ty, tw, 11, 4, 0xD0121218);
            Draw.str(g, font, text, tx + 6, ty + 2, Palette.TEXT_HI);
        }
        measure(s, height());
    }

    private static boolean inside(double dx, double dz, double r, boolean round) {
        return round ? dx * dx + dz * dz <= r * r : Math.abs(dx) <= r && Math.abs(dz) <= r;
    }

    /** Pulls a point back onto the edge when it lies outside the map. */
    private static double[] keepInside(double dx, double dz, double r, boolean round) {
        if (inside(dx, dz, r, round)) return new double[]{ dx, dz };
        double k = round ? r / Math.sqrt(dx * dx + dz * dz) : r / Math.max(Math.abs(dx), Math.abs(dz));
        return new double[]{ dx * k, dz * k };
    }

    // -- Texture ----------------------------------------------------------------------------------

    private void rebuild(MapStore store) {
        int radius = range.asInt(), px = mc.player.getBlockX(), pz = mc.player.getBlockZ();
        long now = System.currentTimeMillis();
        boolean resized = texture == null || texRadius != radius || texShape != shape.getValue();
        boolean moved = px != centreX || pz != centreZ || store != texStore;
        if (!resized && now - builtAt < (moved ? 100 : REBUILD_MS)) return;

        if (resized) {
            release();
            texRadius = radius;
            texSize = radius * 2;
            texShape = shape.getValue();
            texture = new DynamicTexture(() -> "inky minimap", texSize, texSize, true);
            mc.getTextureManager().register(ID, texture);
        }
        centreX = px;
        centreZ = pz;
        texStore = store;
        builtAt = now;

        NativeImage pixels = texture.getPixels();
        int n = texSize;
        double half = n / 2.0;
        double corner = texShape == Shape.ROUND ? half : n * 0.09;
        for (int z = 0; z < n; z++) {
            for (int x = 0; x < n; x++) {
                int colour = 0;
                if (insideShape(x + 0.5 - half, z + 0.5 - half, half, corner)) {
                    byte packed = store.get(px - radius + x, pz - radius + z);
                    colour = packed == 0 ? 0 : MapColor.getColorFromPackedId(packed);
                }
                pixels.setPixel(x, z, colour);
            }
        }
        texture.upload();
    }

    /** Inside a square of half-size {@code half} with corners rounded by {@code corner} (a circle when equal). */
    private static boolean insideShape(double dx, double dz, double half, double corner) {
        double ax = Math.abs(dx) - (half - corner), az = Math.abs(dz) - (half - corner);
        if (ax <= 0 || az <= 0) return Math.abs(dx) <= half && Math.abs(dz) <= half;
        return ax * ax + az * az <= corner * corner;
    }

    private void release() {
        if (texture != null) {
            mc.getTextureManager().release(ID);
            texture = null;
        }
    }
}
