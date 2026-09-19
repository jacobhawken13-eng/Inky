package dev.inky.client.core.predict;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Watches how every living entity near you moves, tick by tick, and predicts where it will be.
 *
 * <p>The client's velocity for other entities is not what they are doing (it is often zero; the
 * server only sends positions), so the velocity is read from the positions seen over the last
 * ticks instead. Ticked once per client tick, before the modules, so they predict from fresh data.
 */
public final class MotionTracker {

    public static final MotionTracker INSTANCE = new MotionTracker();

    private static final int HISTORY = 12;
    private static final double RANGE = 160;

    private record Sample(Vec3 pos, boolean onGround, long tick) {}

    private static final class History {
        final ArrayDeque<Sample> samples = new ArrayDeque<>();
        long lastLanding = Long.MIN_VALUE;
        /** Jumps taken within two ticks of landing, in a row. */
        int quickJumps;
        boolean awaitingJump;
    }

    private final Int2ObjectOpenHashMap<History> histories = new Int2ObjectOpenHashMap<>();
    private long tick;

    private MotionTracker() {}

    public void tick(Minecraft mc) {
        tick++;
        if (mc.level == null || mc.player == null) {
            histories.clear();
            return;
        }
        double rangeSq = RANGE * RANGE;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity) || e == mc.player || !e.isAlive()) continue;
            if (e.distanceToSqr(mc.player) > rangeSq) continue;
            History h = histories.computeIfAbsent(e.getId(), k -> new History());
            Sample prev = h.samples.peekLast();
            Sample now = new Sample(e.position(), e.onGround(), tick);
            if (prev != null && prev.tick() != tick - 1) h.samples.clear(); // a gap: start over
            if (prev != null && prev.tick() == tick - 1) readJumps(h, prev, now);
            h.samples.addLast(now);
            while (h.samples.size() > HISTORY) h.samples.removeFirst();
        }
        histories.int2ObjectEntrySet().removeIf(en -> {
            Sample last = en.getValue().samples.peekLast();
            return last == null || tick - last.tick() > 40;
        });
    }

    /** Counts jumps that come right after landing: two in a row and it is bunny hopping. */
    private void readJumps(History h, Sample prev, Sample now) {
        if (!prev.onGround() && now.onGround()) {
            h.lastLanding = tick;
            h.awaitingJump = true;
        }
        boolean jumped = prev.onGround() && !now.onGround() && now.pos().y - prev.pos().y > 0.2;
        if (jumped) {
            h.quickJumps = tick - h.lastLanding <= 2 ? h.quickJumps + 1 : 0;
            h.awaitingJump = false;
        } else if (h.awaitingJump && tick - h.lastLanding > 3) {
            h.quickJumps = 0; // landed and stayed down
            h.awaitingJump = false;
        }
    }

    /** The entity's state now, with its velocity read from where it has been. */
    public Motion.State state(Entity e) {
        History h = histories.get(e.getId());
        AABB box = e.getBoundingBox();
        if (h == null || h.samples.size() < 2) return new Motion.State(box, 0, 0, 0, e.onGround());
        Sample[] s = h.samples.toArray(new Sample[0]);
        int n = s.length;
        Vec3 last = s[n - 1].pos().subtract(s[n - 2].pos());
        // Horizontal speed over two ticks where there are three samples, to smooth the jitter of
        // positions arriving from the server; vertical over the last tick, as it changes fast.
        Vec3 horiz = n >= 3 ? s[n - 1].pos().subtract(s[n - 3].pos()).scale(0.5) : last;
        return new Motion.State(box, horiz.x, last.y, horiz.z, e.onGround());
    }

    /** What the entity is doing, from its history. */
    public Motion.Profile profile(Entity e) {
        boolean linear = e instanceof LivingEntity l && (l.isFallFlying() || l.isInWater() || l.isInLava()
            || (e instanceof Player p && p.getAbilities().flying));
        History h = histories.get(e.getId());
        if (h == null || h.samples.size() < 4) return new Motion.Profile(0, false, linear);
        List<double[]> vel = new ArrayList<>();
        Iterator<Sample> it = h.samples.iterator();
        Sample prev = it.next();
        while (it.hasNext()) {
            Sample cur = it.next();
            vel.add(new double[]{ cur.pos().x - prev.pos().x, cur.pos().z - prev.pos().z });
            prev = cur;
        }
        return new Motion.Profile(Motion.turnRate(vel), h.quickJumps >= 2, linear);
    }

    /** The world as the entity collides with it. */
    public static Motion.Collider collider(Entity e) {
        return (box, move) -> Entity.collideBoundingBox(e, move, box, e.level(), List.of());
    }

    /** The entity's box {@code ticks} ticks from now. */
    public AABB predictBox(Entity e, int ticks) {
        if (ticks <= 0) return e.getBoundingBox();
        List<Motion.State> path = Motion.simulate(state(e), profile(e), collider(e), ticks);
        return path.get(path.size() - 1).box();
    }

    /** The feet position for each of the next {@code ticks} ticks. */
    public List<Vec3> predictPath(Entity e, int ticks) {
        List<Vec3> out = new ArrayList<>();
        for (Motion.State s : Motion.simulate(state(e), profile(e), collider(e), ticks)) out.add(s.feet());
        return out;
    }

    /** True once enough of the entity's movement has been seen to predict it. */
    public boolean tracked(Entity e) {
        History h = histories.get(e.getId());
        return h != null && h.samples.size() >= 3;
    }
}
