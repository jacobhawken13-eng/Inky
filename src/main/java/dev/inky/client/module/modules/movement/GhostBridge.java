package dev.inky.client.module.modules.movement;

import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.RenderUtil;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Walk on blocks that only exist on your screen.
 *
 * <p>Ghost blocks are solid for the local player's collisions only (a mixin on
 * {@code BlockStateBase.getCollisionShape}), so you really stand on them and walk normally. The
 * server never sees them. It accepts the movement anyway because of a bug in its "moved wrongly"
 * test: the vertical part reads {@code if (yDist > -0.5 || yDist < 0.5) yDist = 0}, which is
 * always true, so your height is never compared. Sideways movement is still checked, and passes,
 * because you really are walking.
 *
 * <p>What the server does notice is floating: after 80 ticks with no real block within 0.55
 * below you and no descent, it kicks you. Anti Kick drops you 0.05 blocks through the bridge
 * for one tick and puts you back the next, which resets that counter.
 *
 * <p>Works on plain servers. Anti-cheat plugins simulate gravity and flag it like any flight.
 */
public class GhostBridge extends Module {

    public static GhostBridge INSTANCE;

    public enum Extend { OFF, ON_BRIDGE, ALWAYS }
    public enum DrawWith { EMPTY_HAND, SNEAKING, OFF }

    public final EnumSetting<Extend> extend = register(new EnumSetting<>("Auto Extend",
        "On Bridge: keep a ghost path going under you as you walk. Always: walking off any edge keeps your height (jump off to drop)",
        Extend.ON_BRIDGE));
    public final EnumSetting<DrawWith> drawWith = register(new EnumSetting<>("Draw With",
        "Right-click adds a ghost block, left-click erases one; with an empty hand or while sneaking", DrawWith.EMPTY_HAND));
    public final NumberSetting<Float> reach = register(new NumberSetting<>("Draw Reach",
        "How far away you can draw; in open air the block goes at this distance", 4.5f, 1f, 8f));
    public final BooleanSetting antiKick = register(new BooleanSetting("Anti Kick",
        "Dip through the bridge for a tick now and then so the server does not kick you for floating", true));
    public final NumberSetting<Integer> antiKickInterval = register(new NumberSetting<>("Anti Kick Interval",
        "Ticks between dips; the server kicks after 80 ticks of floating", 40, 10, 75));
    public final NumberSetting<Integer> maxBlocks = register(new NumberSetting<>("Max Blocks",
        "Oldest ghost blocks are forgotten past this many", 1024, 16, 8192));
    public final BooleanSetting clearOnDisable = register(new BooleanSetting("Clear On Disable",
        "Forget every ghost block when the module turns off", false));
    public final ColorSetting color = register(new ColorSetting("Colour", "Ghost block colour", 0xFF7FD4FF));

    private static final double DIP = 0.05;   // over the server's 1/32-block descent threshold

    /** Ghost positions as {@link BlockPos#asLong}; insertion order kept for Max Blocks. */
    private final LongOpenHashSet ghosts = new LongOpenHashSet();
    private final ArrayList<Long> order = new ArrayList<>();

    /** While true, ghost blocks have no collision (during an anti-kick dip). */
    private boolean suppressed;
    private int floatTicks;
    private double lastY = Double.NaN;
    /** 0 = none, 1 = dipped this tick (restore next move), 2 = restored (collisions back next move). */
    private int dipPhase;

    public GhostBridge() {
        super("GhostBridge", "Walk on client-side blocks in the air that only you can see", Category.MOVEMENT);
        INSTANCE = this;
        reach.visibleWhen(() -> drawWith.getValue() != DrawWith.OFF);
        antiKickInterval.visibleWhen(antiKick::get);
    }

    @Override
    protected void onEnable() {
        floatTicks = 0;
        lastY = Double.NaN;
        dipPhase = 0;
        suppressed = false;
    }

    @Override
    protected void onDisable() {
        suppressed = false;
        dipPhase = 0;
        if (clearOnDisable.get()) clear();
    }

    @Override
    public void onWorldChanged() {
        clear();
    }

    public void clear() {
        ghosts.clear();
        order.clear();
    }

    public int count() { return ghosts.size(); }

    // -- Collision (called from the block-state mixin, a very hot path) -------------------------

    /** Cheap gate checked before anything else in the collision mixin. */
    public boolean collisionActive() {
        return isEnabled() && !suppressed && !ghosts.isEmpty();
    }

    public boolean isGhost(BlockPos pos) {
        return ghosts.contains(pos.asLong());
    }

    public boolean add(BlockPos pos) {
        if (mc.level == null) return false;
        if (!mc.level.getBlockState(pos).getCollisionShape(mc.level, pos).isEmpty()) return false; // already solid
        long key = pos.asLong();
        if (!ghosts.add(key)) return false;
        order.add(key);
        while (order.size() > maxBlocks.asInt()) ghosts.remove((long) order.remove(0));
        return true;
    }

    public boolean remove(BlockPos pos) {
        long key = pos.asLong();
        if (!ghosts.remove(key)) return false;
        order.remove(Long.valueOf(key));
        return true;
    }

    // -- Tick: auto extend ----------------------------------------------------------------------

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        if (dipPhase != 0 && (p.isPassenger() || p.isFallFlying())) { dipPhase = 0; suppressed = false; }
        if (extend.getValue() == Extend.OFF || suppressed) return;
        if (!p.onGround() || p.isShiftKeyDown() || p.isPassenger() || p.isFallFlying() || p.getAbilities().flying
                || p.isInWater() || p.isInLava()) return;
        double feet = p.getY();
        if (feet - Math.floor(feet) > 1e-3) return; // only from the top of a full block
        int y = Mth.floor(feet) - 1;
        AABB box = p.getBoundingBox().deflate(1e-3, 0, 1e-3);

        if (extend.getValue() == Extend.ON_BRIDGE && !standsOnGhost(box, y)) return;

        // Cover where you are and where you will be over the next few ticks.
        Vec3 v = p.getDeltaMovement();
        AABB ahead = box.expandTowards(v.x * 4, 0, v.z * 4);
        for (int x = Mth.floor(ahead.minX); x <= Mth.floor(ahead.maxX); x++) {
            for (int z = Mth.floor(ahead.minZ); z <= Mth.floor(ahead.maxZ); z++) {
                add(new BlockPos(x, y, z));
            }
        }
    }

    private boolean standsOnGhost(AABB box, int y) {
        for (int x = Mth.floor(box.minX); x <= Mth.floor(box.maxX); x++) {
            for (int z = Mth.floor(box.minZ); z <= Mth.floor(box.maxZ); z++) {
                if (ghosts.contains(BlockPos.asLong(x, y, z))) return true;
            }
        }
        return false;
    }

    // -- Movement: anti kick --------------------------------------------------------------------

    /** Same test the server uses to decide you might be floating: nothing but air around and just below you. */
    private boolean serverSeesAir(LocalPlayer p) {
        return p.level().getBlockStates(p.getBoundingBox().inflate(0.0625).expandTowards(0.0, -0.55, 0.0))
            .allMatch(s -> s.isAir());
    }

    /** Called from {@code Entity.move} for the local player; returns a replacement movement or null. */
    public Vec3 modify(Vec3 delta) {
        LocalPlayer p = mc.player;
        if (!isEnabled() || p == null || p.isPassenger() || p.isFallFlying() || p.getAbilities().flying) {
            floatTicks = 0;
            lastY = Double.NaN;
            return null;
        }
        // What the server compares is how far you really moved. The requested delta is no use:
        // on the ground it always carries a tick of gravity that the collision then cancels.
        double moved = Double.isNaN(lastY) ? 0 : p.getY() - lastY;
        lastY = p.getY();
        switch (dipPhase) {
            case 1 -> {
                dipPhase = 2;
                p.setDeltaMovement(delta.x, 0, delta.z);
                return new Vec3(delta.x, DIP, delta.z);
            }
            case 2 -> {
                dipPhase = 0;
                suppressed = false;
            }
            default -> { }
        }
        if (!antiKick.get() || ghosts.isEmpty()) return null;

        if (moved < -0.03125 || !serverSeesAir(p)) {
            floatTicks = 0;
            return null;
        }
        if (++floatTicks >= antiKickInterval.asInt() && p.onGround()) {
            // Let the player sink through the ghost block for one move, then give the height back.
            floatTicks = 0;
            suppressed = true;
            dipPhase = 1;
            p.setDeltaMovement(delta.x, 0, delta.z);
            debugDips++;
            return new Vec3(delta.x, -DIP, delta.z);
        }
        return null;
    }

    /** Anti-kick dips since launch; read by the server test. */
    public static int debugDips;

    // -- Drawing --------------------------------------------------------------------------------

    private boolean drawing() {
        LocalPlayer p = mc.player;
        if (!isEnabled() || p == null || mc.gui.screen() != null) return false;
        return switch (drawWith.getValue()) {
            case EMPTY_HAND -> p.getMainHandItem().isEmpty();
            case SNEAKING -> p.isShiftKeyDown();
            case OFF -> false;
        };
    }

    /** Result of walking the view ray through the block grid. */
    private record Aim(BlockPos hit, boolean hitGhost, BlockPos place) {}

    /**
     * Steps cell by cell along the view ray (Amanatides-Woo). Stops at the first ghost or solid
     * block; the cell before it is where a new ghost block goes. With nothing in reach, the
     * cell at full reach is used, so you can draw in open air.
     */
    private Aim aim() {
        LocalPlayer p = mc.player;
        Vec3 from = p.getEyePosition();
        Vec3 dir = p.getViewVector(1f);
        double max = reach.asDouble();
        int x = Mth.floor(from.x), y = Mth.floor(from.y), z = Mth.floor(from.z);
        int sx = dir.x > 0 ? 1 : -1, sy = dir.y > 0 ? 1 : -1, sz = dir.z > 0 ? 1 : -1;
        double tdx = dir.x == 0 ? Double.MAX_VALUE : Math.abs(1 / dir.x);
        double tdy = dir.y == 0 ? Double.MAX_VALUE : Math.abs(1 / dir.y);
        double tdz = dir.z == 0 ? Double.MAX_VALUE : Math.abs(1 / dir.z);
        double tx = dir.x == 0 ? Double.MAX_VALUE : ((sx > 0 ? x + 1 - from.x : from.x - x) * tdx);
        double ty = dir.y == 0 ? Double.MAX_VALUE : ((sy > 0 ? y + 1 - from.y : from.y - y) * tdy);
        double tz = dir.z == 0 ? Double.MAX_VALUE : ((sz > 0 ? z + 1 - from.z : from.z - z) * tdz);
        BlockPos prev = null;
        double t = 0;
        while (t <= max) {
            BlockPos cell = new BlockPos(x, y, z);
            if (ghosts.contains(cell.asLong())) return new Aim(cell, true, prev);
            if (!mc.level.getBlockState(cell).getCollisionShape(mc.level, cell).isEmpty()) return new Aim(cell, false, prev);
            prev = cell;
            if (tx < ty && tx < tz) { t = tx; tx += tdx; x += sx; }
            else if (ty < tz)       { t = ty; ty += tdy; y += sy; }
            else                    { t = tz; tz += tdz; z += sz; }
        }
        return new Aim(null, false, BlockPos.containing(from.add(dir.scale(max))));
    }

    /** Right-click. Returns true when the click was used to draw, so the normal use is cancelled. */
    public boolean onUse() {
        if (!drawing()) return false;
        Aim aim = aim();
        if (aim.place() == null || !canPlaceAt(aim.place())) return true;
        if (add(aim.place())) mc.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        return true;
    }

    /** Left-click. Returns true when a ghost block was erased, so the normal attack is cancelled. */
    public boolean onAttack() {
        if (!drawing()) return false;
        Aim aim = aim();
        if (aim.hit() == null || !aim.hitGhost()) return false; // real blocks and entities: attack as usual
        remove(aim.hit());
        mc.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        return true;
    }

    /** Never put a ghost block where it would trap you. */
    private boolean canPlaceAt(BlockPos pos) {
        return !new AABB(pos).intersects(mc.player.getBoundingBox());
    }

    // -- Rendering ------------------------------------------------------------------------------

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;
        Vec3 cam = ModuleManager.cameraPos();
        List<AABB> boxes = new ArrayList<>();
        double range2 = 96 * 96;
        var it = ghosts.iterator();
        while (it.hasNext()) {
            BlockPos pos = BlockPos.of(it.nextLong());
            if (pos.distToCenterSqr(cam) > range2) continue;
            boxes.add(new AABB(pos).move(-cam.x, -cam.y, -cam.z));
        }
        float[] c = RenderUtil.rgba(color.argb(), 1f);
        if (!boxes.isEmpty()) {
            RenderUtil.submitFilled(event.getCollector(), event.getPoseStack(), false,
                (pose, buf) -> { for (AABB b : boxes) RenderUtil.faces(pose, buf, b, c[0], c[1], c[2], c[3] * 0.25f); });
            RenderUtil.submitLines(event.getCollector(), event.getPoseStack(), false,
                (pose, buf) -> { for (AABB b : boxes) RenderUtil.edges(pose, buf, b, c[0], c[1], c[2], c[3]); });
        }
        if (drawing()) {
            Aim aim = aim();
            if (aim.place() != null && canPlaceAt(aim.place())) {
                AABB preview = new AABB(aim.place()).deflate(0.02).move(-cam.x, -cam.y, -cam.z);
                RenderUtil.submitLines(event.getCollector(), event.getPoseStack(), true,
                    (pose, buf) -> RenderUtil.corners(pose, buf, preview, c[0], c[1], c[2], c[3] * 0.8f));
            }
        }
    }

    @Override
    public String getInfo() {
        return ghosts.isEmpty() ? null : String.valueOf(ghosts.size());
    }
}
