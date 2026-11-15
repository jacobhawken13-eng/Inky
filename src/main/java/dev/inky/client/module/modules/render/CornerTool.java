package dev.inky.client.module.modules.render;

import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.schematic.WorldSaver;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.util.RenderUtil;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Picks the corners of a schematic save with ghost blocks, which only you can see.
 *
 * <p>Right click puts a ghost block where a block would go: against a real block, against another
 * ghost block, or in the open air at the Air Distance (scroll to change it). Nothing is sent to the
 * server, so it works where you cannot build, such as a server's spawn. Left click on a ghost block,
 * or on a real one, makes it the next corner: first corner 1, then corner 2, and so on in turn.
 * Middle click takes a ghost block away.
 *
 * <p>It aims from the camera, so with Freecam on you fly the camera to a corner and click there,
 * without your player moving.
 */
public class CornerTool extends Module {

    public static CornerTool INSTANCE;

    public final NumberSetting<Integer> airDistance = register(new NumberSetting<>("Air Distance",
        "How far away a ghost block goes when nothing is in the way, and how far it looks for blocks; scroll to change it", 8, 2, 96));
    public final NumberSetting<Integer> maxGhosts = register(new NumberSetting<>("Max Ghost Blocks",
        "The oldest ghost blocks go past this many", 512, 16, 4096));

    /** Ghost blocks, oldest first. */
    private final LongLinkedOpenHashSet ghosts = new LongLinkedOpenHashSet();
    private int nextCorner = 1;

    public CornerTool() {
        super("CornerTool", "Place ghost blocks only you see and click them to pick the corners of a schematic to save; works in Freecam", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    protected void onEnable() {
        nextCorner = WorldSaver.corner1() != null && WorldSaver.corner2() == null ? 2 : 1;
        if (Hologram.INSTANCE != null) Hologram.INSTANCE.showSelection();
    }

    @Override public void onWorldChanged() { ghosts.clear(); }

    public void clearGhosts() { ghosts.clear(); }

    public int ghostCount() { return ghosts.size(); }

    public boolean isGhost(BlockPos pos) { return ghosts.contains(pos.asLong()); }

    /** True while the mouse is the tool's: no screen open and the tool on. */
    public boolean active() {
        return isEnabled() && mc.player != null && mc.level != null && mc.gui.screen() == null;
    }

    // -- Aiming ---------------------------------------------------------------------------------

    /** What the camera looks at: the ghost or real block hit, and the empty spot in front of it. */
    public record Aim(BlockPos hit, boolean hitGhost, BlockPos place) {}

    /** Where the view comes from and goes: the camera's, so Freecam aims from where it flies. */
    private Vec3 eye() {
        Vec3 cam = ModuleManager.cameraPos();
        return cam == null || cam.equals(Vec3.ZERO) ? mc.player.getEyePosition() : cam;
    }

    private Vec3 look() {
        Vec3 cam = ModuleManager.cameraPos();
        if (cam == null || cam.equals(Vec3.ZERO)) return mc.player.getViewVector(1f);
        return RenderUtil.viewVector(ModuleManager.cameraYaw(), ModuleManager.cameraPitch());
    }

    /**
     * Walks the view ray block by block. The first ghost block, or real block with a shape, is the
     * hit and the empty block before it is where a new ghost goes. With nothing within the Air
     * Distance, the block at that distance is used, so ghosts can go in open air. Blocks the camera
     * starts inside (Freecam through a wall) are passed through.
     */
    public Aim aim() {
        Vec3 from = eye(), dir = look();
        double max = airDistance.asDouble();
        int x = Mth.floor(from.x), y = Mth.floor(from.y), z = Mth.floor(from.z);
        int sx = dir.x > 0 ? 1 : -1, sy = dir.y > 0 ? 1 : -1, sz = dir.z > 0 ? 1 : -1;
        double tdx = dir.x == 0 ? Double.MAX_VALUE : Math.abs(1 / dir.x);
        double tdy = dir.y == 0 ? Double.MAX_VALUE : Math.abs(1 / dir.y);
        double tdz = dir.z == 0 ? Double.MAX_VALUE : Math.abs(1 / dir.z);
        double tx = dir.x == 0 ? Double.MAX_VALUE : ((sx > 0 ? x + 1 - from.x : from.x - x) * tdx);
        double ty = dir.y == 0 ? Double.MAX_VALUE : ((sy > 0 ? y + 1 - from.y : from.y - y) * tdy);
        double tz = dir.z == 0 ? Double.MAX_VALUE : ((sz > 0 ? z + 1 - from.z : from.z - z) * tdz);
        BlockPos prev = null;
        boolean inside = true; // still in the blocks the camera started in
        double t = 0;
        while (t <= max) {
            BlockPos cell = new BlockPos(x, y, z);
            boolean ghost = ghosts.contains(cell.asLong());
            boolean solid = !ghost && mc.level.isLoaded(cell) && !mc.level.getBlockState(cell).getShape(mc.level, cell).isEmpty();
            if (ghost || solid) {
                if (!inside || ghost) return new Aim(cell, ghost, prev);
            } else {
                inside = false;
                prev = cell;
            }
            if (tx < ty && tx < tz) { t = tx; tx += tdx; x += sx; }
            else if (ty < tz)       { t = ty; ty += tdy; y += sy; }
            else                    { t = tz; tz += tdz; z += sz; }
        }
        return new Aim(null, false, BlockPos.containing(from.add(dir.scale(max))));
    }

    // -- Clicks (from MinecraftUseItemMixin) ----------------------------------------------------

    /** Right click: a ghost block where the aim says. Always taken, so nothing is placed for real. */
    public boolean onUse() {
        if (!active()) return false;
        Aim aim = aim();
        BlockPos at = aim.place();
        if (at != null && !new AABB(at).intersects(mc.player.getBoundingBox()) && ghosts.add(at.asLong())) {
            while (ghosts.size() > maxGhosts.asInt()) ghosts.removeFirstLong();
        }
        return true;
    }

    /** Left click: the ghost or real block aimed at becomes the next corner. Never breaks anything. */
    public boolean onAttack() {
        if (!active()) return false;
        Aim aim = aim();
        BlockPos at = aim.hit() != null ? aim.hit() : aim.place();
        if (at == null) return true;
        WorldSaver.setCorner(nextCorner, at);
        if (Hologram.INSTANCE != null) Hologram.INSTANCE.showSelection();
        nextCorner = nextCorner == 1 ? 2 : 1;
        return true;
    }

    /** Middle click: takes the aimed ghost block away. */
    private void onPick() {
        Aim aim = aim();
        if (aim.hitGhost()) ghosts.remove(aim.hit().asLong());
    }

    /** True while scrolling should change the Air Distance. */
    public boolean capturesScroll() { return active(); }

    public void onScroll(double amount) {
        if (amount == 0) return;
        int d = airDistance.asInt() + (amount > 0 ? 1 : -1) * (airDistance.asInt() >= 24 ? 4 : 1);
        airDistance.setValue(Math.max(2, Math.min(96, d)));
    }

    public void onEvent(TickEvent event) {
        if (!active()) return;
        // Taken before the game reads it, so the middle click does not pick a block.
        boolean picked = false;
        while (mc.options.keyPickItem.consumeClick()) picked = true;
        if (picked) onPick();
    }

    // -- Drawing --------------------------------------------------------------------------------

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;
        Vec3 cam = ModuleManager.cameraPos();
        BlockPos c1 = WorldSaver.corner1(), c2 = WorldSaver.corner2();
        List<AABB> plain = new ArrayList<>();
        var it = ghosts.iterator();
        while (it.hasNext()) {
            BlockPos p = BlockPos.of(it.nextLong());
            if (p.equals(c1) || p.equals(c2) || p.distToCenterSqr(cam) > 160 * 160) continue;
            plain.add(new AABB(p).move(-cam.x, -cam.y, -cam.z));
        }
        if (!plain.isEmpty()) {
            RenderUtil.submitFilled(event.getCollector(), event.getPoseStack(), false,
                (pose, buf) -> { for (AABB b : plain) RenderUtil.faces(pose, buf, b, 0.55f, 0.85f, 1f, 0.22f); });
            RenderUtil.submitLines(event.getCollector(), event.getPoseStack(), false,
                (pose, buf) -> { for (AABB b : plain) RenderUtil.edges(pose, buf, b, 0.55f, 0.85f, 1f, 0.9f); });
        }
        // The corners, filled so they stand out, and seen through walls.
        corner(event, cam, c1, 1f, 0.35f, 0.35f);
        corner(event, cam, c2, 0.35f, 0.55f, 1f);
        if (!active()) return;
        Aim aim = aim();
        if (aim.hit() != null) {
            AABB hit = new AABB(aim.hit()).inflate(0.01).move(-cam.x, -cam.y, -cam.z);
            float[] c = nextCorner == 1 ? new float[] {1f, 0.35f, 0.35f} : new float[] {0.35f, 0.55f, 1f};
            RenderUtil.submitLines(event.getCollector(), event.getPoseStack(), true,
                (pose, buf) -> RenderUtil.edges(pose, buf, hit, c[0], c[1], c[2], 0.9f));
        }
        if (aim.place() != null) {
            AABB preview = new AABB(aim.place()).deflate(0.03).move(-cam.x, -cam.y, -cam.z);
            RenderUtil.submitLines(event.getCollector(), event.getPoseStack(), true,
                (pose, buf) -> RenderUtil.corners(pose, buf, preview, 1f, 1f, 1f, 0.85f));
        }
    }

    private static void corner(RenderWorldEvent event, Vec3 cam, BlockPos pos, float r, float g, float b) {
        if (pos == null) return;
        AABB box = new AABB(pos).inflate(0.004).move(-cam.x, -cam.y, -cam.z);
        RenderUtil.submitFilled(event.getCollector(), event.getPoseStack(), true,
            (pose, buf) -> RenderUtil.faces(pose, buf, box, r, g, b, 0.35f));
        RenderUtil.submitLines(event.getCollector(), event.getPoseStack(), true,
            (pose, buf) -> RenderUtil.edges(pose, buf, box, r, g, b, 1f));
    }

    /** What the buttons do, along the bottom of the screen while the tool is on. */
    public void renderHint(GuiGraphicsExtractor g) {
        if (!active()) return;
        Font font = mc.font;
        String line1 = "Right: ghost  ·  Left: corner " + nextCorner + "  ·  Middle: remove";
        String line2 = "Scroll: distance " + airDistance.asInt() + (WorldSaver.hasSelection() ? "  ·  box " + WorldSaver.sizeText() : "");
        int w = Math.max(Draw.width(font, line1), Draw.width(font, line2)) + 16;
        int x = (mc.getWindow().getGuiScaledWidth() - w) / 2, y = mc.getWindow().getGuiScaledHeight() / 2 + 24;
        Draw.round(g, x, y, w, 28, 5, 0xC0121218);
        Draw.str(g, font, line1, x + 8, y + 5, Palette.TEXT_HI);
        Draw.str(g, font, line2, x + 8, y + 16, Palette.TEXT_LO);
    }

    @Override
    public String getInfo() {
        return WorldSaver.hasSelection() ? WorldSaver.sizeText() : null;
    }

    /** Forgets the ghost blocks and starts again from corner 1. */
    public void reset() {
        ghosts.clear();
        nextCorner = 1;
    }
}
