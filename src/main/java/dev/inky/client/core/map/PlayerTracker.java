package dev.inky.client.core.map;

import dev.inky.client.core.WaypointManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerSkin;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Every other player the server has shown you this session: where they are now if they are in
 * range, and otherwise where and when you last saw them, with the path they took. The server
 * only sends players within its view distance, so beyond that the last sighting is all there is.
 */
public final class PlayerTracker {

    public static final PlayerTracker INSTANCE = new PlayerTracker();

    /** One trail point: position and when. */
    public record Point(double x, double z, long time) {}

    public static final class Seen {
        public final UUID id;
        public String name;
        public PlayerSkin skin;
        public double x, y, z;
        public float yaw;
        public long lastSeen;
        public boolean visible;
        public String dimension;
        public final ArrayDeque<Point> trail = new ArrayDeque<>();

        Seen(UUID id) {
            this.id = id;
        }
    }

    private static final int TRAIL_POINTS = 240;
    private static final long TRAIL_STEP_MS = 500;

    private final Map<String, Map<UUID, Seen>> byWorld = new HashMap<>();

    private PlayerTracker() {}

    public void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        Map<UUID, Seen> seen = byWorld.computeIfAbsent(WaypointManager.worldKey(), k -> new HashMap<>());
        String dim = WaypointManager.dimension();
        long now = System.currentTimeMillis();
        // A player counts as in range until missing for a moment: the server briefly drops and re-sends
        // players as they move, which would otherwise flicker them between here and last seen.
        for (Seen s : seen.values()) s.visible = now - s.lastSeen < 1500;
        for (Player p : mc.level.players()) {
            if (p == mc.player || p.isSpectator()) continue;
            Seen s = seen.computeIfAbsent(p.getUUID(), Seen::new);
            s.name = p.getName().getString();
            if (p instanceof AbstractClientPlayer cp) s.skin = cp.getSkin();
            if (!dim.equals(s.dimension)) s.trail.clear();
            s.dimension = dim;
            s.x = p.getX();
            s.y = p.getY();
            s.z = p.getZ();
            s.yaw = p.getYRot();
            s.lastSeen = now;
            s.visible = true;
            Point last = s.trail.peekLast();
            if (last == null || (now - last.time() >= TRAIL_STEP_MS
                && (Math.abs(last.x() - s.x) > 0.5 || Math.abs(last.z() - s.z) > 0.5))) {
                s.trail.addLast(new Point(s.x, s.z, now));
                while (s.trail.size() > TRAIL_POINTS) s.trail.removeFirst();
            }
        }
    }

    /** Players seen in the current world and dimension within the given number of minutes. */
    public List<Seen> recent(long maxAgeMinutes) {
        List<Seen> out = new ArrayList<>();
        Map<UUID, Seen> seen = byWorld.get(WaypointManager.worldKey());
        if (seen == null) return out;
        String dim = WaypointManager.dimension();
        long cutoff = System.currentTimeMillis() - maxAgeMinutes * 60_000L;
        for (Seen s : seen.values()) {
            if (dim.equals(s.dimension) && (s.visible || s.lastSeen >= cutoff)) out.add(s);
        }
        return out;
    }

    /** "12s", "4m", "2h": how long ago a time was. */
    public static String ago(long time) {
        long s = Math.max(0, (System.currentTimeMillis() - time) / 1000);
        if (s < 60) return s + "s";
        if (s < 3600) return (s / 60) + "m";
        return (s / 3600) + "h";
    }
}
