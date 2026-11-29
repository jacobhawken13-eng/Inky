package dev.inky.client.module.modules.render;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DigRadar's memory and judgement, with no game classes so it is unit tested.
 *
 * <p>Donut SMP sends deep rock as plain filler, but every block someone changes is sent as it
 * really is. Each such change lands here: dug out (now air) or placed (and what). Changes are kept
 * per 16×16 column, and touching columns make one site. A site where chests, furnaces, signs or
 * beds were placed is a base; one with more placed than dug is someone building; the rest is
 * someone digging (a tunnel or a mine, often the way to a base).
 */
public final class DigSites {

    public enum Kind {
        BASE("Underground base"), BUILDING("Building underground"), DIGGING("Someone digging");
        public final String label;
        Kind(String label) { this.label = label; }
    }

    /** A site: its box, how much was dug and placed, the notable blocks placed, when, and what it probably is. */
    public record Site(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int dug, int placed,
                       Map<String, Integer> notable, long first, long last, Kind kind, int score) {
        public int cx() { return (minX + maxX) / 2; }
        public int cz() { return (minZ + maxZ) / 2; }
        /** "chests ×2, signs ×3". */
        public String notableText() {
            StringBuilder b = new StringBuilder();
            notable.forEach((k, v) -> b.append(b.length() > 0 ? ", " : "").append(v > 1 ? k + " ×" + v : k));
            return b.toString();
        }
    }

    static final class Cell {
        final int cx, cz;
        int dug, placed, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        long first = Long.MAX_VALUE, last;
        final Map<String, Integer> notable = new LinkedHashMap<>();
        /** Where notable blocks were placed, so a sign's block and its data count once. */
        final java.util.Set<Long> notableAt = new java.util.HashSet<>();
        double notableWeight;
        /** Positions dug out, packed, for drawing the tunnels. */
        final List<long[]> air = new ArrayList<>();
        Cell(int cx, int cz) { this.cx = cx; this.cz = cz; }
    }

    /** Most dug positions kept per column, to bound memory and drawing. */
    static final int AIR_PER_CELL = 600;

    private final Map<Long, Cell> cells = new HashMap<>();

    /**
     * One change. {@code placed} is the new block's id path, or null when it was dug out to air.
     * {@code meaning} is how much that block says about a base (from {@link BaseScoring#block}), or null.
     */
    public void add(int x, int y, int z, String placed, BaseScoring.BlockMeaning meaning, long time) {
        Cell c = cells.computeIfAbsent(key(x >> 4, z >> 4), k -> new Cell(x >> 4, z >> 4));
        if (placed == null) {
            c.dug++;
            if (c.air.size() < AIR_PER_CELL) c.air.add(new long[] { x, y, z });
        } else {
            c.placed++;
            if (meaning != null && meaning.structure() == BaseScoring.Structure.NONE && meaning.weight() >= 1
                    && c.notableAt.add(pack(x, y, z))) {
                c.notable.merge(meaning.kind(), 1, Integer::sum);
                c.notableWeight += meaning.weight();
            }
        }
        c.minY = Math.min(c.minY, y); c.maxY = Math.max(c.maxY, y);
        c.minX = Math.min(c.minX, x); c.maxX = Math.max(c.maxX, x);
        c.minZ = Math.min(c.minZ, z); c.maxZ = Math.max(c.maxZ, z);
        c.first = Math.min(c.first, time);
        c.last = Math.max(c.last, time);
    }

    /** A block entity's data arrived for this spot (a sign written, a spawner set): counts as placing it. */
    public void blockEntity(int x, int y, int z, String kind, double weight, long time) {
        add(x, y, z, kind, new BaseScoring.BlockMeaning(kind, weight, BaseScoring.Structure.NONE), time);
    }

    /** Drops columns quiet for longer than {@code ageMs}. */
    public void forget(long now, long ageMs) {
        cells.values().removeIf(c -> now - c.last > ageMs);
    }

    public void clear() {
        cells.clear();
    }

    /** Dug positions in a site's columns, for drawing. */
    public List<long[]> air(Site s) {
        List<long[]> out = new ArrayList<>();
        for (Cell c : cells.values()) {
            if (c.maxX < s.minX() || c.minX > s.maxX() || c.maxZ < s.minZ() || c.minZ > s.maxZ()) continue;
            out.addAll(c.air);
        }
        return out;
    }

    /** Sites with at least {@code minChanges} changes, best first. */
    public List<Site> sites(int minChanges) {
        // Touching columns are one site.
        Map<Long, Long> parent = new HashMap<>();
        for (Long k : cells.keySet()) parent.put(k, k);
        for (Cell c : cells.values()) {
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                long n = key(c.cx + dx, c.cz + dz);
                if (parent.containsKey(n)) union(parent, key(c.cx, c.cz), n);
            }
        }
        Map<Long, List<Cell>> groups = new HashMap<>();
        for (Cell c : cells.values()) groups.computeIfAbsent(find(parent, key(c.cx, c.cz)), k -> new ArrayList<>()).add(c);

        List<Site> out = new ArrayList<>();
        for (List<Cell> g : groups.values()) {
            int dug = 0, placed = 0, minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            long first = Long.MAX_VALUE, last = 0;
            double weight = 0;
            Map<String, Integer> notable = new LinkedHashMap<>();
            for (Cell c : g) {
                dug += c.dug; placed += c.placed;
                minX = Math.min(minX, c.minX); minY = Math.min(minY, c.minY); minZ = Math.min(minZ, c.minZ);
                maxX = Math.max(maxX, c.maxX); maxY = Math.max(maxY, c.maxY); maxZ = Math.max(maxZ, c.maxZ);
                first = Math.min(first, c.first); last = Math.max(last, c.last);
                weight += c.notableWeight;
                c.notable.forEach((k, v) -> notable.merge(k, v, Integer::sum));
            }
            if (dug + placed < minChanges && weight < 2) continue;
            Kind kind;
            int score;
            if (weight >= 2) {
                kind = Kind.BASE;
                score = (int) Math.min(98, 70 + weight * 3);
            } else if (placed >= 10 && placed >= dug) {
                kind = Kind.BUILDING;
                score = Math.min(65, 45 + placed / 10);
            } else {
                kind = Kind.DIGGING;
                score = Math.min(50, 25 + dug / 20);
            }
            out.add(new Site(minX, minY, minZ, maxX, maxY, maxZ, dug, placed, notable, first, last, kind, score));
        }
        out.sort(Comparator.comparingInt(Site::score).reversed().thenComparing(Comparator.comparingLong(Site::last).reversed()));
        return out;
    }

    private static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    private static long key(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    private static long find(Map<Long, Long> p, long k) {
        long r = k;
        while (p.get(r) != r) r = p.get(r);
        while (p.get(k) != r) { long n = p.get(k); p.put(k, r); k = n; }
        return r;
    }

    private static void union(Map<Long, Long> p, long a, long b) {
        long ra = find(p, a), rb = find(p, b);
        if (ra != rb) p.put(ra, rb);
    }
}
