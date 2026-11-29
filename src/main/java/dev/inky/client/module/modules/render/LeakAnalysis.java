package dev.inky.client.module.modules.render;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns LightLeak's raw spots into a few findings, each ranked by how likely it is to be built by
 * a player. Pure logic, no game classes, so it is unit tested.
 *
 * <p>A light source's level is a fingerprint of what it is, because each block gives off one fixed
 * level and light falls by one per block from there. A hidden spot brighter than all its
 * neighbours sits on the source itself, so its level names the source:
 * <ul>
 *   <li>13 is only ever a lit furnace, smoker or blast furnace: someone is smelting.</li>
 *   <li>14 is a torch or an end rod (or glow berries in a lush cave).</li>
 *   <li>10 is a soul torch, soul lantern or soul campfire in the Overworld.</li>
 *   <li>15 is a lantern, glowstone, sea lantern, froglight or lava.</li>
 *   <li>7 is most often glow lichen; 1 to 5 amethyst, sculk or magma. Natural.</li>
 * </ul>
 * Lit solid blocks are air or a source that anti-xray turned into stone; many of them around a
 * peak make a lit room. A flat sheet of them at full brightness is a lava lake.
 */
public final class LeakAnalysis {

    public enum Dimension { OVERWORLD, NETHER, END }

    /** One raw spot: {@code peak} when brighter than all six neighbours, {@code solid} when the block stops light. */
    public record Spot(int x, int y, int z, int light, boolean peak, boolean solid) {}

    /** One group of spots, its box, where to put its label, its score 0..100 and the reason in words. */
    public record Finding(int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                          int ax, int ay, int az, int score, String reason, boolean natural, int spots, int maxLight) {
        public boolean contains(int x, int y, int z) {
            return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
        }
    }

    /** Spots this far apart (in cells of this many blocks, diagonals included) are one group. */
    static final int CELL = 8;

    private LeakAnalysis() {}

    /** At or below this, light is what geodes, sculk, magma and the fading edge of a room give off. */
    static final int DIM = 5;

    private record Cell(int x, int y, int z) {}

    public static List<Finding> analyse(List<Spot> spots, Dimension dim) {
        // Dim and bright light are grouped apart, so an amethyst geode next to a lit room stays
        // its own (natural) finding instead of joining the room.
        List<Spot> bright = new ArrayList<>(), faint = new ArrayList<>();
        for (Spot s : spots) (s.light() <= DIM ? faint : bright).add(s);
        java.util.Set<Cell> brightCells = new java.util.HashSet<>();
        for (Spot s : bright) brightCells.add(cellOf(s));

        List<Finding> out = new ArrayList<>();
        for (List<Spot> g : group(bright)) {
            Finding f = judge(g, dim);
            if (f != null) out.add(f);
        }
        for (List<Spot> g : group(faint)) {
            // A dim group with no source of its own touching a bright one is that room's fading edge.
            boolean hasPeak = g.stream().anyMatch(Spot::peak);
            if (!hasPeak && g.stream().anyMatch(s -> touches(brightCells, cellOf(s)))) continue;
            Finding f = judge(g, dim);
            if (f != null) out.add(f);
        }
        out.sort((a, b) -> b.score() != a.score() ? Integer.compare(b.score(), a.score()) : Integer.compare(b.spots(), a.spots()));
        return out;
    }

    private static Cell cellOf(Spot s) {
        return new Cell(Math.floorDiv(s.x(), CELL), Math.floorDiv(s.y(), CELL), Math.floorDiv(s.z(), CELL));
    }

    private static boolean touches(java.util.Set<Cell> cells, Cell c) {
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
            if (cells.contains(new Cell(c.x() + dx, c.y() + dy, c.z() + dz))) return true;
        }
        return false;
    }

    /** Union of grid cells: two spots in the same or touching cells belong together. */
    private static java.util.Collection<List<Spot>> group(List<Spot> spots) {
        Map<Cell, Integer> cellIndex = new HashMap<>();
        List<List<Spot>> cells = new ArrayList<>();
        for (Spot s : spots) {
            Cell key = cellOf(s);
            Integer i = cellIndex.get(key);
            if (i == null) { i = cells.size(); cellIndex.put(key, i); cells.add(new ArrayList<>()); }
            cells.get(i).add(s);
        }
        int[] parent = new int[cells.size()];
        for (int i = 0; i < parent.length; i++) parent[i] = i;
        for (Map.Entry<Cell, Integer> e : cellIndex.entrySet()) {
            Cell c = e.getKey();
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                Integer j = cellIndex.get(new Cell(c.x() + dx, c.y() + dy, c.z() + dz));
                if (j != null) union(parent, e.getValue(), j);
            }
        }
        Map<Integer, List<Spot>> groups = new HashMap<>();
        for (int i = 0; i < cells.size(); i++) groups.computeIfAbsent(find(parent, i), k -> new ArrayList<>()).addAll(cells.get(i));
        return groups.values();
    }

    /** Scores one group. */
    static Finding judge(List<Spot> g, Dimension dim) {
        int[] peaks = new int[16];
        int peakCount = 0, solids = 0, solid15 = 0, maxLight = 0;
        int min15Y = Integer.MAX_VALUE, max15Y = Integer.MIN_VALUE;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        int peakMinY = Integer.MAX_VALUE, peakMaxY = Integer.MIN_VALUE;
        Spot anchor = null;
        for (Spot s : g) {
            maxLight = Math.max(maxLight, s.light());
            minX = Math.min(minX, s.x()); minY = Math.min(minY, s.y()); minZ = Math.min(minZ, s.z());
            maxX = Math.max(maxX, s.x()); maxY = Math.max(maxY, s.y()); maxZ = Math.max(maxZ, s.z());
            if (s.peak()) {
                peaks[Math.min(15, Math.max(0, s.light()))]++;
                peakCount++;
                peakMinY = Math.min(peakMinY, s.y());
                peakMaxY = Math.max(peakMaxY, s.y());
                if (anchor == null || !anchor.peak() || s.light() > anchor.light()) anchor = s;
            } else if (anchor == null || (!anchor.peak() && s.light() > anchor.light())) {
                anchor = s;
            }
            if (s.solid()) {
                solids++;
                if (s.light() >= 15) {
                    solid15++;
                    min15Y = Math.min(min15Y, s.y());
                    max15Y = Math.max(max15Y, s.y());
                }
            }
        }
        if (anchor == null) return null;

        int score;
        String reason;
        boolean natural = false;
        int built = peaks[13] + peaks[14] + peaks[15] + (dim == Dimension.OVERWORLD ? peaks[10] : 0);
        int dim1to5 = peaks[1] + peaks[2] + peaks[3] + peaks[4] + peaks[5];
        boolean room = solids >= 12;

        if (solid15 >= 4 && max15Y - min15Y <= 2 && peaks[13] + peaks[14] == 0) {
            // A flat sheet of full light under stone: a lava lake.
            score = 12;
            reason = "lava under ground";
            natural = true;
        } else if (peaks[13] > 0) {
            score = 92;
            reason = peaks[13] > 1 ? peaks[13] + " lit furnaces behind a wall" : "lit furnace behind a wall";
        } else if (peaks[14] >= 2) {
            boolean row = peakMaxY - peakMinY <= 3;
            score = Math.min(95, (row ? 80 : 62) + 4 * (peaks[14] - 2) + (room ? 6 : 0));
            reason = (room ? "torch-lit room behind a wall" : row ? "row of hidden torches" : peaks[14] + " hidden torches");
        } else if (peaks[14] == 1) {
            score = room ? 80 : 64;
            reason = room ? "lit room behind a wall" : "hidden torch";
        } else if (peaks[10] > 0 && dim == Dimension.OVERWORLD) {
            score = room ? 78 : 66;
            reason = room ? "soul-lit room behind a wall" : "hidden soul lantern or torch";
        } else if (peaks[15] > 0) {
            score = room ? 70 : peaks[15] > 1 ? 58 : 50;
            reason = room ? "lit room behind a wall" : "lantern, glowstone or lava behind a wall";
        } else if (peaks[12] + peaks[9] + peaks[6] > 0 && peaks[7] == 0) {
            score = 36;
            reason = "candles or sea pickles";
        } else if (peaks[7] > 0) {
            boolean patch = peaks[7] >= 3;
            score = patch ? 10 : 24;
            reason = patch ? "glow lichen (natural)" : "glow lichen or redstone torch";
            natural = patch;
        } else if (peakCount > 0 && dim1to5 == peakCount) {
            score = 5;
            reason = peaks[3] == peakCount ? "magma (natural)" : "amethyst or sculk (natural)";
            natural = true;
        } else if (peakCount > 0) {
            score = 30;
            reason = "light with no visible source";
        } else if (room && maxLight >= 8) {
            score = 44;
            reason = "lit space behind a wall";
        } else {
            score = 15;
            reason = "faint light behind a wall";
            natural = true;
        }
        // Several kinds of placed light in one place are much more likely a build than any one.
        int kinds = (peaks[13] > 0 ? 1 : 0) + (peaks[14] > 0 ? 1 : 0) + (peaks[15] > 0 ? 1 : 0) + (peaks[10] > 0 ? 1 : 0);
        if (kinds >= 2 && !natural) score = Math.min(97, score + 10);
        if (built == 0 && dim1to5 > 0 && score > 5 && peakCount > 0 && dim1to5 * 2 > peakCount) score = Math.min(score, 20);
        // The Nether is full of lava, fire, glowstone and soul fire; End cities of end rods.
        if (dim == Dimension.NETHER && peaks[13] == 0) score /= 3;
        if (dim == Dimension.END && peaks[13] == 0) score /= 2;

        return new Finding(minX, minY, minZ, maxX, maxY, maxZ, anchor.x(), anchor.y(), anchor.z(),
            score, reason, natural, g.size(), maxLight);
    }

    private static int find(int[] p, int i) {
        while (p[i] != i) { p[i] = p[p[i]]; i = p[i]; }
        return i;
    }

    private static void union(int[] p, int a, int b) {
        int ra = find(p, a), rb = find(p, b);
        if (ra != rb) p[ra] = rb;
    }
}
