package dev.inky.client.ui;

import dev.inky.client.InkyClient;
import dev.inky.client.core.Perf;
import dev.inky.client.module.HudModule;
import dev.inky.client.module.Module;
import dev.inky.client.module.modules.misc.Interface;
import dev.inky.client.ui.core.Anim;
import dev.inky.client.ui.core.Draw;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.util.HashSet;
import java.util.Set;

/**
 * The always-on HUD layer.
 *
 * <p>The HUD is laid out in its own drawing units and scaled as a whole, so it keeps a consistent,
 * compact size whatever the vanilla GUI scale is (at a large GUI scale the old HUD simply grew
 * with it). {@link #width()} and {@link #height()} are the HUD's virtual screen in those units;
 * elements anchor against that, and the HUD editor maps the mouse into the same space.
 */
public final class HudLayer {

    private static final Identifier ID = Identifier.fromNamespaceAndPath("inky-client", "hud");
    private static final Set<String> FAILED = new HashSet<>();

    private static float scale = 1f;
    private static int width = 320, height = 240;

    private HudLayer() {}

    public static void init() {
        HudElementRegistry.addLast(ID, (graphics, deltaTracker) -> render(graphics));
    }

    public static float scale() { return scale; }
    public static int width()   { return width; }
    public static int height()  { return height; }

    /** Recomputes the HUD scale and virtual screen size for the current window and settings. */
    public static void prepare() {
        Minecraft mc = Minecraft.getInstance();
        float target = Interface.INSTANCE != null ? Interface.INSTANCE.hudPixelScale() : 2.2f;
        scale = Math.max(0.25f, Math.min(4f, target / Draw.guiScale()));
        width  = Math.round(mc.getWindow().getGuiScaledWidth() / scale);
        height = Math.round(mc.getWindow().getGuiScaledHeight() / scale);
    }

    private static void render(GuiGraphicsExtractor g) {
        Perf.frame();
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden()) return;
        if (ClickGuiScreen.isOpen() || mc.gui.screen() instanceof HudEditorScreen) return;
        // The overlay sits above the whole game window, so with an inventory or chest open the HUD
        // drawn into it would cover that screen; in the normal game the screen covers the HUD.
        if (dev.inky.client.module.modules.misc.StreamProof.active()
                && dev.inky.client.core.streamproof.StreamProofOverlay.screenCovers()) return;
        GuiGraphicsExtractor out = dev.inky.client.core.streamproof.StreamProofOverlay.redirect(g, 0, 0);
        var nametags = dev.inky.client.module.modules.render.Nametags.INSTANCE;
        if (nametags != null) nametags.renderTags(out);
        var waypoints = dev.inky.client.module.modules.render.Waypoints.INSTANCE;
        if (waypoints != null) waypoints.renderLabels(out);
        var portals = dev.inky.client.module.modules.render.PortalPreview.INSTANCE;
        if (portals != null) portals.renderLabels(out);
        var xray = dev.inky.client.module.modules.render.XRay.INSTANCE;
        if (xray != null) xray.renderLabels(out);
        var items = dev.inky.client.module.modules.render.ItemESP.INSTANCE;
        if (items != null) items.renderLabels(out);
        var logouts = dev.inky.client.module.modules.render.LogoutSpots.INSTANCE;
        if (logouts != null) logouts.renderLabels(out);
        var reveal = dev.inky.client.module.modules.render.Reveal.INSTANCE;
        if (reveal != null) reveal.renderLabels(out);
        var mobInfo = dev.inky.client.module.modules.render.MobInfo.INSTANCE;
        if (mobInfo != null) mobInfo.renderLabels(out);
        var lightLeak = dev.inky.client.module.modules.render.LightLeak.INSTANCE;
        if (lightLeak != null) lightLeak.renderLabels(out);
        var baseFinder = dev.inky.client.module.modules.render.BaseFinder.INSTANCE;
        if (baseFinder != null) baseFinder.renderLabels(out);
        var digRadar = dev.inky.client.module.modules.render.DigRadar.INSTANCE;
        if (digRadar != null) digRadar.renderLabels(out);
        var auction = dev.inky.client.module.modules.misc.AuctionLooker.INSTANCE;
        if (auction != null) auction.renderLabels(out);
        var portalFinder = dev.inky.client.module.modules.render.EndPortalFinder.INSTANCE;
        if (portalFinder != null) portalFinder.renderLabels(out);
        var itemPeek = dev.inky.client.module.modules.render.ItemPeek.INSTANCE;
        if (itemPeek != null) itemPeek.renderPanel(out);
        var hologram = dev.inky.client.module.modules.render.Hologram.INSTANCE;
        if (hologram != null) hologram.renderPanel(out);
        var cornerTool = dev.inky.client.module.modules.render.CornerTool.INSTANCE;
        if (cornerTool != null) cornerTool.renderHint(out);
        var tracers = dev.inky.client.module.modules.render.Tracers.INSTANCE;
        if (tracers != null) tracers.renderOffscreen(out);
        draw(out);
    }

    /** Draws the whole HUD. Also used by the capture preview. */
    public static void draw(GuiGraphicsExtractor g) {
        long t = Perf.start();
        Anim.beginFrame();
        prepare();
        var font = Minecraft.getInstance().font;

        g.pose().pushMatrix();
        g.pose().scale(scale, scale);
        Draw.setUiScale(scale);
        try {
            for (Module m : InkyClient.MODULE_MANAGER.getModules()) {
                if (!(m instanceof HudModule h) || !h.isEnabled()) continue;
                try {
                    h.beginMeasure();
                    h.renderHud(g, font);
                    h.endMeasure();
                } catch (Exception e) {
                    if (FAILED.add(m.getName())) {
                        InkyClient.LOG.error("HUD element {} failed and will be skipped", m.getName(), e);
                    }
                }
            }
            ArrayListHud.render(g, font);
            InkyClient.NOTIFICATIONS.render(g, font);
        } finally {
            Draw.setUiScale(1f);
            g.pose().popMatrix();
        }
        Perf.end(Perf.HUD, t);
    }
}
