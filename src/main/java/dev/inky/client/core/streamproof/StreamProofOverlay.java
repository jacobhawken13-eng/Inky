package dev.inky.client.core.streamproof;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.BlendFactor;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.FilterMode;
import dev.inky.client.core.GammaOverride;
import dev.inky.client.module.modules.render.XRay;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.misc.StreamProof;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.rendertype.OutputTarget;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Render-thread half of StreamProof.
 *
 * <p>Each frame, while the module is on:
 * <ol>
 *   <li>{@link #beginFrame()} clears a private transparent render target the size of the window.</li>
 *   <li>World ESP uses {@link #OUTPUT}, so its geometry lands in that target, not the game frame.
 *       The first such draw copies the world depth across, so depth-tested boxes still hide
 *       behind terrain exactly as before.</li>
 *   <li>Client screens and the HUD call {@link #redirect}, which hands them a graphics extractor
 *       on a separate GUI render state instead of the vanilla one.</li>
 *   <li>{@link #endFrame()} draws that state into the target with a second GUI renderer, reads
 *       the pixels back asynchronously, and passes them to the capture-excluded window.</li>
 * </ol>
 * The game frame that OBS and Discord capture therefore never contains any client visuals.
 */
public final class StreamProofOverlay {

    public static final OutputTarget OUTPUT = new OutputTarget("inky_stream_proof", StreamProofOverlay::worldTarget);

    private static final Vector4f CLEAR = new Vector4f(0f);

    private static TextureTarget target;
    private static GuiRenderState guiState;
    private static GuiRenderer guiRenderer;
    private static OverlayWindow window;

    private static GpuBuffer readBuffer;
    private static long readBytes;
    private static volatile boolean readPending;
    private static volatile boolean dumpRequested;

    private static boolean frameActive, depthCopied, worldUsed, guiUsed, showing;
    private static long lastPresentNanos;
    private static String lastState = "";
    /** StreamProof state last frame, to react when it turns on or off. */
    private static boolean wasActive;

    /**
     * Copies the game frame into the overlay with dark areas lifted, underneath whatever the
     * overlay already holds (destination-over blending on premultiplied colour). Held in a
     * holder class so the pipeline is only built once rendering has started.
     */
    private static final class Brighten {
        static final RenderPipeline PIPELINE = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("inky-client", "pipeline/stream_brighten"))
                .withVertexShader("core/screenquad")
                .withFragmentShader(Identifier.fromNamespaceAndPath("inky-client", "core/brighten"))
                .withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
                .withColorTargetState(new ColorTargetState(new BlendFunction(
                    BlendFactor.ONE_MINUS_DST_ALPHA, BlendFactor.ONE, BlendFactor.ONE_MINUS_DST_ALPHA, BlendFactor.ONE)))
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .build());
    }

    /** Erases the overlay where the hand is; see {@code hand_mask.fsh}. */
    private static final class HandMask {
        static final RenderPipeline PIPELINE = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("inky-client", "pipeline/stream_hand_mask"))
                .withVertexShader("core/screenquad")
                .withFragmentShader(Identifier.fromNamespaceAndPath("inky-client", "core/hand_mask"))
                .withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
                .withColorTargetState(new ColorTargetState(new BlendFunction(
                    BlendFactor.ZERO, BlendFactor.ONE_MINUS_SRC_ALPHA, BlendFactor.ZERO, BlendFactor.ONE_MINUS_SRC_ALPHA)))
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .build());
    }

    /**
     * True while a game screen is open over the world: an inventory, a chest, a menu. The overlay
     * sits above the whole game window, so world visuals and the HUD drawn into it would show on
     * top of that screen; in the normal game the screen covers them. Chat covers nothing, and the
     * client's own screens draw into the overlay themselves.
     */
    public static boolean screenCovers() {
        var screen = Minecraft.getInstance().gui.screen();
        return screen != null && !(screen instanceof net.minecraft.client.gui.screens.ChatScreen)
            && !screen.getClass().getName().startsWith("dev.inky.client.");
    }

    /**
     * Called right after the world and your hand are drawn, while the depth buffer still holds
     * the hand: erases the overlay's world visuals wherever the hand is, or all of them while a
     * screen covers the world.
     */
    public static void afterLevel() {
        if (!frameActive || !worldUsed || target == null || target.getColorTextureView() == null) return;
        if (screenCovers()) {
            RenderSystem.getDevice().createCommandEncoder().clearColorTexture(target.getColorTexture(), CLEAR);
            worldUsed = false;
            return;
        }
        RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        if (main.getDepthTextureView() == null || main.width != target.width || main.height != target.height) return;
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Inky StreamProof hand mask", target.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
            pass.setPipeline(HandMask.PIPELINE);
            RenderSystem.bindDefaultUniforms(pass);
            pass.bindTexture("InSampler", main.getDepthTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(3, 1, 0, 0);
        }
    }

    /** Logs whenever the reason the overlay is shown or hidden changes. */
    private static void state(String s) {
        if (!s.equals(lastState)) {
            lastState = s;
            InkyClient.LOG.info("StreamProof: {}", s);
        }
    }

    private StreamProofOverlay() {}

    public static boolean supported() {
        return System.getProperty("os.name", "").startsWith("Windows");
    }

    /** False once the overlay window has failed, so visuals fall back to the normal frame. */
    public static boolean usable() {
        return supported() && (window == null || !window.failed);
    }

    /**
     * Returns the graphics a client screen or HUD should draw with this frame: the overlay's own
     * extractor while StreamProof is active, otherwise {@code g} unchanged.
     */
    public static GuiGraphicsExtractor redirect(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (!StreamProof.active()) return g;
        Minecraft mc = Minecraft.getInstance();
        if (guiRenderer == null) {
            guiState = new GuiRenderState();
            guiRenderer = new GuiRenderer(guiState, mc.gameRenderer.featureRenderDispatcher(), List.of());
        }
        guiUsed = true;
        return new GuiGraphicsExtractor(mc, guiState, mouseX, mouseY);
    }

    /** The target a GUI renderer should draw into: the overlay for our renderer, else null. */
    public static RenderTarget targetFor(Object renderer) {
        return renderer != null && renderer == guiRenderer ? target : null;
    }

    /** Asks for the next overlay frame to be saved to {@code screenshots/}, for capture checks. */
    public static void requestDump() {
        requestDump("streamproof-overlay");
    }

    /** As {@link #requestDump()}, saved as {@code screenshots/<name>.png}. */
    public static void requestDump(String name) {
        dumpName = name;
        dumpRequested = true;
    }

    private static volatile String dumpName = "streamproof-overlay";

    private static RenderTarget worldTarget() {
        if (!frameActive || target == null) return null; // OutputTarget falls back to the main target
        if (!depthCopied) {
            RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
            if (main.width == target.width && main.height == target.height) target.copyDepthFrom(main);
            depthCopied = true;
        }
        worldUsed = true;
        return target;
    }

    public static void beginFrame() {
        frameActive = false;
        boolean active = StreamProof.active();
        if (active != wasActive) {
            wasActive = active;
            // Stream keeps normal lighting and full chunk meshes; the overlay shows the rest.
            GammaOverride.setSuspended(active);
            Minecraft mc = Minecraft.getInstance();
            if (XRay.INSTANCE != null && XRay.INSTANCE.isEnabled() && mc.levelExtractor != null) mc.levelExtractor.allChanged();
        }
        if (window != null && window.failed) {
            fail();
            return;
        }
        if (!StreamProof.active()) return;

        if (window == null) window = new OverlayWindow();
        Minecraft mc = Minecraft.getInstance();
        var ws = mc.gameRenderer.gameRenderState().windowRenderState;
        int w = Math.max(1, ws.width), h = Math.max(1, ws.height);
        if (target == null) {
            target = new TextureTarget("Inky StreamProof", w, h, true, GpuFormat.RGBA8_UNORM);
        } else if ((target.width != w || target.height != h) && !readPending) {
            target.resize(w, h);
        }
        if (target.getColorTexture() == null || target.getDepthTexture() == null) return;

        RenderSystem.getDevice().createCommandEncoder()
                .clearColorAndDepthTextures(target.getColorTexture(), CLEAR, target.getDepthTexture(), 0.0);
        frameActive = true;
        depthCopied = false;
        worldUsed = false;
    }

    public static void endFrame() {
        if (!frameActive) {
            // Extracted but not renderable this frame (just toggled, or the target is not ready).
            if (guiUsed && guiState != null) guiState.reset();
            guiUsed = false;
            hideWindow();
            return;
        }
        frameActive = false;
        Minecraft mc = Minecraft.getInstance();

        if (guiUsed) {
            RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(target.getDepthTexture(), 0.0);
            guiRenderer.render();
            guiRenderer.endFrame();
        }
        boolean bright = StreamProof.INSTANCE.privateBrightness.get() && GammaOverride.active();
        if (bright) drawBrightenedFrame(mc);
        boolean content = guiUsed || worldUsed || bright;
        guiUsed = false;

        boolean force = dumpRequested;
        boolean visible = mc.getWindow().isFocused() || !StreamProof.INSTANCE.hideUnfocused.get();
        if (!force && (!content || !visible || mc.getWindow().isMinimized())) {
            state("hidden (content=" + content + ", focused=" + mc.getWindow().isFocused()
                    + ", minimized=" + mc.getWindow().isMinimized() + ")");
            hideWindow();
            return;
        }
        state("presenting (gui=" + (guiRenderer != null) + ", world=" + worldUsed + ")");

        long now = System.nanoTime();
        long interval = 1_000_000_000L / Math.max(1, StreamProof.INSTANCE.overlayFps.asInt());
        if (readPending || (!force && now - lastPresentNanos < interval)) return;
        lastPresentNanos = now;
        readback(mc, content && visible);
    }

    private static void drawBrightenedFrame(Minecraft mc) {
        RenderTarget main = mc.gameRenderer.mainRenderTarget();
        if (main.getColorTextureView() == null || target.getColorTextureView() == null) return;
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Inky StreamProof private brightness", target.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
            pass.setPipeline(Brighten.PIPELINE);
            RenderSystem.bindDefaultUniforms(pass);
            pass.bindTexture("InSampler", main.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(3, 1, 0, 0);
        }
    }

    private static void readback(Minecraft mc, boolean present) {
        int w = target.width, h = target.height;
        long bytes = (long) w * h * 4;
        if (readBuffer == null || readBytes != bytes) {
            if (readBuffer != null) readBuffer.close();
            readBuffer = RenderSystem.getDevice().createBuffer(() -> "Inky StreamProof readback",
                    GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, bytes);
            readBytes = bytes;
        }

        int[] px = new int[1], py = new int[1];
        GLFW.glfwGetWindowPos(mc.getWindow().handle(), px, py);
        final int x = px[0], y = py[0];
        final GpuBuffer buffer = readBuffer;
        final OverlayWindow win = window;

        readPending = true;
        try {
            RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(target.getColorTexture(), buffer, 0L, () -> {
                try {
                    if (buffer.isClosed()) return;
                    try (GpuBufferSlice.MappedView view = buffer.map(true, false)) {
                        if (present && win != null && win == window) win.submit(view.data(), w, h, x, y);
                        if (dumpRequested) {
                            dumpRequested = false;
                            dump(view.data(), w, h);
                        }
                    }
                } catch (Throwable t) {
                    InkyClient.LOG.error("StreamProof readback failed", t);
                } finally {
                    readPending = false;
                }
            }, 0);
        } catch (Throwable t) {
            readPending = false;
            throw t;
        }
        if (present) showing = true;
    }

    private static void hideWindow() {
        if (showing && window != null) window.hide();
        showing = false;
    }

    private static void fail() {
        InkyClient.NOTIFICATIONS.push("StreamProof: capture hiding needs Windows 10 2004+", false);
        InkyClient.LOG.warn("StreamProof disabled: the overlay could not be excluded from capture");
        if (StreamProof.INSTANCE != null) StreamProof.INSTANCE.disable();
        shutdown();
    }

    /** Hides and closes the overlay window. GPU resources are kept for a quick re-enable. */
    public static void shutdown() {
        if (window != null) {
            window.hide();
            window.close();
            window = null;
        }
        showing = false;
        frameActive = false;
        if (guiState != null) guiState.reset();
        guiUsed = false;
    }

    /** Debug aid: writes the overlay composited over dark grey, flipped upright. */
    private static void dump(ByteBuffer data, int w, int h) {
        try {
            ByteBuffer le = data.duplicate().order(ByteOrder.LITTLE_ENDIAN);
            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            int nonClear = 0;
            for (int yy = 0; yy < h; yy++) {
                for (int xx = 0; xx < w; xx++) {
                    int v = le.getInt((xx + yy * w) * 4);
                    int r = v & 0xFF, g = (v >>> 8) & 0xFF, b = (v >>> 16) & 0xFF, a = (v >>> 24) & 0xFF;
                    if (a != 0) nonClear++;
                    int bg = 0x30 * (255 - a) / 255;
                    img.setRGB(xx, h - 1 - yy, Math.min(255, r + bg) << 16 | Math.min(255, g + bg) << 8 | Math.min(255, b + bg));
                }
            }
            File out = new File(Minecraft.getInstance().gameDirectory, "screenshots/" + dumpName + ".png");
            out.getParentFile().mkdirs();
            ImageIO.write(img, "png", out);
            InkyClient.LOG.info("[capture] overlay saved to {} ({} visible pixels)", out.getName(), nonClear);
        } catch (Exception e) {
            InkyClient.LOG.error("StreamProof overlay dump failed", e);
        }
    }
}
