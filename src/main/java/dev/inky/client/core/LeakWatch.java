package dev.inky.client.core;

import dev.inky.client.InkyClient;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Listens, for a few minutes, for anything the server tells you about places it otherwise hides
 * ({@code .probe watch}). Nothing is sent: it only notes packets as they arrive.
 *
 * <p>Some servers (Donut SMP measured with {@link DepthProbe}) fill everything deep with plain rock
 * and send the real blocks, light and mobs only within a chunk of you. Such a plugin rewrites chunk
 * packets; the question is which other packets it forgets. Each one below can carry a position deep
 * underground and outside your bubble:
 * <ul>
 *   <li><b>Block updates</b>: someone mining or building there changes real blocks.</li>
 *   <li><b>Light updates</b>: sent apart from chunks when a torch is placed or lava flows, but only
 *       for chunks on the edge of your view distance ({@code ChunkHolder.broadcastChanges}); closer
 *       in, the client works light out from block updates itself.</li>
 *   <li><b>Block entity data</b>: a sign written, a spawner's mob, a beacon's level.</li>
 *   <li><b>Block and level events, sounds, explosions, particles</b>: chests, pistons, anvils, TNT.</li>
 *   <li><b>Entities</b> of any kind added there, and <b>orphan packets</b>: position syncs (absolute
 *       coordinates, every 3 seconds), teleports and data for entities you were never sent.
 *       Vanilla drops those silently ({@code ClientPacketListener.handleEntityPositionSync}).</li>
 *   <li><b>Players appearing or vanishing</b> well inside the range players are normally sent in:
 *       a teleport arrival (a /home, so a base) or someone going underground (an entrance).</li>
 * </ul>
 * At the end it writes a report with counts, hot spots and samples, and says in chat what leaked.
 */
public final class LeakWatch {

    public enum Kind {
        BLOCK("block updates"), LIGHT("light updates"), BLOCK_ENTITY("block entity data"), BLOCK_EVENT("block events"),
        LEVEL_EVENT("level events"), SOUND("sounds"), EXPLOSION("explosions"), PARTICLE("particles"),
        ENTITY("entities added"), ORPHAN("packets for unknown entities");
        final String label;
        Kind(String label) { this.label = label; }
    }

    /** One note: what, where, how far (blocks, horizontal) and what exactly. */
    record Note(Kind kind, int x, int y, int z, int dist, String what, long time) {}

    /** Deeper than this is where Donut fills in rock (it varied from about Y 31 to 48). */
    static int deepY = 32;
    private static final int SAMPLES = 60;

    private static boolean on;
    private static long until, started;
    private static final Map<Kind, Integer> deep = new EnumMap<>(Kind.class), any = new EnumMap<>(Kind.class);
    private static final Map<Kind, List<Note>> samples = new EnumMap<>(Kind.class);
    private static final List<Note> all = new ArrayList<>();
    /** Players added and removed, with their distance: the far ones mark the range, the near ones teleports or hiding. */
    private static final List<Note> playerAdds = new ArrayList<>(), playerRemoves = new ArrayList<>();

    private LeakWatch() {}

    public static boolean active() { return on; }

    /** For the self-test: hidden notes of one kind so far. */
    public static int hiddenCount(Kind k) { return deep.getOrDefault(k, 0); }

    public static void start(int minutes, int belowY) {
        deep.clear(); any.clear(); samples.clear(); all.clear(); playerAdds.clear(); playerRemoves.clear();
        deepY = belowY;
        started = System.currentTimeMillis();
        until = started + minutes * 60_000L;
        on = true;
        msg("&bLeak watch &7on for &f" + minutes + " min&7: noting anything sent about places below Y " + belowY
            + " more than a chunk from you. Play normally; &f.probe watch stop &7ends it early.");
    }

    /** Called every tick: ends the watch when its time is up. */
    public static void tick(Minecraft mc) {
        if (on && System.currentTimeMillis() > until) stop(mc);
    }

    public static void stop(Minecraft mc) {
        if (!on) return;
        on = false;
        report(mc);
    }

    // -- What the packet hooks call (ClientPacketListenerMixin, game thread) ------------------------

    public static void at(Kind kind, double x, double y, double z, String what) {
        if (!on) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        any.merge(kind, 1, Integer::sum);
        int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4;
        int bx = (int) Math.floor(x), by = (int) Math.floor(y), bz = (int) Math.floor(z);
        int ring = Math.max(Math.abs((bx >> 4) - pcx), Math.abs((bz >> 4) - pcz));
        // Outside the bubble the server reveals around you, and deep: what should be hidden.
        if (ring < 2 || by >= deepY) return;
        int dist = (int) Math.round(Math.hypot(x - mc.player.getX(), z - mc.player.getZ()));
        Note n = new Note(kind, bx, by, bz, dist, what, System.currentTimeMillis());
        deep.merge(kind, 1, Integer::sum);
        List<Note> list = samples.computeIfAbsent(kind, k -> new ArrayList<>());
        if (list.size() < SAMPLES) list.add(n);
        if (all.size() < 20_000) all.add(n);
    }

    public static void block(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        if (on) at(Kind.BLOCK, pos.getX(), pos.getY(), pos.getZ(), BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath());
    }

    public static void entityAdded(Entity e) {
        if (!on || e == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || e == mc.player) return;
        if (e instanceof Player) {
            playerAdds.add(playerNote(mc, e, "appeared"));
            return;
        }
        at(Kind.ENTITY, e.getX(), e.getY(), e.getZ(), BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath());
    }

    public static void entityRemoved(Entity e) {
        if (!on || e == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && e instanceof Player && e != mc.player) playerRemoves.add(playerNote(mc, e, "vanished"));
    }

    private static Note playerNote(Minecraft mc, Entity e, String what) {
        int dist = (int) Math.round(Math.hypot(e.getX() - mc.player.getX(), e.getZ() - mc.player.getZ()));
        return new Note(Kind.ENTITY, e.getBlockX(), e.getBlockY(), e.getBlockZ(), dist, what + " " + e.getName().getString(), System.currentTimeMillis());
    }

    /** A packet naming an entity the client does not have; {@code pos} when the packet carries one. */
    public static void orphan(int id, Vec3 pos, String packet) {
        if (!on) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.level.getEntity(id) != null) return;
        if (pos == null) {
            any.merge(Kind.ORPHAN, 1, Integer::sum);
            List<Note> list = samples.computeIfAbsent(Kind.ORPHAN, k -> new ArrayList<>());
            if (list.size() < SAMPLES) list.add(new Note(Kind.ORPHAN, 0, 0, 0, -1, packet + " for entity " + id + " (no position)", System.currentTimeMillis()));
            return;
        }
        at(Kind.ORPHAN, pos.x, pos.y, pos.z, packet + " for entity " + id);
    }

    /** A light update for one chunk: each section below the line that now has block light in it. */
    public static void light(int cx, int cz, java.util.BitSet mask, List<byte[]> updates) {
        if (!on) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        int idx = 0;
        // Light sections start one below the lowest block section.
        int firstSection = mc.level.getMinSectionY() - 1;
        for (int bit = mask.nextSetBit(0); bit >= 0 && idx < updates.size(); bit = mask.nextSetBit(bit + 1), idx++) {
            byte[] data = updates.get(idx);
            int max = 0;
            for (byte b : data) max = Math.max(max, Math.max(b & 15, (b >> 4) & 15));
            if (max == 0) continue;
            int sy = (firstSection + bit) << 4;
            at(Kind.LIGHT, (cx << 4) + 8, sy + 8, (cz << 4) + 8, "block light up to " + max + " in section Y " + sy + ".." + (sy + 15));
        }
    }

    // -- The report ----------------------------------------------------------------------------------

    private static void report(Minecraft mc) {
        List<String> lines = new ArrayList<>();
        long secs = (System.currentTimeMillis() - started) / 1000;
        lines.add("Inky leak watch  " + LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        lines.add("Server " + WaypointManager.worldKey() + ", " + WaypointManager.dimension() + ", " + secs + " s, hidden = below Y "
            + deepY + " and 2+ chunks from you" + (mc.player != null ? ", you ended at Y " + mc.player.getBlockY() : ""));
        lines.add("");
        lines.add(String.format(Locale.ROOT, "%-30s %10s %10s", "packet", "all", "hidden"));
        List<String> verdict = new ArrayList<>();
        for (Kind k : Kind.values()) {
            int a = any.getOrDefault(k, 0), d = deep.getOrDefault(k, 0);
            lines.add(String.format(Locale.ROOT, "%-30s %10d %10d", k.label, a, d));
            if (d > 0) verdict.add(d + " " + k.label + " from hidden places");
        }

        // Hot spots: 16-block columns with the most hidden notes.
        Map<Long, int[]> cells = new HashMap<>();
        Map<Long, Map<Kind, Integer>> cellKinds = new HashMap<>();
        for (Note n : all) {
            long key = ((long) (n.x() >> 4) << 32) | ((n.z() >> 4) & 0xFFFFFFFFL);
            int[] c = cells.computeIfAbsent(key, k -> new int[] { 0, Integer.MAX_VALUE, Integer.MIN_VALUE, n.x(), n.z(), n.dist() });
            c[0]++;
            c[1] = Math.min(c[1], n.y());
            c[2] = Math.max(c[2], n.y());
            cellKinds.computeIfAbsent(key, k -> new EnumMap<>(Kind.class)).merge(n.kind(), 1, Integer::sum);
        }
        List<Map.Entry<Long, int[]>> hot = new ArrayList<>(cells.entrySet());
        hot.sort((a, b) -> b.getValue()[0] - a.getValue()[0]);
        lines.add("");
        lines.add("Hot spots (16x16 columns with the most hidden notes):");
        for (int i = 0; i < Math.min(15, hot.size()); i++) {
            int[] c = hot.get(i).getValue();
            StringBuilder kinds = new StringBuilder();
            cellKinds.get(hot.get(i).getKey()).forEach((k, v) -> kinds.append(kinds.length() > 0 ? ", " : "").append(v).append(' ').append(k.label));
            lines.add(String.format(Locale.ROOT, "  near %d %d, Y %d..%d, %d m: %d notes (%s)", c[3], c[4], c[1], c[2], c[5], c[0], kinds));
        }
        if (!hot.isEmpty()) {
            int[] c = hot.get(0).getValue();
            verdict.add("Busiest hidden spot: near " + c[3] + ", " + c[1] + ", " + c[4] + " (" + c[0] + " notes)");
        }

        // Players: where the far ones come and go is the range; inside it, something else happened.
        lines.add("");
        int edge = edge();
        lines.add("Players sent and taken away: " + playerAdds.size() + " appeared, " + playerRemoves.size() + " vanished. "
            + (edge > 0 ? "Most come and go about " + edge + " m away: that is the range players are sent in." : ""));
        List<Note> inside = new ArrayList<>();
        if (edge > 0) {
            for (Note n : playerAdds) if (n.dist() < edge - 24) inside.add(n);
            for (Note n : playerRemoves) if (n.dist() < edge - 24) inside.add(n);
        }
        for (Note n : inside) {
            lines.add(String.format(Locale.ROOT, "  %s at %d %d %d (%d m)", n.what(), n.x(), n.y(), n.z(), n.dist()));
        }
        if (!inside.isEmpty()) {
            verdict.add(inside.size() + " players appeared or vanished well inside range (teleports to homes, or going underground): see the report");
        }

        lines.add("");
        lines.add("Samples:");
        for (Kind k : Kind.values()) {
            for (Note n : samples.getOrDefault(k, List.of())) {
                lines.add(String.format(Locale.ROOT, "  %-16s %s at %d %d %d (%d m)", k.name(), n.what(), n.x(), n.y(), n.z(), n.dist()));
            }
        }
        if (verdict.isEmpty()) verdict.add("Nothing about hidden places came through: the server filters every kind watched.");

        lines.add("");
        lines.addAll(verdict);
        Path file = mc.gameDirectory.toPath().resolve("inky-watch-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".txt");
        try {
            Files.write(file, lines);
        } catch (Exception e) {
            InkyClient.LOG.error("Could not write the leak watch", e);
        }
        for (String l : lines) InkyClient.LOG.info("[watch] {}", l);
        msg("&bLeak watch done &7(" + secs + " s): report in &f" + file.getFileName());
        for (String v : verdict) msg("&f" + v);
    }

    /** The distance most players are added and removed at: the 80th percentile of all of them. */
    static int edge() {
        List<Integer> d = new ArrayList<>();
        for (Note n : playerAdds) d.add(n.dist());
        for (Note n : playerRemoves) d.add(n.dist());
        if (d.size() < 6) return -1;
        d.sort(null);
        return d.get((int) (d.size() * 0.8));
    }

    private static void msg(String s) {
        var mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendSystemMessage(net.minecraft.network.chat.Component.literal(s.replace('&', '§')));
    }
}
