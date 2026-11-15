package dev.inky.client.schematic;

import dev.inky.client.InkyClient;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Saves part of the world you are in as a schematic: pick two corners, and every block between them
 * is copied into a {@code .schem} in {@code schematics/saved}.
 *
 * <p>It copies what your game already has loaded, the same blocks you see, so it works on any server
 * with no operator permission and sends nothing. The copy is spread over ticks (a million blocks a
 * tick) and the file is written off the game thread, so even a big area does not stall the game.
 * Every chunk in the box has to be loaded: one that is not would come out as air.
 */
public final class WorldSaver {

    /** Most blocks one save may hold. */
    public static final long MAX_VOLUME = 64_000_000L;
    private static final int BLOCKS_PER_TICK = 1_000_000;

    private static BlockPos corner1, corner2;
    private static ResourceKey<Level> dimension;

    private static Schematic.Builder copying;
    private static String copyName;
    private static Path copyTo;
    private static BlockPos copyMin;
    private static int copySx, copySy, copySz;
    private static long copyIndex;
    private static volatile boolean writing;
    private static volatile Path lastSaved;

    private WorldSaver() {}

    public static BlockPos corner1() { return corner1; }
    public static BlockPos corner2() { return corner2; }
    public static Path lastSaved() { return lastSaved; }

    /** Sets corner 1 or 2, and shows the selection. */
    public static void setCorner(int which, BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || pos == null) return;
        if (dimension != null && dimension != mc.level.dimension()) { corner1 = corner2 = null; }
        dimension = mc.level.dimension();
        if (which == 1) corner1 = pos.immutable(); else corner2 = pos.immutable();
        String size = hasSelection() ? ", " + sizeText() : "";
        InkyClient.NOTIFICATIONS.push("Schematic: corner " + which + " at " + pos.toShortString() + size, true);
    }

    /** Both corners, as a box of this placement. */
    public static void select(Placement p) {
        setCorner(1, p.origin());
        setCorner(2, p.maxCorner());
    }

    public static void clearSelection() { corner1 = corner2 = null; }

    /** The block the crosshair is on, within 64 blocks, or where you stand. */
    public static BlockPos aimedOrFeet() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        HitResult hit = mc.player.pick(64, 1f, false);
        if (hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK) return b.getBlockPos();
        return mc.player.blockPosition();
    }

    public static boolean hasSelection() {
        Minecraft mc = Minecraft.getInstance();
        return corner1 != null && corner2 != null && mc.level != null && mc.level.dimension() == dimension;
    }

    public static BlockPos min() {
        return new BlockPos(Math.min(corner1.getX(), corner2.getX()), Math.min(corner1.getY(), corner2.getY()), Math.min(corner1.getZ(), corner2.getZ()));
    }

    public static BlockPos max() {
        return new BlockPos(Math.max(corner1.getX(), corner2.getX()), Math.max(corner1.getY(), corner2.getY()), Math.max(corner1.getZ(), corner2.getZ()));
    }

    public static long volume() {
        BlockPos a = min(), b = max();
        return (long) (b.getX() - a.getX() + 1) * (b.getY() - a.getY() + 1) * (b.getZ() - a.getZ() + 1);
    }

    public static String sizeText() {
        BlockPos a = min(), b = max();
        return (b.getX() - a.getX() + 1) + "x" + (b.getY() - a.getY() + 1) + "x" + (b.getZ() - a.getZ() + 1);
    }

    /** True while a save is being copied or written. */
    public static boolean saving() { return copying != null || writing; }

    /** How far the copy is, 0 to 1. */
    public static double progress() {
        if (copying == null) return writing ? 1 : 0;
        return copyIndex / (double) ((long) copySx * copySy * copySz);
    }

    /** Chunks in the selection the game has not loaded. */
    public static int unloadedChunks() {
        Minecraft mc = Minecraft.getInstance();
        BlockPos a = min(), b = max();
        int missing = 0;
        for (int cx = a.getX() >> 4; cx <= b.getX() >> 4; cx++)
            for (int cz = a.getZ() >> 4; cz <= b.getZ() >> 4; cz++)
                if (!mc.level.getChunkSource().hasChunk(cx, cz)) missing++; // ClientLevel.hasChunk is always true
        return missing;
    }

    /** A name fit for a file: letters, digits, dashes and underscores. */
    public static String cleanName(String name) {
        String n = name == null ? "" : name.trim().replaceAll("[^A-Za-z0-9 _-]", "").replace(' ', '_');
        if (n.length() > 60) n = n.substring(0, 60);
        return n.isEmpty() ? "build-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) : n;
    }

    /** Starts saving the selection. Returns why it cannot, or null. */
    public static String save(String name) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return "not in a world";
        if (!hasSelection()) return "pick both corners first";
        if (saving()) return "a save is already going";
        long volume = volume();
        if (volume > MAX_VOLUME) return "the box is " + sizeText() + ", " + volume + " blocks; the most is " + MAX_VOLUME;
        int missing = unloadedChunks();
        if (missing > 0) return missing + " chunk" + (missing == 1 ? " is" : "s are") + " not loaded; go closer or make the box smaller";
        String clean = cleanName(name);
        Path dir = SchematicLibrary.folder().resolve("saved");
        Path file = dir.resolve(clean + ".schem");
        for (int i = 2; Files.exists(file); i++) file = dir.resolve(clean + "-" + i + ".schem");
        BlockPos a = min(), b = max();
        copyMin = a;
        copySx = b.getX() - a.getX() + 1;
        copySy = b.getY() - a.getY() + 1;
        copySz = b.getZ() - a.getZ() + 1;
        copying = Schematic.builder(clean, "Sponge v3", copySx, copySy, copySz);
        copyName = clean;
        copyTo = file;
        copyIndex = 0;
        InkyClient.NOTIFICATIONS.push("Schematic: saving " + sizeText() + " as " + file.getFileName(), false);
        return null;
    }

    /** Copies the next million blocks of a save, then writes the file off the game thread. */
    public static void tick(Minecraft mc) {
        if (copying == null) return;
        if (mc.level == null || mc.level.dimension() != dimension) {
            copying = null;
            InkyClient.NOTIFICATIONS.push("Schematic: save stopped, you left the world", false);
            return;
        }
        long total = (long) copySx * copySy * copySz;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int budget = BLOCKS_PER_TICK;
        while (copyIndex < total && budget-- > 0) {
            int x = (int) (copyIndex % copySx), z = (int) ((copyIndex / copySx) % copySz), y = (int) (copyIndex / ((long) copySx * copySz));
            copying.set(x, y, z, mc.level.getBlockState(pos.set(copyMin.getX() + x, copyMin.getY() + y, copyMin.getZ() + z)));
            copyIndex++;
        }
        if (copyIndex < total) return;
        Schematic s = copying.build();
        copying = null;
        Path file = copyTo;
        String name = copyName;
        writing = true;
        Thread t = new Thread(() -> {
            try {
                SchematicWriter.write(s, file);
                lastSaved = file;
                InkyClient.LOG.info("[Schematic] saved {} ({}x{}x{}, {} blocks) to {}", name, s.sizeX(), s.sizeY(), s.sizeZ(), s.solidCount(), file);
                mc.execute(() -> InkyClient.NOTIFICATIONS.push("Schematic: saved " + file.getFileName() + ", " + s.solidCount() + " blocks", true));
            } catch (Exception e) {
                InkyClient.LOG.warn("[Schematic] could not save {}", file, e);
                mc.execute(() -> InkyClient.NOTIFICATIONS.push("Schematic: could not save: " + e.getMessage(), false));
            } finally {
                writing = false;
            }
        }, "Inky schematic writer");
        t.setDaemon(true);
        t.start();
    }
}
