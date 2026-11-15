package dev.inky.client.schematic;

import dev.inky.client.InkyClient;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pastes the parts of a build that are out of your render distance, where the server has no chunks
 * loaded and {@code /fill} would answer "That position is not loaded".
 *
 * <p>The parts are grouped by region, 16 by 16 chunks, the most {@code /forceload} takes at once.
 * For each region, nearest first: {@code /forceload add} over it, which makes the server load (or
 * generate) those chunks there and then; the fills; and {@code /forceload remove} again, so nothing
 * stays loaded. Chunks that were already force-loaded before the paste (asked with
 * {@code /forceload query} at the start) are left force-loaded.
 *
 * <p>If the server still answers "not loaded" for a region (a server that loads chunks in the
 * background), the region is sent again, up to three times.
 */
public final class FarPaster {

    private static final int REGION_BLOCKS = 256;             // 16 chunks
    private static final int CHECK_TICKS = 20, LIST_TICKS = 40, TRIES = 3;
    private static final Pattern CHUNK = Pattern.compile("\\[(-?\\d+), (-?\\d+)]");

    /** Every "not loaded" answer seen, and the chunks force-loaded before, from the list answer. */
    private static volatile int unloadedErrors;
    private static volatile Set<Long> listed;

    private enum Step { IDLE, LISTING, SENDING, CHECKING }

    private final Consumer<PastePlanner.Box> send;
    private final Map<Long, List<PastePlanner.Box>> regions = new LinkedHashMap<>();
    private Step step = Step.IDLE;
    private Set<Long> preForced = Set.of();
    private List<PastePlanner.Box> group;
    private int groupIndex, groupTries, waitTicks, errorsBefore;
    private int cx0, cz0, cx1, cz1;
    private long blocks, sentBlocks;
    private int regionsDone, regionsFailed;

    public FarPaster(Consumer<PastePlanner.Box> send) {
        this.send = send;
    }

    /** From every game message: counts "not loaded" answers and reads the forceload list. */
    public static void onMessage(Component message) {
        List<TranslatableContents> found = new ArrayList<>();
        collect(message, found, 0);
        for (TranslatableContents t : found) {
            switch (t.getKey()) {
                case "argument.pos.unloaded" -> unloadedErrors++;
                case "commands.forceload.added.none" -> listed = Set.of();
                case "commands.forceload.list.single", "commands.forceload.list.multiple" -> {
                    Set<Long> chunks = new HashSet<>();
                    for (Object arg : t.getArgs()) {
                        Matcher m = CHUNK.matcher(arg instanceof Component c ? c.getString() : String.valueOf(arg));
                        while (m.find()) chunks.add(chunkKey(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))));
                    }
                    listed = chunks;
                }
                default -> { }
            }
        }
    }

    private static void collect(Component c, List<TranslatableContents> out, int depth) {
        if (c == null || depth > 6) return;
        if (c.getContents() instanceof TranslatableContents t) {
            out.add(t);
            for (Object arg : t.getArgs()) if (arg instanceof Component a) collect(a, out, depth + 1);
        }
        for (Component sibling : c.getSiblings()) collect(sibling, out, depth + 1);
    }

    /** For the self-test: the chunks the last forceload list answer named, or null before one came. */
    public static Set<Long> lastListed() { return listed; }

    /** For the self-test: forgets the last list answer, so the next one can be told apart. */
    public static void forgetListed() { listed = null; }

    public static long chunkKey(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    /** Queues a part that is out of render, cut at region lines so no region is too big for forceload. */
    public void add(PastePlanner.Box b) {
        for (int rx = Math.floorDiv(b.x0(), REGION_BLOCKS); rx <= Math.floorDiv(b.x1(), REGION_BLOCKS); rx++) {
            for (int rz = Math.floorDiv(b.z0(), REGION_BLOCKS); rz <= Math.floorDiv(b.z1(), REGION_BLOCKS); rz++) {
                int x0 = Math.max(b.x0(), rx * REGION_BLOCKS), x1 = Math.min(b.x1(), rx * REGION_BLOCKS + REGION_BLOCKS - 1);
                int z0 = Math.max(b.z0(), rz * REGION_BLOCKS), z1 = Math.min(b.z1(), rz * REGION_BLOCKS + REGION_BLOCKS - 1);
                var part = b.within(x0, b.y0(), z0, x1, b.y1(), z1);
                regions.computeIfAbsent(chunkKey(rx, rz), k -> new ArrayList<>()).add(part);
                blocks += part.volume();
            }
        }
        if (step == Step.IDLE) startListing();
    }

    /** True when nothing is queued or going out. */
    public boolean idle() { return step == Step.IDLE && regions.isEmpty(); }

    /** Regions still to paste, counting the one going out. */
    public int regionsLeft() { return regions.size() + (group != null ? 1 : 0); }

    public int regionsDone() { return regionsDone; }

    public long sentBlocks() { return sentBlocks; }

    /** Queued blocks, 0 to 1 sent. */
    public double progress() { return blocks == 0 ? 1 : Math.min(1, sentBlocks / (double) blocks); }

    /** Stops: whatever this has force-loaded is let go again. */
    public void clear() {
        if (group != null && (step == Step.SENDING || step == Step.CHECKING)) release();
        regions.clear();
        group = null;
        step = Step.IDLE;
        blocks = sentBlocks = 0;
        regionsDone = regionsFailed = 0;
    }

    private void startListing() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null) return;
        listed = null;
        CommandPacer.send("forceload query"); // with no position: every force-loaded chunk
        step = Step.LISTING;
        waitTicks = LIST_TICKS;
    }

    /** Each tick: sends up to these budgets of the far paste. Returns the commands it used. */
    public int tick(int commands, long blockBudget) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null || mc.player == null) return 0;
        int used = 0;
        switch (step) {
            case IDLE -> {
                if (!regions.isEmpty()) startListing();
            }
            case LISTING -> {
                // Without an answer (command feedback turned off), none are taken as force-loaded before.
                if (listed == null && --waitTicks > 0) return 0;
                if (listed == null) {
                    InkyClient.NOTIFICATIONS.push("Hologram: the server did not say which chunks were force-loaded already (command feedback off?); "
                        + "any in the far parts of the paste are let go afterwards", false);
                }
                preForced = listed == null ? Set.of() : listed;
                nextGroup();
            }
            case SENDING -> {
                while (groupIndex < group.size() && commands - used > 0 && blockBudget > 0) {
                    var b = group.get(groupIndex++);
                    send.accept(b);
                    if (groupTries == 0 && !b.clears()) sentBlocks += b.volume();
                    blockBudget -= b.cost();
                    used++;
                }
                if (groupIndex >= group.size()) {
                    step = Step.CHECKING;
                    waitTicks = CHECK_TICKS;
                }
            }
            case CHECKING -> {
                if (--waitTicks > 0) return 0;
                if (unloadedErrors > errorsBefore && ++groupTries < TRIES) {
                    // The server was not ready for some of it: all of it again (the fills are the same).
                    InkyClient.LOG.info("[Hologram] far region {} {}: server said not loaded, sending again", cx0, cz0);
                    errorsBefore = unloadedErrors;
                    groupIndex = 0;
                    step = Step.SENDING;
                    return 0;
                }
                if (unloadedErrors > errorsBefore) {
                    InkyClient.LOG.warn("[Hologram] far region {} {}: still not loaded after {} tries", cx0, cz0, TRIES);
                    regionsFailed++;
                }
                release();
                regionsDone++;
                used++;
                nextGroup();
            }
        }
        return used;
    }

    /** The nearest region next: force-loads it and starts its fills. */
    private void nextGroup() {
        group = null;
        if (regions.isEmpty()) {
            step = Step.IDLE;
            if (regionsFailed > 0) {
                InkyClient.NOTIFICATIONS.push("Hologram: " + regionsFailed + " of " + regionsDone + " far region" + (regionsDone == 1 ? "" : "s")
                    + " stayed unloaded on the server and may be missing blocks; go closer and rescan", false);
            } else {
                InkyClient.NOTIFICATIONS.push("Hologram: pasted out of render too, " + regionsDone + " region" + (regionsDone == 1 ? "" : "s"), true);
            }
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        int px = mc.player.getBlockX(), pz = mc.player.getBlockZ();
        Long best = null;
        long bestDist = Long.MAX_VALUE;
        for (var e : regions.entrySet()) {
            var b = e.getValue().get(0);
            long dx = (b.x0() + b.x1()) / 2 - px, dz = (b.z0() + b.z1()) / 2 - pz;
            if (dx * dx + dz * dz < bestDist) { bestDist = dx * dx + dz * dz; best = e.getKey(); }
        }
        group = regions.remove(best);
        // Clearing first, then bottom first within the region, as the rest of the paste goes.
        group.sort(java.util.Comparator.<PastePlanner.Box>comparingInt(b -> b.clears() ? 0 : 1).thenComparingInt(PastePlanner.Box::y0));
        cx0 = Integer.MAX_VALUE; cz0 = Integer.MAX_VALUE; cx1 = Integer.MIN_VALUE; cz1 = Integer.MIN_VALUE;
        for (var b : group) {
            cx0 = Math.min(cx0, b.x0() >> 4); cz0 = Math.min(cz0, b.z0() >> 4);
            cx1 = Math.max(cx1, b.x1() >> 4); cz1 = Math.max(cz1, b.z1() >> 4);
        }
        CommandPacer.send("forceload add " + (cx0 << 4) + " " + (cz0 << 4) + " " + ((cx1 << 4) + 15) + " " + ((cz1 << 4) + 15));
        groupIndex = 0;
        groupTries = 0;
        errorsBefore = unloadedErrors;
        step = Step.SENDING;
    }

    /** Lets the region's chunks go again, all but those that were force-loaded before the paste. */
    private void release() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null) {
            // Nothing can be sent any more: say which chunks are still force-loaded, to let go by hand.
            String left = (cx0 << 4) + " " + (cz0 << 4) + " " + ((cx1 << 4) + 15) + " " + ((cz1 << 4) + 15);
            InkyClient.LOG.warn("[Hologram] disconnected during a far paste: chunks may still be force-loaded; /forceload remove {}", left);
            InkyClient.NOTIFICATIONS.push("Hologram: disconnected during a far paste; chunks may still be force-loaded: /forceload remove " + left, false);
            return;
        }
        boolean anyKept = false;
        for (int x = cx0; x <= cx1 && !anyKept; x++)
            for (int z = cz0; z <= cz1; z++) if (preForced.contains(chunkKey(x, z))) { anyKept = true; break; }
        if (!anyKept) {
            CommandPacer.send("forceload remove " + (cx0 << 4) + " " + (cz0 << 4) + " " + ((cx1 << 4) + 15) + " " + ((cz1 << 4) + 15));
            return;
        }
        for (int x = cx0; x <= cx1; x++)
            for (int z = cz0; z <= cz1; z++)
                if (!preForced.contains(chunkKey(x, z))) CommandPacer.send("forceload remove " + (x << 4) + " " + (z << 4));
    }
}
