package dev.inky.client.module.modules.movement;

import dev.inky.client.InkyClient;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Undo a bad fall.
 *
 * <p>While on, it keeps the last 20 seconds of where you have been. Rewinding walks that path
 * backwards to where you stood before your last big drop (or a set number of seconds ago). It
 * works on a vanilla server because of what the movement check does and does not look at: it
 * never compares your height, so rising back up a drop is accepted, and every sideways step is
 * one you already took, so collisions agree. Steps stay far below the 10 blocks per packet the
 * server allows, packets are marked on the ground so no fall distance builds up on the way, and
 * a small dip every two seconds keeps the floating kick away.
 *
 * <p>Bind the Rewind key in Controls, or type {@code .rewind}.
 */
public class Rewind extends Module {

    public static Rewind INSTANCE;

    public enum Target { LAST_FALL, TIME }

    public final EnumSetting<Target> target = register(new EnumSetting<>("Rewind To",
        "Last Fall: back to where you stood before your last big drop. Time: back to where you stood a set time ago", Target.LAST_FALL));
    public final NumberSetting<Integer> minDrop = register(new NumberSetting<>("Min Drop",
        "How far you have to drop for it to count as a fall, in blocks", 4, 2, 64));
    public final NumberSetting<Integer> seconds = register(new NumberSetting<>("Seconds",
        "How far back to go in Time mode", 5, 1, 20));
    public final NumberSetting<Float> speed = register(new NumberSetting<>("Speed",
        "Blocks per tick on the way back; the server allows up to 10", 1.2f, 0.3f, 3f));
    public final BooleanSetting autoVoid = register(new BooleanSetting("Auto In Void",
        "Rewind by itself when you fall below the bottom of the world", true));

    private static final int MAX_TICKS = 20 * 20;
    private static final double KICK_DIP = 0.05;

    private record Point(Vec3 pos, boolean onGround, int tick) {}

    private final List<Point> trail = new ArrayList<>();
    private List<Vec3> path;
    private int pathIndex, targetIndex, replayTicks, stuckTicks, ticks;
    private Vec3 lastPos;

    /** Rewinds started since launch; read by the server test. */
    public static int debugRewinds;

    public Rewind() {
        super("Rewind", "Undo a bad fall: retraces your path back to where you stood", Category.MOVEMENT);
        INSTANCE = this;
        minDrop.visibleWhen(() -> target.getValue() == Target.LAST_FALL);
        seconds.visibleWhen(() -> target.getValue() == Target.TIME);
    }

    @Override
    protected void onEnable() {
        trail.clear();
        path = null;
    }

    @Override
    protected void onDisable() {
        stop(null);
        trail.clear();
    }

    @Override
    public void onWorldChanged() {
        trail.clear();
        path = null;
    }

    @Override
    public String getInfo() {
        if (replaying()) return "Rewinding";
        return trail.isEmpty() ? null : String.format(Locale.ROOT, "%ds", (ticks - trail.get(0).tick()) / 20);
    }

    public boolean replaying() {
        return path != null;
    }

    /** True while packets should be marked on the ground, so no fall distance builds up during a rewind. */
    public boolean shouldSpoofGround() {
        return isEnabled() && replaying();
    }

    // -- Recording ------------------------------------------------------------------------

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        ticks++;
        if (replaying()) return; // the replay drives movement from modify()

        while (!trail.isEmpty() && ticks - trail.get(0).tick() > MAX_TICKS) trail.remove(0);

        Vec3 pos = p.position();
        boolean record = true;
        if (!trail.isEmpty()) {
            Point last = trail.get(trail.size() - 1);
            double moved = last.pos().distanceTo(pos);
            if (moved > 10) trail.clear();                                      // teleported: the old path means nothing
            else if (moved < 0.05 && last.onGround() == p.onGround()) record = false; // standing still
        }
        if (record) trail.add(new Point(pos, p.onGround(), ticks));

        if (autoVoid.get() && p.getY() < mc.level.getMinY() - 2 && p.getDeltaMovement().y < 0) rewind();
    }

    // -- Starting -------------------------------------------------------------------------

    /** Starts a rewind. Returns false, with a notification saying why, when there is nothing to go back to. */
    public boolean rewind() {
        LocalPlayer p = mc.player;
        if (!isEnabled() || p == null || replaying()) return false;
        if (p.isPassenger() || p.isFallFlying()) {
            note("Rewind: not while riding or gliding");
            return false;
        }
        int index = target.getValue() == Target.LAST_FALL ? lastFallStart() : timeTarget();
        if (index < 0) {
            note(target.getValue() == Target.LAST_FALL
                ? "Rewind: no drop of " + minDrop.asInt() + "+ blocks in the last 20 seconds"
                : "Rewind: nothing recorded that long ago");
            return false;
        }
        List<Vec3> points = new ArrayList<>();
        for (int i = trail.size() - 1; i >= index; i--) points.add(trail.get(i).pos());
        path = points;
        pathIndex = 0;
        targetIndex = index;
        replayTicks = 0;
        stuckTicks = 0;
        lastPos = p.position();
        debugRewinds++;
        note(String.format(Locale.ROOT, "Rewinding %.1f seconds", (ticks - trail.get(index).tick()) / 20.0));
        return true;
    }

    /** The last ground point before an airborne stretch that dropped at least Min Drop blocks. */
    private int lastFallStart() {
        for (int i = trail.size() - 2; i >= 0; i--) {
            Point takeoff = trail.get(i);
            if (!takeoff.onGround() || trail.get(i + 1).onGround()) continue;
            int j = i + 1;
            while (j < trail.size() && !trail.get(j).onGround()) j++;
            double landingY = trail.get(Math.min(j, trail.size() - 1)).pos().y;
            if (takeoff.pos().y - landingY >= minDrop.asInt()) return supportedAtOrBefore(i);
        }
        return -1;
    }

    /**
     * The ground flag lags a tick behind, so the takeoff point is often already past the edge.
     * Steps back to the latest point with something solid under the player.
     */
    private int supportedAtOrBefore(int index) {
        for (int i = index; i >= 0 && trail.get(index).tick() - trail.get(i).tick() <= 100; i--) {
            if (supported(trail.get(i).pos())) return i;
        }
        return index;
    }

    private boolean supported(Vec3 pos) {
        LocalPlayer p = mc.player;
        // A narrow column under the middle of the player, so the spot is not a toe hanging on an edge.
        var box = new net.minecraft.world.phys.AABB(pos.x - 0.1, pos.y - 0.1, pos.z - 0.1, pos.x + 0.1, pos.y + 0.5, pos.z + 0.1);
        return !mc.level.noCollision(p, box);
    }

    private int timeTarget() {
        int cutoff = ticks - seconds.asInt() * 20;
        for (int i = trail.size() - 1; i >= 0; i--) {
            Point point = trail.get(i);
            if (point.tick() <= cutoff && point.onGround() && supported(point.pos())) return i;
        }
        return -1;
    }

    // -- Replaying ------------------------------------------------------------------------

    /** Called from {@code Entity.move} for the local player; returns the replay step, or null when not rewinding. */
    public Vec3 modify(Vec3 delta) {
        LocalPlayer p = mc.player;
        if (!replaying() || p == null) return null;

        if (pathIndex >= path.size()) {
            // Arrived: forget the part of the trail we just walked back along.
            while (trail.size() > targetIndex + 1) trail.remove(trail.size() - 1);
            p.setDeltaMovement(Vec3.ZERO);
            stop("Rewound");
            return Vec3.ZERO;
        }

        replayTicks++;
        Vec3 pos = p.position();
        double budget = speed.asDouble();
        Vec3 step = Vec3.ZERO;
        while (pathIndex < path.size() && budget > 1e-6) {
            Vec3 toTarget = path.get(pathIndex).subtract(pos.add(step));
            double dist = toTarget.length();
            if (dist <= budget) {
                step = step.add(toTarget);
                budget -= dist;
                pathIndex++;
            } else {
                step = step.add(toTarget.scale(budget / dist));
                budget = 0;
            }
        }

        // The server kicks after 80 ticks of floating; a small dip every two seconds resets that.
        if (replayTicks % 40 == 0 && serverSeesAir(p)) step = new Vec3(step.x, Math.min(step.y, -KICK_DIP), step.z);

        if (lastPos != null && pos.distanceTo(lastPos) < 0.01 && step.length() > 0.05) {
            if (++stuckTicks > 20) {
                p.setDeltaMovement(Vec3.ZERO);
                stop("Rewind stopped: the way back is blocked");
                return Vec3.ZERO;
            }
        } else {
            stuckTicks = 0;
        }
        lastPos = pos;

        // Keep the engine's velocity in step, so gravity and drag do not build up during the replay.
        p.setDeltaMovement(step);
        p.fallDistance = 0;
        return step;
    }

    /** What the last rewind did; read by the server test. */
    public static String debugLast = "";

    public String debugState() {
        return String.format(Locale.ROOT, "trail %d, path %s, index %d, stuck %d, last %s",
            trail.size(), path == null ? "none" : path.size() + " to " + path.get(path.size() - 1), pathIndex, stuckTicks, debugLast);
    }

    private void stop(String message) {
        if (message != null) debugLast = message;
        boolean was = replaying();
        path = null;
        if (was && message != null) note(message);
    }

    private static boolean serverSeesAir(LocalPlayer p) {
        return p.level().getBlockStates(p.getBoundingBox().inflate(0.0625).expandTowards(0.0, -0.55, 0.0))
            .allMatch(s -> s.isAir());
    }

    private static void note(String message) {
        InkyClient.NOTIFICATIONS.push(message, false);
    }
}
