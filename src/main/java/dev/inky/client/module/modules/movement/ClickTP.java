package dev.inky.client.module.modules.movement;

import dev.inky.client.InkyClient;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.RenderUtil;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Look at a block and middle click to teleport onto it.
 *
 * <p>What a server accepts (ServerGamePacketListenerImpl.handleMovePlayer):
 * <ul>
 *   <li><b>Speed.</b> Each movement packet received in a tick allows 10 blocks more of movement that
 *       tick, counting at most 5. Like Phase, two packets at your own position go first, then the
 *       move, so each tick can carry about 16 blocks; a longer trip takes a few ticks. Singleplayer
 *       skips this check, so there the whole trip goes out at once.</li>
 *   <li><b>Walls.</b> The server replays each move against the blocks, and sends you back if you
 *       end up somewhere else sideways, but it ignores a difference in height. So the trip goes
 *       straight up to a height where the way across is clear, across through open air, then
 *       straight down onto the target, and never sideways into a block.</li>
 *   <li><b>Falling.</b> Every step is sent as standing on the ground, so no fall builds up.</li>
 * </ul>
 * Anti-cheats that replay your movement (Grim) catch any teleport; AntiCheatAware pauses this
 * module on such servers.
 */
public class ClickTP extends Module {

    public static ClickTP INSTANCE;

    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range",
        "How far you can teleport, in blocks", 64, 8, 256));
    public final BooleanSetting preview = register(new BooleanSetting("Preview", "Box the spot you would land on", true));
    public final ColorSetting color = register(new ColorSetting("Colour", "Preview colour", 0xFF5CC8FF));

    /** Blocks per tick on a server: the 17 that three packets allow, less a margin. */
    private static final double SERVER_STEP = 15.5;
    /** How far above the higher end the route may climb to get over things. */
    private static final int MAX_CLIMB = 48;

    /** The rest of the trip, one position a tick (all at once in singleplayer). */
    private final Deque<Vec3> route = new ArrayDeque<>();
    private int startedTick = -1;

    public ClickTP() {
        super("ClickTP", "Middle click a block to teleport onto it", Category.MOVEMENT);
        INSTANCE = this;
        color.visibleWhen(preview::get);
    }

    @Override
    protected void onDisable() {
        route.clear();
    }

    @Override
    public void onWorldChanged() {
        route.clear();
    }

    public boolean travelling() {
        return !route.isEmpty();
    }

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        // Taken before the game reads the key, so the middle click does not also pick a block.
        boolean clicked = false;
        while (mc.options.keyPickItem.consumeClick()) clicked = true;
        if (!route.isEmpty()) { step(p); return; }
        if (!clicked || mc.gui.screen() != null) return;
        if (p.isPassenger()) { InkyClient.NOTIFICATIONS.push("ClickTP: not while riding", false); return; }

        Vec3 target = target(p);
        if (target == null) { InkyClient.NOTIFICATIONS.push("ClickTP: nowhere to land within " + range.asInt() + " blocks", false); return; }
        List<Vec3> path = plan(p, target);
        if (path == null) { InkyClient.NOTIFICATIONS.push("ClickTP: no clear way there", false); return; }
        route.addAll(split(p.position(), path));
        startedTick = p.tickCount;
        step(p);
    }

    /** Sends this tick's part of the trip. */
    private void step(LocalPlayer p) {
        boolean server = !mc.hasSingleplayerServer();
        if (server) {
            // Each packet raises what the server allows you to move this tick.
            for (int i = 0; i < 2; i++) {
                p.connection.send(new ServerboundMovePlayerPacket.Pos(p.getX(), p.getY(), p.getZ(), true, false));
            }
        }
        do {
            Vec3 next = route.poll();
            p.setPos(next.x, next.y, next.z);
            p.connection.send(new ServerboundMovePlayerPacket.Pos(next.x, next.y, next.z, true, false));
        } while (!server && !route.isEmpty());
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0;
    }

    /** The server put you back: a step was refused, so drop the rest. */
    public void onServerCorrection() {
        if (route.isEmpty() || mc.player == null || mc.player.tickCount - startedTick > 200) return;
        route.clear();
        InkyClient.NOTIFICATIONS.push("ClickTP: the server stopped the teleport", false);
    }

    // -- Where to ----------------------------------------------------------------------------------

    /** The feet position to land on: on top of the block you look at, or else beside the face you look at. */
    private Vec3 target(LocalPlayer p) {
        Vec3 eye = p.getEyePosition();
        Vec3 end = eye.add(p.getViewVector(1f).scale(range.asInt()));
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        if (hit.getType() != HitResult.Type.BLOCK) return null;
        // First choice, whichever face you look at: on top of that block, if there is room to stand.
        // From below you only ever see the side of a ledge, and on top is where you mean to go.
        BlockPos onTop = hit.getBlockPos().above();
        Vec3 top = new Vec3(onTop.getX() + 0.5, onTop.getY(), onTop.getZ() + 0.5);
        if (!mc.level.getBlockState(hit.getBlockPos()).getCollisionShape(mc.level, hit.getBlockPos()).isEmpty() && fits(p, top)) return top;
        if (hit.getDirection() == Direction.UP) return null;
        // Otherwise beside the face you look at, on the ground there.
        BlockPos base = hit.getBlockPos().relative(hit.getDirection());
        // The nearest spot at or just above that with room to stand, looking down to the floor first.
        for (int dy = 0; dy <= 3; dy++) {
            BlockPos feet = base.above(dy);
            BlockPos floor = feet;
            while (floor.getY() > mc.level.getMinY() && feet.getY() - floor.getY() < 4
                && mc.level.getBlockState(floor.below()).getCollisionShape(mc.level, floor.below()).isEmpty()) {
                floor = floor.below();
            }
            // Only somewhere to stand: a spot with nothing under it within reach was accepted before,
            // and dropped you from there.
            if (mc.level.getBlockState(floor.below()).getCollisionShape(mc.level, floor.below()).isEmpty()) continue;
            Vec3 spot = new Vec3(floor.getX() + 0.5, floor.getY(), floor.getZ() + 0.5);
            if (fits(p, spot)) return spot;
        }
        return null;
    }

    private boolean fits(LocalPlayer p, Vec3 feet) {
        return mc.level.noCollision(p, p.getDimensions(p.getPose()).makeBoundingBox(feet));
    }

    /**
     * Up to a height where the way across is clear, across, then down: the corners of the trip.
     * Null when there is no such height within reach.
     */
    private List<Vec3> plan(LocalPlayer p, Vec3 target) {
        Vec3 from = p.position();
        double low = Math.max(from.y, target.y);
        for (int climb = 0; climb <= MAX_CLIMB; climb++) {
            double h = Math.floor(low) + climb;
            if (h > mc.level.getMaxY() - 2) break;
            Vec3 up = new Vec3(from.x, h, from.z), over = new Vec3(target.x, h, target.z);
            if (!fits(p, up) || !fits(p, over) || !clearAcross(p, up, over)) continue;
            List<Vec3> path = new ArrayList<>();
            if (h - from.y > 1e-3) path.add(up);
            path.add(over);
            if (h - target.y > 1e-3) path.add(target);
            return path;
        }
        return null;
    }

    /** True when your body can move straight from a to b at one height without touching a block. */
    private boolean clearAcross(LocalPlayer p, Vec3 a, Vec3 b) {
        AABB box = p.getDimensions(p.getPose()).makeBoundingBox(a);
        Vec3 d = b.subtract(a);
        int steps = (int) Math.ceil(d.length() / 0.25);
        for (int i = 1; i <= steps; i++) {
            if (!mc.level.noCollision(p, box.move(d.scale(i / (double) steps)))) return false;
        }
        return true;
    }

    /** The trip in steps a server accepts: at most one step's length each, along the corners. */
    private List<Vec3> split(Vec3 from, List<Vec3> corners) {
        List<Vec3> out = new ArrayList<>();
        if (mc.hasSingleplayerServer()) return corners; // no speed limit: one move per corner
        Vec3 at = from;
        for (Vec3 corner : corners) {
            Vec3 d = corner.subtract(at);
            int n = Math.max(1, (int) Math.ceil(d.length() / SERVER_STEP));
            for (int i = 1; i <= n; i++) out.add(at.add(d.scale(i / (double) n)));
            at = corner;
        }
        return out;
    }

    // -- Preview -----------------------------------------------------------------------------------

    public void onEvent(RenderWorldEvent event) {
        LocalPlayer p = mc.player;
        if (!preview.get() || p == null || mc.level == null || mc.gui.screen() != null || !route.isEmpty()) return;
        Vec3 spot = target(p);
        if (spot == null) return;
        Vec3 cam = ModuleManager.cameraPos();
        AABB box = p.getDimensions(p.getPose()).makeBoundingBox(spot).move(-cam.x, -cam.y, -cam.z);
        float[] c = RenderUtil.rgba(color.argb(), 1f);
        RenderUtil.box(event.getCollector(), event.getPoseStack(), box, c[0], c[1], c[2], c[3]);
    }

    @Override
    public String getInfo() {
        return range.asInt() + "m";
    }

    /** For the log and tests: where a middle click would land now. */
    public String debugTarget() {
        LocalPlayer p = mc.player;
        Vec3 spot = p == null ? null : target(p);
        return spot == null ? "none" : String.format(Locale.ROOT, "%.1f %.1f %.1f", spot.x, spot.y, spot.z);
    }
}
