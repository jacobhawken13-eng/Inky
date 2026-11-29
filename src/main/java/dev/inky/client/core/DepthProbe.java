package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.mixin.LevelChunkSectionAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Measures how the server hides what is underground, from the chunks already loaded around you
 * ({@code .probe}). Nothing is sent to the server.
 *
 * <p>For every 16-block band of height it compares what the client was shown with what the server
 * says is really there. Each chunk section starts with the server's own count of non-air and fluid
 * blocks, written before the blocks themselves and kept by the client as received
 * ({@code LevelChunkSection.read}). Anti-xray rewrites only the blocks after it. So:
 * <ul>
 *   <li>a band shown as all air while the server counts thousands of blocks has been blanked out;</li>
 *   <li>more solid blocks shown than the server counts means air (caves, rooms) was filled in;</li>
 *   <li>many ores with no air beside them means fake ores were sprinkled in (Paper's mode 2);</li>
 *   <li>block light in a blanked band means the light data was left real;</li>
 *   <li>mobs and items stopping below some height means entities are hidden there.</li>
 * </ul>
 * Writes a report next to the game's logs and a short verdict to chat.
 */
public final class DepthProbe {

    private static final int RADIUS = 4;

    private DepthProbe() {}

    static final class Band {
        int minY, sections, shownNonAir, serverNonAir, differ, filledIn, blanked, shownFluid, serverFluid;
        int ores, buriedOres, blockLit, maxBlockLight, entities, mobs, items;
    }

    public static void run(Minecraft mc) {
        if (mc.player == null || mc.level == null) return;
        long start = System.nanoTime();
        var level = mc.level;
        var light = level.getLightEngine().getLayerListener(LightLayer.BLOCK);
        int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4;
        int minSection = level.getMinSectionY(), count = level.getSectionsCount();
        Band[] bands = new Band[count];
        for (int i = 0; i < count; i++) { bands[i] = new Band(); bands[i].minY = (minSection + i) << 4; }
        int chunks = 0;
        // Below Y 0, by chunk distance from you: does real open space, light or life only show close by?
        long[] ringAir = new long[RADIUS + 1], ringSections = new long[RADIUS + 1], ringLit = new long[RADIUS + 1], ringMobs = new long[RADIUS + 1];

        for (int cx = pcx - RADIUS; cx <= pcx + RADIUS; cx++) {
            for (int cz = pcz - RADIUS; cz <= pcz + RADIUS; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                chunks++;
                LevelChunkSection[] sections = chunk.getSections();
                for (int i = 0; i < sections.length && i < count; i++) {
                    LevelChunkSection s = sections[i];
                    if (s == null) continue;
                    Band b = bands[i];
                    b.sections++;
                    LevelChunkSectionAccessor acc = (LevelChunkSectionAccessor) (Object) s;
                    int server = acc.inky$nonEmptyBlockCount(), serverFluid = acc.inky$fluidCount();
                    int shown = 0, fluid = 0;
                    for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                        BlockState st = s.getBlockState(x, y, z);
                        if (!st.isAir()) shown++;
                        if (!st.getFluidState().isEmpty()) fluid++;
                        if (isOre(st)) {
                            b.ores++;
                            if (buried(s, x, y, z)) b.buriedOres++;
                        }
                    }
                    b.shownNonAir += shown;
                    b.serverNonAir += server;
                    b.shownFluid += fluid;
                    b.serverFluid += serverFluid;
                    if (shown != server) b.differ++;
                    if (shown > server) b.filledIn++;
                    if (shown == 0 && server > 0) b.blanked++;
                    int ring = Math.max(Math.abs(cx - pcx), Math.abs(cz - pcz));
                    boolean deep = b.minY + 15 < 0;
                    if (deep) { ringSections[ring]++; ringAir[ring] += 4096 - shown; }
                    var data = light.getDataLayerData(SectionPos.of(cx, minSection + i, cz));
                    if (data != null && !data.isEmpty()) {
                        int max = 0;
                        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) max = Math.max(max, data.get(x, y, z));
                        if (max > 0) b.blockLit++;
                        if (max > 0 && deep) ringLit[ring]++;
                        b.maxBlockLight = Math.max(b.maxBlockLight, max);
                    }
                }
            }
        }
        // Entities, by the band they stand in.
        double r = (RADIUS + 1) * 16.0;
        AABB area = mc.player.getBoundingBox().inflate(r, 512, r);
        for (Entity e : level.getEntities(mc.player, area, e -> !(e instanceof Player))) {
            int i = (e.getBlockY() >> 4) - minSection;
            if (i < 0 || i >= count) continue;
            bands[i].entities++;
            if (e instanceof net.minecraft.world.entity.Mob) {
                bands[i].mobs++;
                int ring = Math.max(Math.abs((e.getBlockX() >> 4) - pcx), Math.abs((e.getBlockZ() >> 4) - pcz));
                if (e.getBlockY() < 0 && ring <= RADIUS) ringMobs[ring]++;
            }
            if (e instanceof net.minecraft.world.entity.item.ItemEntity) bands[i].items++;
        }

        List<String> lines = new ArrayList<>();
        lines.add("Inky depth probe  " + LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        lines.add("Server " + WaypointManager.worldKey() + ", " + WaypointManager.dimension() + ", you at Y " + mc.player.getBlockY()
            + ", " + chunks + " chunks around you");
        lines.add("Per 16-block band: shown = what the client got, server = the server's own count in the same packet.");
        lines.add(String.format(Locale.ROOT, "%-11s %5s %9s %9s %7s %7s %7s %7s %11s %9s %9s %6s %5s",
            "band", "sect", "shownAvg", "serverAvg", "differ", "blanked", "filled", "fluidD", "ores(bur.)", "blockLit", "maxLight", "mobs", "items"));
        for (int i = count - 1; i >= 0; i--) {
            Band b = bands[i];
            if (b.sections == 0 || (b.serverNonAir == 0 && b.shownNonAir == 0 && b.blockLit == 0 && b.entities == 0)) continue;
            lines.add(String.format(Locale.ROOT, "Y %4d..%-4d %5d %9d %9d %7d %7d %7d %7d %5d(%4d) %9d %9d %6d %5d",
                b.minY, b.minY + 15, b.sections, b.shownNonAir / b.sections, b.serverNonAir / b.sections, b.differ, b.blanked,
                b.filledIn, b.serverFluid - b.shownFluid, b.ores, b.buriedOres, b.blockLit, b.maxBlockLight, b.mobs, b.items));
        }
        lines.add("");
        lines.add("Below Y 0, by chunk distance from you (0 = your chunk):");
        lines.add(String.format(Locale.ROOT, "%-9s %9s %12s %10s %6s", "distance", "sections", "air/section", "lit secs", "mobs"));
        for (int d = 0; d <= RADIUS; d++) {
            if (ringSections[d] == 0) continue;
            lines.add(String.format(Locale.ROOT, "%-9d %9d %12.1f %10d %6d", d, ringSections[d], ringAir[d] / (double) ringSections[d], ringLit[d], ringMobs[d]));
        }
        List<String> verdict = verdict(bands, mc.player.getBlockY());
        String bubble = bubble(ringAir, ringSections);
        if (bubble != null) {
            verdict.add(0, bubble);
            // Light deep down that only exists inside the bubble says nothing about the rest.
            int reach = bubbleReach(ringAir, ringSections);
            long litBeyond = 0;
            for (int d = reach + 1; d < ringLit.length; d++) litBeyond += ringLit[d];
            if (litBeyond == 0) {
                verdict.removeIf(v -> v.startsWith("Block light is real down to"));
                verdict.add(1, "Light below Y 0 is only sent inside that bubble too: deep bases further away show no light.");
            }
        }
        lines.add("");
        lines.addAll(verdict);
        lines.add(String.format(Locale.ROOT, "Took %.0f ms", (System.nanoTime() - start) / 1e6));

        Path file = mc.gameDirectory.toPath().resolve("inky-probe-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".txt");
        try {
            Files.write(file, lines);
        } catch (Exception e) {
            InkyClient.LOG.error("Could not write the depth probe", e);
        }
        for (String l : lines) InkyClient.LOG.info("[probe] {}", l);
        msg("&bDepth probe &7(" + chunks + " chunks): report in &f" + file.getFileName());
        for (String v : verdict) msg("&f" + v);
    }

    /**
     * How far around you real open space is shown below Y 0: the furthest ring that has clearly
     * more air than the outermost ring, or null when the rings look alike.
     */
    static String bubble(long[] air, long[] sections) {
        int outer = air.length - 1;
        int reach = bubbleReach(air, sections);
        if (reach < 0) return null;
        double base = air[outer] / (double) sections[outer];
        return "Below Y 0, real open space only shows within " + reach + (reach == 1 ? " chunk" : " chunks")
            + " of you (" + Math.round(base) + " air per section further out): the server reveals a bubble around you.";
    }

    /** The furthest ring with clearly more air than the outermost, or -1. */
    static int bubbleReach(long[] air, long[] sections) {
        int outer = air.length - 1;
        if (sections[outer] == 0) return -1;
        double base = air[outer] / (double) sections[outer];
        int reach = -1;
        for (int d = 0; d < outer; d++) {
            if (sections[d] > 0 && air[d] / (double) sections[d] > Math.max(20, base * 4)) reach = d;
        }
        return reach;
    }

    /** Plain-words reading of the table. */
    static List<String> verdict(Band[] bands, int playerY) {
        List<String> out = new ArrayList<>();
        int blankTop = Integer.MIN_VALUE, filledTop = Integer.MIN_VALUE;
        int ores = 0, buried = 0, litBlanked = 0, mobsAbove = 0, mobsBelow = 0, itemsBelow = 0;
        for (Band b : bands) {
            if (b.sections == 0) continue;
            if (b.blanked * 2 > b.sections) blankTop = Math.max(blankTop, b.minY + 15);
            if (b.filledIn * 4 > b.sections) filledTop = Math.max(filledTop, b.minY + 15);
            ores += b.ores;
            buried += b.buriedOres;
        }
        for (Band b : bands) {
            if (b.sections == 0) continue;
            boolean below = blankTop != Integer.MIN_VALUE && b.minY + 15 <= blankTop;
            if (below) { litBlanked += b.blockLit; mobsBelow += b.mobs; itemsBelow += b.items; }
            else mobsAbove += b.mobs;
        }
        if (blankTop != Integer.MIN_VALUE) {
            out.add("Blocks below Y " + (blankTop + 1) + " are blanked: shown as air while the server counts them full (you are at Y " + playerY + ").");
            out.add(litBlanked > 0 ? "Light below that line is still real: " + litBlanked + " lit sections. LightLeak works there."
                : "No light was sent below that line either.");
            out.add(mobsBelow == 0 && mobsAbove > 0 ? "No mobs below that line while " + mobsAbove + " above: entities are hidden there too."
                : mobsBelow + " mobs and " + itemsBelow + " items below that line: entities are not hidden.");
        } else {
            out.add("No band is shown as air while the server counts it full.");
        }
        // Underground is solid in any natural world: a band the server itself reports as empty right
        // under solid ground was withheld, counts and all.
        int emptyTop = Integer.MIN_VALUE;
        for (int i = bands.length - 2; i >= 0; i--) {
            Band b = bands[i], above = bands[i + 1];
            if (b.sections == 0 || above.sections == 0) continue;
            boolean aboveSolid = above.serverNonAir / above.sections > 2000 || (emptyTop != Integer.MIN_VALUE && above.minY + 15 <= emptyTop);
            if (aboveSolid && b.serverNonAir / b.sections < 100 && b.minY < 48) emptyTop = Math.max(emptyTop, b.minY + 15);
        }
        if (emptyTop != Integer.MIN_VALUE && blankTop == Integer.MIN_VALUE) {
            out.add("Below Y " + (emptyTop + 1) + " the server sends sections as empty, counts and all, under solid ground: "
                + "the blocks are withheld entirely (light and entities there are listed in the table).");
        }
        if (filledTop != Integer.MIN_VALUE) {
            out.add("Air is filled in (caves or rooms shown as solid) up to Y " + filledTop + ": the server's counts show the real air.");
        }
        // Solid fill: whole bands with no air, ore, fluid or light at all. Real deep rock has caves,
        // lava pools and ores in nearly every section, so dozens of such sections in a row are made up,
        // whatever the server's counts say (it may rebuild the sections, counts included).
        int fillTop = Integer.MIN_VALUE, fillBottom = Integer.MAX_VALUE;
        for (Band b : bands) {
            if (b.sections < 20 || b.minY >= 32) continue;
            boolean solid = b.shownNonAir >= b.sections * 4090 && b.ores == 0 && b.blockLit == 0 && b.shownFluid == 0;
            if (solid) { fillTop = Math.max(fillTop, b.minY + 15); fillBottom = Math.min(fillBottom, b.minY); }
        }
        if (fillTop != Integer.MIN_VALUE) {
            out.add("Y " + fillBottom + " to " + fillTop + " arrives completely solid: no caves, ores, water, lava or light. "
                + "The server fills it in (its counts match, so it rebuilds the sections). Bases there are invisible in block data.");
        }
        // Ores: real rock below Y 32 has many per section; only ores touching air means the rest were hidden.
        int deepSections = 0, deepOres = 0, highOres = 0, highBuried = 0;
        for (Band b : bands) {
            if (b.sections == 0) continue;
            if (b.minY < 32) { deepSections += b.sections; deepOres += b.ores; }
            else { highOres += b.ores; highBuried += b.buriedOres; }
        }
        if (deepSections >= 40 && deepOres * 2 < deepSections) {
            out.add("Only " + deepOres + " ores in " + deepSections + " sections below Y 32, where real rock has several in each: buried ores are hidden.");
        }
        if (highOres >= 30 && highBuried * 10 < highOres * 3) {
            out.add(highOres + " ores above Y 32 and only " + highBuried + " of them buried: only ores touching air are shown (anti-xray hiding the rest).");
        } else if (ores > 40 && buried * 10 > ores * 8) {
            out.add(ores + " ores, " + buried + " with no air beside them: most are probably fake (Paper anti-xray mode 2).");
        }
        // Mobs: the lowest band any mob was sent in, against where there is open space to hold them.
        int lowestMob = Integer.MAX_VALUE, lowestLight = Integer.MAX_VALUE;
        for (Band b : bands) {
            if (b.sections == 0) continue;
            if (b.mobs > 0) lowestMob = Math.min(lowestMob, b.minY);
            if (b.blockLit > 0) lowestLight = Math.min(lowestLight, b.minY);
        }
        if (lowestMob != Integer.MAX_VALUE && lowestMob >= 32) {
            out.add("No mobs were sent below Y " + lowestMob + ": mobs underground are probably hidden from players above (you are at Y " + playerY + ").");
        }
        if (lowestLight != Integer.MAX_VALUE) {
            out.add("Block light is real down to about Y " + lowestLight + ": LightLeak can see lit rooms and furnaces down to there.");
        }
        out.add("Hiding like this often lifts when you go below its line: run .probe again from underground to compare.");
        return out;
    }

    private static boolean isOre(BlockState st) {
        String id = BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath();
        return id.endsWith("_ore") || id.equals("ancient_debris");
    }

    /** True when all six neighbours inside the section are solid (edges count as solid). */
    private static boolean buried(LevelChunkSection s, int x, int y, int z) {
        int[][] d = { {1,0,0}, {-1,0,0}, {0,1,0}, {0,-1,0}, {0,0,1}, {0,0,-1} };
        for (int[] v : d) {
            int nx = x + v[0], ny = y + v[1], nz = z + v[2];
            if (nx < 0 || ny < 0 || nz < 0 || nx > 15 || ny > 15 || nz > 15) continue;
            BlockState n = s.getBlockState(nx, ny, nz);
            if (n.isAir() || !n.getFluidState().isEmpty()) return false;
        }
        return true;
    }

    private static void msg(String s) {
        var mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendSystemMessage(net.minecraft.network.chat.Component.literal(s.replace('&', '§')));
    }
}
