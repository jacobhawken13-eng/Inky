package dev.inky.client.module.modules.render;

import dev.inky.client.InkyClient;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.RotationManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.schematic.GhostRender;
import dev.inky.client.schematic.PlaceSolver;
import dev.inky.client.schematic.Placement;
import dev.inky.client.schematic.Schematic;
import dev.inky.client.schematic.SchematicReader;
import dev.inky.client.schematic.StateMatch;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.util.InventoryUtil;
import dev.inky.client.util.RenderUtil;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shows a schematic as a hologram where you put it, lists what it takes to build, and helps build it.
 *
 * <ul>
 *   <li><b>Hologram.</b> Every block still to place is drawn as a see-through copy of the real block
 *       (GhostRender), so you build over it. A block of the wrong kind is boxed in red. Layers can
 *       be shown one at a time, bottom up.</li>
 *   <li><b>Materials.</b> What the whole build takes, what is already in place, what you are
 *       carrying (shulker boxes in your inventory included), and what you are still short of.</li>
 *   <li><b>Easy Place.</b> Right click a ghost block with the right item and it is placed exactly as
 *       the schematic has it, facing and half included (PlaceSolver).</li>
 *   <li><b>Printer.</b> Optional: places what it can within reach by itself, from your hotbar.</li>
 * </ul>
 * Files are read by SchematicReader: Sponge .schem, Litematica, vanilla .nbt, old MCEdit .schematic
 * and zips of them, from {@code .minecraft/schematics}. Pick one with the Schematics menu (or
 * {@code .schem}), and place it where you stand.
 */
public class Hologram extends Module {

    public static Hologram INSTANCE;

    public enum Layers { ALL, UP_TO_LAYER, ONE_LAYER }

    /** How the printer places: fast with silent looks, like a player, or with commands as an operator. */
    public enum PrintMode { NORMAL, LEGIT, OP }

    /** Which wrongly placed blocks to box: none, the ones near you, or all in range. */
    public enum WrongBlocks { OFF, NEAR, ALL }

    public final NumberSetting<Integer> range = register(new NumberSetting<>("Render Range", "Show ghost blocks this far from you", 40, 8, 128));
    public final NumberSetting<Integer> maxGhosts = register(new NumberSetting<>("Max Ghost Blocks", "Most ghost blocks drawn at once, nearest first", 3000, 200, 20000));
    public final NumberSetting<Float> opacity = register(new NumberSetting<>("Opacity", "How solid the ghost blocks look", 0.55f, 0.1f, 0.9f));
    public final BooleanSetting outlines = register(new BooleanSetting("Outlines", "Outline every ghost block, so it stands out from the world", true));
    public final BooleanSetting nextLayer = register(new BooleanSetting("Highlight Next Layer",
        "Draw the lowest layer still to build brightly and fade the ones above, so it is clear what comes next", true));
    public final EnumSetting<WrongBlocks> wrongBlocks = register(new EnumSetting<>("Mark Wrong Blocks",
        "Box blocks that are there but should be something else: only near you, everywhere in range, or not at all", WrongBlocks.NEAR));
    public final EnumSetting<Layers> layers = register(new EnumSetting<>("Layers",
        "All at once, everything up to a layer, or one layer at a time", Layers.ALL));
    public final NumberSetting<Integer> layer = register(new NumberSetting<>("Layer", "The layer shown, counted from the bottom of the build", 0, 0, 383));
    public final BooleanSetting layerFollows = register(new BooleanSetting("Layer Follows You",
        "Show the layer at your feet as you climb", false));
    public final BooleanSetting materials = register(new BooleanSetting("Materials List", "Show what the build still needs", true));
    public final BooleanSetting easyPlace = register(new BooleanSetting("Easy Place",
        "Right click a ghost block with the right item to place it exactly as the schematic has it", true));
    public final BooleanSetting printer = register(new BooleanSetting("Printer",
        "Place blocks within reach by itself, from your hotbar", false));
    public final EnumSetting<PrintMode> printerMode = register(new EnumSetting<>("Printer Mode",
        "Normal is fast with silent looks; Legit turns your view and places only what a player could, at a player's pace; OP builds with /fill and /setblock when you are an operator",
        PrintMode.NORMAL));
    public final BooleanSetting antiCheatSafe = register(new BooleanSetting("Anti-Cheat Safe",
        "Click only what a player could: a face turned to you, looked at directly, and only once the server has that look. Passes Grim's rotation and position checks; off places more from one spot but gets flagged",
        true));
    public final BooleanSetting refill = register(new BooleanSetting("Refill",
        "When the hotbar runs out, move more onto it from your inventory, or take it from a chest in reach you have opened before", true));
    public final BooleanSetting chestHints = register(new BooleanSetting("Show Chests With Materials",
        "Outline the chests you have opened that hold something the build is still short of", true));
    public final NumberSetting<Integer> printerDelay = register(new NumberSetting<>("Printer Delay", "Ticks between placements (Normal)", 3, 1, 20));
    public final NumberSetting<Integer> opRate = register(new NumberSetting<>("OP Commands Per Tick", "Commands sent each tick in OP mode", 100, 1, 300));
    public final NumberSetting<Integer> opBlocks = register(new NumberSetting<>("OP Blocks Per Tick",
        "Most blocks the fills of one tick may change, so a huge paste does not freeze the server", 100_000, 10_000, 2_000_000));
    public final NumberSetting<Integer> maxCommandsPerSecond = register(new NumberSetting<>("Max Commands Per Second",
        "Most commands pastes send a second, so the server does not kick you for too many packets. 0 picks it from the server: fast on vanilla and single player, 400 on Paper, Spigot and proxies, and less after a kick", 0, 0, 5000));
    public final NumberSetting<Integer> pasteLayers = register(new NumberSetting<>("Paste Layers Per Tick",
        "How many layers of the build a paste does each tick; 0 is automatic, as fast as OP Commands Per Tick allows. OP Blocks Per Tick still caps it", 0, 0, 64));
    public final BooleanSetting pasteFar = register(new BooleanSetting("Paste Out Of Render",
        "Paste the parts beyond your render distance too: the server loads those chunks with /forceload for the fills, then lets them go. Those parts cannot be undone", true));
    /** What goes before a paste: nothing, the plants and trees in the box, or everything in it. */
    public enum ClearFirst { OFF, PLANTS, EVERYTHING }

    public final EnumSetting<ClearFirst> clearFirst = register(new EnumSetting<>("Clear First",
        "Before an OP paste, take away what is in the build's box: Plants (trees, leaves, grass, flowers, vines, snow; terrain and water stay) or Everything (the schematic's air is pasted too)",
        ClearFirst.PLANTS));
    public final BooleanSetting pasteAir = register(new BooleanSetting("Paste Air",
        "Paste the schematic's empty space too, clearing whatever is in the way, as a structure paste does", false));

    private Placement placement;
    private Path file;

    /** Blocks to place near you, nearest first, and blocks of the wrong kind. */
    private List<BlockPos> ghosts = List.of();
    private List<BlockPos> wrong = List.of();
    private int scanTicks;

    /** The whole build, a slice at a time: how many of each palette entry are already right. */
    private int[] totals = new int[0], correct = new int[0], correctSoFar = new int[0];
    private int scanX, scanY, scanZ;
    private boolean scannedOnce;

    /** For the self-test: what the printer tried and what came of it. */
    public int debugTried, debugNoItem, debugNoClick, debugGaveUp, debugPlaced, debugAlign;

    /** Spots with no click that places them yet (nothing beside them), and until when to leave them. */
    private final Map<BlockPos, Long> unplaceable = new HashMap<>();
    /** Placed blocks still to be clicked into shape: a repeater's delay, a comparator's mode. */
    private final java.util.ArrayDeque<BlockPos> toAdjust = new java.util.ArrayDeque<>();
    private int adjustWait;
    private long tickCount;

    private PlaceSolver.Plan pending;
    private BlockPos pendingPos;
    private int pendingTicks, printerWait;

    public Hologram() {
        super("Hologram", "Shows a schematic as a hologram with its materials, and helps you build it", Category.RENDER);
        INSTANCE = this;
        layer.visibleWhen(() -> layers.getValue() != Layers.ALL && !layerFollows.get());
        layerFollows.visibleWhen(() -> layers.getValue() != Layers.ALL);
        printerMode.visibleWhen(printer::get);
        refill.visibleWhen(() -> printer.get() && printerMode.getValue() != PrintMode.OP);
        printerDelay.visibleWhen(() -> printer.get() && printerMode.getValue() == PrintMode.NORMAL);
        opRate.visibleWhen(() -> printer.get() && printerMode.getValue() == PrintMode.OP);
        opBlocks.visibleWhen(() -> printer.get() && printerMode.getValue() == PrintMode.OP);
    }

    // -- Loading and placing ------------------------------------------------------------------------

    public Placement placement() { return placement; }
    public Path file() { return file; }

    /** Reads a schematic and places it with its corner at {@code at}. Returns an error, or null. */
    public String load(Path path, BlockPos at) {
        try {
            Schematic s = SchematicReader.read(path);
            setPlacement(new Placement(s, at, Rotation.NONE, false));
            file = path;
            String note = s.unknownBlocks().isEmpty() ? "" : " (" + s.unknownBlocks().size() + " unknown block types left out)";
            InkyClient.NOTIFICATIONS.push("Hologram: " + s.name() + ", " + s.sizeX() + "x" + s.sizeY() + "x" + s.sizeZ()
                + ", " + s.solidCount() + " blocks" + note, true);
            if (!isEnabled()) enable();
            return null;
        } catch (Exception e) {
            InkyClient.LOG.warn("Could not read schematic {}", path, e);
            return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
    }

    public void setPlacement(Placement p) {
        placement = p;
        refiller.cancel();
        pastePlan = null;
        pastedFor = null;
        pasteDeferred.clear();
        farPaster.clear();
        unplaceable.clear();
        toAdjust.clear();
        ghosts = List.of();
        wrong = List.of();
        pending = null;
        int n = p == null ? 0 : p.schematic().palette().length;
        totals = new int[n];
        correct = new int[n];
        correctSoFar = new int[n];
        scanX = scanY = scanZ = 0;
        scannedOnce = false;
        rescanning = false;
        rescanResult = null;
        missingMarks = List.of();
        fixing = false;
        rescanAt = 0;
        if (p != null) countTotals();
        scanTicks = 99;
    }

    public void clear() {
        setPlacement(null);
        file = null;
    }

    private void countTotals() {
        Schematic s = placement.schematic();
        for (int sy = 0; sy < (s.sizeY() + 15) >> 4; sy++)
            for (int sz = 0; sz < (s.sizeZ() + 15) >> 4; sz++)
                for (int sx = 0; sx < (s.sizeX() + 15) >> 4; sx++) {
                    if (!s.sectionHasBlocks(sx, sy, sz)) continue;
                    for (int y = sy << 4; y < Math.min(s.sizeY(), (sy + 1) << 4); y++)
                        for (int z = sz << 4; z < Math.min(s.sizeZ(), (sz + 1) << 4); z++)
                            for (int x = sx << 4; x < Math.min(s.sizeX(), (sx + 1) << 4); x++) totals[s.paletteIndex(x, y, z)]++;
                }
    }

    @Override public void onWorldChanged() { GhostRender.clearCache(); pending = null; }

    // -- Scanning -----------------------------------------------------------------------------------

    public void onEvent(TickEvent event) {
        if (mc.player != null && mc.level != null && placement == null) sendUndo(); // after Remove, an undo still finishes
        if (mc.player == null || mc.level == null || placement == null) return;
        tickCount++;
        if (dev.inky.client.schematic.CommandPacer.takeResetOverride()) {
            maxCommandsPerSecond.setValue(0);
            InkyClient.CONFIG.markDirty();
        }
        dev.inky.client.schematic.CommandPacer.setOverride(maxCommandsPerSecond.asInt());
        sendPaste();
        sendUndo();
        // A placement waiting for the server to have its look keeps asking for it every tick.
        if (pending != null) finishPending();
        adjustPlaced();
        scanProgress();
        pruneMissingMarks();
        if (rescanAt > 0 && tickCount >= rescanAt) {
            rescanAt = 0;
            rescan();
        }
        if (++scanTicks >= 5) {
            scanTicks = 0;
            scanNear();
        }
        if (tickCount % 20 == 0) findChestHints();
        if (easyPlace.get()) easyPlace();
        if (refiller.busy()) {
            if (printer.get()) refiller.tick(); else refiller.cancel();
        } else if (printer.get()) {
            printer();
        }
    }

    /** True for a layer shown under the Layers setting. */
    private boolean layerShown(int worldY) {
        if (layers.getValue() == Layers.ALL) return true;
        int l = layerFollows.get() ? mc.player.getBlockY() - placement.origin().getY() : layer.asInt();
        int y = worldY - placement.origin().getY();
        return layers.getValue() == Layers.ONE_LAYER ? y == l : y <= l;
    }

    /** What is near you: blocks still to place and blocks of the wrong kind, nearest first. */
    private void scanNear() {
        BlockPos me = mc.player.blockPosition();
        int r = range.asInt();
        BlockPos min = placement.origin(), max = placement.maxCorner();
        int x0 = Math.max(min.getX(), me.getX() - r), x1 = Math.min(max.getX(), me.getX() + r);
        int y0 = Math.max(min.getY(), me.getY() - r), y1 = Math.min(max.getY(), me.getY() + r);
        int z0 = Math.max(min.getZ(), me.getZ() - r), z1 = Math.min(max.getZ(), me.getZ() + r);
        List<BlockPos> toPlace = new ArrayList<>(), bad = new ArrayList<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        long rSq = (long) r * r;
        for (int y = y0; y <= y1; y++) {
            if (!layerShown(y)) continue;
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) {
                    pos.set(x, y, z);
                    if (pos.distSqr(me) > rSq) continue;
                    BlockState wanted = placement.stateAt(pos);
                    if (wanted.isAir() || StateMatch.placedWithOtherHalf(wanted)) continue;
                    if (!mc.level.isLoaded(pos)) continue;
                    BlockState there = mc.level.getBlockState(pos);
                    if (StateMatch.matches(there, wanted)) continue;
                    if (there.isAir() || there.canBeReplaced()) toPlace.add(pos.immutable());
                    else bad.add(pos.immutable());
                }
            }
        }
        java.util.Comparator<BlockPos> nearest = java.util.Comparator.comparingDouble(p -> p.distSqr(me));
        toPlace.sort(nearest);
        bad.sort(nearest);
        ghosts = toPlace.size() > maxGhosts.asInt() ? toPlace.subList(0, maxGhosts.asInt()) : toPlace;
        wrong = bad.size() > 2000 ? bad.subList(0, 2000) : bad;
    }

    // -- Rescan -------------------------------------------------------------------------------------

    /** Most spots a rescan marks. */
    private static final int MISSING_KEPT = 20_000;

    /** What a rescan found: every spot not right, and why, by what should be there and what is. */
    public record RescanResult(int missing, int wrong, int notLoaded, List<String> reasons) {}

    private boolean rescanning;
    private final List<BlockPos> rescanSpots = new ArrayList<>();
    private final Map<String, Integer> rescanReasons = new HashMap<>();
    private int rescanMissing, rescanWrong, rescanUnloaded;
    private RescanResult rescanResult;
    /** Spots the last rescan found not right, still not right, outlined until fixed or hidden. */
    private List<BlockPos> missingMarks = List.of();

    public boolean rescanning() { return rescanning; }
    public RescanResult rescanResult() { return rescanResult; }
    public int missingMarks() { return missingMarks.size(); }
    public void hideMissing() { missingMarks = List.of(); }

    /** How far a rescan is, 0 to 1. */
    public double rescanProgress() {
        if (placement == null) return 0;
        return (scanY + (scanZ + scanX / (double) Math.max(1, placement.schematic().sizeX())) / placement.schematic().sizeZ())
            / placement.schematic().sizeY();
    }

    /**
     * Looks over the whole build again, from the bottom, ten times as fast as the check that runs all
     * along, and forgets the spots the printer had given up on. When done it says what is not right
     * and why (grass that turned to dirt, leaves that decayed, a block of the wrong kind), and
     * outlines every such spot through walls so they can be found.
     */
    public void rescan() {
        if (placement == null) return;
        scanX = scanY = scanZ = 0;
        java.util.Arrays.fill(correctSoFar, 0);
        rescanning = true;
        rescanSpots.clear();
        rescanReasons.clear();
        rescanMissing = rescanWrong = rescanUnloaded = 0;
        unplaceable.clear();
        opSent.clear();
        scanTicks = 99;
        InkyClient.NOTIFICATIONS.push("Hologram: rescanning " + placement.schematic().name(), false);
    }

    /** During a rescan: a spot that is not as the schematic has it. */
    private void noteWrongSpot(BlockPos pos, BlockState wanted, BlockState there) {
        boolean empty = there.isAir() || there.canBeReplaced();
        if (empty) rescanMissing++; else rescanWrong++;
        if (rescanSpots.size() < MISSING_KEPT) rescanSpots.add(pos.immutable());
        String want = wanted.getBlock().getName().getString();
        String why = there.isAir() ? want + " is gone" : want + " is " + there.getBlock().getName().getString();
        rescanReasons.merge(why, 1, Integer::sum);
    }

    private void finishRescan() {
        rescanning = false;
        List<String> reasons = new ArrayList<>();
        rescanReasons.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
            .forEach(e -> reasons.add(e.getValue() + " " + e.getKey()));
        rescanResult = new RescanResult(rescanMissing, rescanWrong, rescanUnloaded, reasons);
        missingMarks = new ArrayList<>(rescanSpots);
        String summary = rescanMissing + rescanWrong == 0 ? "everything loaded is right"
            : rescanMissing + " missing, " + rescanWrong + " wrong" + (reasons.isEmpty() ? "" : "; most: " + reasons.get(0));
        InkyClient.NOTIFICATIONS.push("Hologram: rescan done, " + Math.round(progress() * 100) + "% built, " + summary
            + (rescanUnloaded > 0 ? "; " + rescanUnloaded + " not loaded, go closer to check them" : ""), true);
        InkyClient.LOG.info("[Hologram] rescan: {} missing, {} wrong, {} not loaded; {}", rescanMissing, rescanWrong, rescanUnloaded,
            reasons.subList(0, Math.min(6, reasons.size())));
    }

    private boolean fixing;
    private long rescanAt;

    /** True while a Fix is going out. */
    public boolean fixing() { return fixing && pasting(); }

    /**
     * Fixes every spot the last rescan marked: each is set to what the schematic has there with
     * commands (runs of the same block along a row as one fill), as an operator. It goes out like a
     * paste, so it can be stopped and undone, and a rescan runs after it to check.
     */
    public void fixMarked() {
        if (placement == null || mc.player == null) return;
        if (missingMarks.isEmpty()) {
            InkyClient.NOTIFICATIONS.push("Hologram: nothing marked to fix; rescan first", false);
            return;
        }
        if (!isOperator()) {
            InkyClient.NOTIFICATIONS.push("Hologram: fixing needs operator permission here. The printer can place the missing ones; wrong ones have to be broken first", false);
            return;
        }
        if (pasting() || undoing()) {
            InkyClient.NOTIFICATIONS.push("Hologram: wait for the paste or undo going now, or stop it", false);
            return;
        }
        List<BlockPos> spots = new ArrayList<>(missingMarks);
        spots.sort(java.util.Comparator.<BlockPos>comparingInt(BlockPos::getY).thenComparingInt(BlockPos::getZ).thenComparingInt(BlockPos::getX));
        List<dev.inky.client.schematic.PastePlanner.Box> boxes = new ArrayList<>();
        dev.inky.client.schematic.PastePlanner.Box run = null;
        for (BlockPos p : spots) {
            BlockState want = placement.stateAt(p);
            if (want.isAir() || StateMatch.technical(want)) continue;
            want = StateMatch.forPasting(want);
            if (run != null && run.y0() == p.getY() && run.z0() == p.getZ() && run.x1() + 1 == p.getX() && run.state() == want) {
                run = new dev.inky.client.schematic.PastePlanner.Box(run.x0(), run.y0(), run.z0(), p.getX(), run.y1(), run.z1(), want);
                boxes.set(boxes.size() - 1, run);
            } else {
                run = new dev.inky.client.schematic.PastePlanner.Box(p.getX(), p.getY(), p.getZ(), p.getX(), p.getY(), p.getZ(), want);
                boxes.add(run);
            }
        }
        pasteGeneration++;
        pastedFor = placement;
        pastePlan = boxes;
        pasteDeferred.clear();
        farPaster.clear();
        pasteIndex = 0;
        pasteCommands = 0;
        pasteBlocks = 0;
        pasteStarted = System.currentTimeMillis();
        toldWaiting = false;
        planProgress = -1;
        fixing = true;
        InkyClient.NOTIFICATIONS.push("Hologram: fixing " + spots.size() + " blocks in " + boxes.size() + " commands", false);
    }

    /** Every so often: marks that are right now are dropped. */
    private void pruneMissingMarks() {
        if (missingMarks.isEmpty() || tickCount % 10 != 0) return;
        List<BlockPos> still = new ArrayList<>(missingMarks.size());
        for (BlockPos p : missingMarks) {
            if (!mc.level.isLoaded(p) || !StateMatch.matches(mc.level.getBlockState(p), placement.stateAt(p))) still.add(p);
        }
        if (still.size() != missingMarks.size()) missingMarks = still;
    }

    /** The whole build, 40 000 blocks a tick (400 000 while rescanning), to count what is already right. */
    private void scanProgress() {
        Schematic s = placement.schematic();
        int budget = rescanning ? 400_000 : 40_000;
        BlockPos.MutableBlockPos world = new BlockPos.MutableBlockPos();
        while (budget > 0) {
            if (s.sectionHasBlocks(scanX >> 4, scanY >> 4, scanZ >> 4)) {
                int id = s.paletteIndex(scanX, scanY, scanZ);
                if (id != 0) {
                    BlockPos w = placement.toWorld(scanX, scanY, scanZ);
                    world.set(w);
                    BlockState want = placement.placedState(id);
                    if (!mc.level.isLoaded(world)) {
                        if (rescanning && !StateMatch.placedWithOtherHalf(want)) rescanUnloaded++;
                    } else {
                        BlockState there = mc.level.getBlockState(world);
                        if (StateMatch.matches(there, want)) correctSoFar[id]++;
                        else if (rescanning && !StateMatch.placedWithOtherHalf(want) && !want.isAir()) noteWrongSpot(world, want, there);
                    }
                }
                budget--;
            } else {
                // Jump to the end of an empty section.
                scanX = (scanX | 15);
                budget -= 16;
            }
            if (++scanX >= s.sizeX()) {
                scanX = 0;
                if (++scanZ >= s.sizeZ()) {
                    scanZ = 0;
                    if (++scanY >= s.sizeY()) {
                        scanY = 0;
                        System.arraycopy(correctSoFar, 0, correct, 0, correct.length);
                        java.util.Arrays.fill(correctSoFar, 0);
                        scannedOnce = true;
                        if (rescanning) finishRescan();
                    }
                }
            }
        }
    }

    // -- Materials ----------------------------------------------------------------------------------

    /** One line of the materials list. */
    public record Material(Item item, int needed, int placed, int carried, int inChests) {
        public int stillToPlace() { return Math.max(0, needed - placed); }
        public int short_() { return Math.max(0, stillToPlace() - carried); }
        /** Short, and not in any chest you have opened either: this has to be found or made. */
        public int toFind() { return Math.max(0, short_() - inChests); }
    }

    /** Everything the build takes, most still needed first. */
    public List<Material> materials() {
        if (placement == null) return List.of();
        Map<Item, int[]> byItem = new LinkedHashMap<>();
        BlockState[] palette = placement.schematic().palette();
        for (int i = 1; i < palette.length; i++) {
            BlockState state = placement.placedState(i);
            if (totals[i] == 0 || state.isAir() || StateMatch.placedWithOtherHalf(state)) continue;
            Item item = StateMatch.itemFor(state);
            if (item == Items.AIR) continue;
            int per = StateMatch.itemCount(state);
            int[] c = byItem.computeIfAbsent(item, k -> new int[2]);
            c[0] += totals[i] * per;
            c[1] += (scannedOnce ? correct[i] : 0) * per;
        }
        Map<Item, Integer> carried = carriedItems();
        Map<Item, Integer> stored = dev.inky.client.schematic.ContainerMemory.totals(mc, CHEST_RANGE);
        List<Material> out = new ArrayList<>();
        byItem.forEach((item, c) -> out.add(new Material(item, c[0], c[1], carried.getOrDefault(item, 0), stored.getOrDefault(item, 0))));
        out.sort(java.util.Comparator.comparingInt(Material::stillToPlace).reversed());
        return out;
    }

    /** How far away a remembered chest still counts for the materials list. */
    public static final double CHEST_RANGE = 256;

    /** Remembered chests near you with something the build is short of, and what; updated with the scan. */
    public record ChestHint(BlockPos pos, List<Item> items) {}
    private List<ChestHint> chestHintList = List.of();

    public List<ChestHint> chestHints() { return chestHintList; }

    private void findChestHints() {
        Map<Item, Integer> shortOf = new HashMap<>();
        for (Material m : materials()) if (m.short_() > 0) shortOf.put(m.item(), m.short_());
        List<ChestHint> out = new ArrayList<>();
        if (!shortOf.isEmpty()) {
            for (var s : dev.inky.client.schematic.ContainerMemory.near(mc, CHEST_RANGE)) {
                List<Item> has = new ArrayList<>();
                for (Item item : shortOf.keySet()) if (s.count(item) > 0) has.add(item);
                if (!has.isEmpty()) out.add(new ChestHint(s.pos(), has));
            }
        }
        chestHintList = out;
    }

    /** What you carry, counting what is inside shulker boxes and bundles in your inventory. */
    private Map<Item, Integer> carriedItems() {
        Map<Item, Integer> out = new HashMap<>();
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty()) continue;
            out.merge(stack.getItem(), stack.getCount(), Integer::sum);
            var contents = stack.get(DataComponents.CONTAINER);
            if (contents != null) contents.nonEmptyItemCopyStream().forEach(s -> out.merge(s.getItem(), s.getCount(), Integer::sum));
            var bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
            if (bundle != null) bundle.itemCopyStream().forEach(s -> out.merge(s.getItem(), s.getCount(), Integer::sum));
        }
        return out;
    }

    /** Blocks placed right over all blocks, 0 to 1, once the whole build has been looked at. */
    public double progress() {
        long all = 0, done = 0;
        BlockState[] palette = placement == null ? new BlockState[0] : placement.schematic().palette();
        for (int i = 1; i < palette.length; i++) {
            if (StateMatch.placedWithOtherHalf(placement.placedState(i))) continue;
            all += totals[i];
            done += correct[i];
        }
        return all == 0 || !scannedOnce ? 0 : (double) done / all;
    }

    // -- Easy Place and the printer -----------------------------------------------------------------

    /** The ghost block the crosshair is on, within reach and not behind a real block, or null. */
    public BlockPos lookedAtGhost() {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getViewVector(1f);
        double reach = mc.player.blockInteractionRange();
        var clip = mc.level.clip(new net.minecraft.world.level.ClipContext(eye, eye.add(look.scale(reach)),
            net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
        double limit = clip.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? reach : clip.getLocation().distanceTo(eye) + 0.01;
        BlockPos last = null;
        for (double d = 0.05; d <= limit; d += 0.05) {
            BlockPos p = BlockPos.containing(eye.add(look.scale(d)));
            if (p.equals(last)) continue;
            last = p;
            if (!placement.contains(p) || !layerShown(p.getY())) continue;
            BlockState wanted = placement.stateAt(p);
            if (StateMatch.placedWithOtherHalf(wanted)) continue;
            if (StateMatch.needsPlacing(mc.level.getBlockState(p), wanted)) return p;
        }
        return null;
    }

    /** Right click on a ghost block: place the schematic's block there, exactly. */
    private void easyPlace() {
        if (mc.gui.screen() != null || pending != null) return;
        if (!mc.options.keyUse.isDown()) return;
        BlockPos target = lookedAtGhost();
        if (target == null) return;
        // Taken before the game reads the key, so the click does not also place a normal block.
        while (mc.options.keyUse.consumeClick()) { }
        BlockState wanted = placement.stateAt(target);
        Item need = StateMatch.itemFor(wanted);
        ItemStack held = mc.player.getMainHandItem();
        if (!held.is(need)) {
            int slot = InventoryUtil.findItemHotbar(need);
            if (slot < 0) {
                InkyClient.NOTIFICATIONS.push("Hologram: this needs " + new ItemStack(need).getHoverName().getString(), false);
                return;
            }
            InventoryUtil.switchToSlot(slot);
            held = mc.player.getInventory().getItem(slot);
        }
        start(target, wanted, held);
    }

    /** Places what it can, lowest layer first, in the chosen mode. */
    private void printer() {
        if (mc.gui.screen() != null) return;
        PrintMode mode = printerMode.getValue();
        if (mode == PrintMode.OP) {
            if (isOperator()) {
                // The whole build at once first; after that, only what is still not right.
                if (pastedFor != placement) { paste(); return; }
                if (pastePlan == null) printOp();
                return;
            }
            if (!warnedNoOp) {
                warnedNoOp = true;
                InkyClient.NOTIFICATIONS.push("Hologram: OP mode needs operator permission here; printing normally", false);
            }
            mode = PrintMode.NORMAL;
        }
        if (mode == PrintMode.LEGIT) { printLegit(); return; }
        if (pending != null) return;
        if (printerWait > 0) { printerWait--; return; }
        double reach = mc.player.blockInteractionRange();
        java.util.Set<Item> missing = new java.util.LinkedHashSet<>();
        for (BlockPos p : bottomUpInReach(reach)) {
            BlockState wanted = placement.stateAt(p);
            debugTried++;
            int slot = InventoryUtil.findItemHotbar(StateMatch.itemFor(wanted));
            if (slot < 0) { debugNoItem++; if (StateMatch.itemFor(wanted) != Items.AIR) missing.add(StateMatch.itemFor(wanted)); continue; }
            InventoryUtil.switchToSlot(slot);
            if (start(p, wanted, mc.player.getInventory().getItem(slot))) {
                printerWait = printerDelay.asInt();
                return;
            }
        }
        if (!missing.isEmpty()) askRefill(missing, false);
    }

    private final dev.inky.client.schematic.PrinterRefill refiller = new dev.inky.client.schematic.PrinterRefill();

    public dev.inky.client.schematic.PrinterRefill refiller() { return refiller; }

    /** Nothing in reach could be placed for want of items in the hotbar: get some there. */
    private void askRefill(java.util.Set<Item> missing, boolean legitMode) {
        if (!refill.get()) return;
        Map<Item, Integer> shortOf = new HashMap<>();
        java.util.Set<Item> needed = new java.util.HashSet<>();
        for (Material m : materials()) {
            needed.add(m.item());
            if (m.short_() > 0) shortOf.put(m.item(), m.short_());
        }
        if (refiller.start(missing, shortOf, needed, legitMode, Math.min(legitMode ? 4.5 : 6, mc.player.blockInteractionRange()))) {
            printerWait = legitMode ? 6 + human.nextInt(6) : 2;
            legitWait = printerWait;
        }
    }

    /** Blocks still to place within reach, lowest first and nearest first within a layer. */
    private List<BlockPos> bottomUpInReach(double reach) {
        Vec3 eye = mc.player.getEyePosition();
        double r = (reach + 0.5) * (reach + 0.5);
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : ghosts) {
            if (p.distToCenterSqr(eye) > r) continue;
            if (!StateMatch.needsPlacing(mc.level.getBlockState(p), placement.stateAt(p))) continue;
            Long until = unplaceable.get(p);
            if (until != null && until > tickCount) continue;
            out.add(p);
        }
        out.sort(java.util.Comparator.<BlockPos>comparingInt(BlockPos::getY).thenComparingDouble(p -> p.distToCenterSqr(eye)));
        return out;
    }

    private boolean warnedNoOp;

    private boolean isOperator() {
        return mc.player.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER);
    }

    // -- Legit: turning your view and placing like a player ---------------------------------------

    private PlaceSolver.Plan legitPlan;
    private BlockPos legitPos;
    private int legitWait, legitTicks;
    private final java.util.Random human = new java.util.Random();

    /**
     * One block at a time: only what you can see and reach from where you stand, turning your real
     * view to the spot at a hand's speed, with a player's pause between blocks. Nothing is aimed
     * silently, so the server sees the look a player would have.
     */
    private void printLegit() {
        if (legitWait > 0) { legitWait--; return; }
        if (legitPlan == null) {
            double reach = Math.min(4.5, mc.player.blockInteractionRange());
            java.util.Set<Item> missing = new java.util.LinkedHashSet<>();
            for (BlockPos p : bottomUpInReach(reach)) {
                BlockState wanted = placement.stateAt(p);
                debugTried++;
                int slot = InventoryUtil.findItemHotbar(StateMatch.itemFor(wanted));
                if (slot < 0) { debugNoItem++; if (StateMatch.itemFor(wanted) != Items.AIR) missing.add(StateMatch.itemFor(wanted)); continue; }
                PlaceSolver.Plan plan = PlaceSolver.solveNatural(mc.player, p, wanted, mc.player.getInventory().getItem(slot), reach);
                if (plan == null) {
                    debugNoClick++;
                    unplaceable.put(p.immutable(), tickCount + 20);
                    continue;
                }
                if (mc.player.getInventory().getSelectedSlot() != slot) {
                    InventoryUtil.switchToSlot(slot);
                    legitWait = 2 + human.nextInt(3); // switching takes a moment, as it does by hand
                }
                legitPlan = plan;
                legitPos = p;
                legitTicks = 0;
                return;
            }
            if (!missing.isEmpty()) askRefill(missing, true);
            return;
        }
        // Turn towards the spot: fast at first, slowing as it gets close, with a little unsteadiness.
        float yaw = mc.player.getYRot(), pitch = mc.player.getXRot();
        float dy = net.minecraft.util.Mth.wrapDegrees(legitPlan.yaw() - yaw), dp = legitPlan.pitch() - pitch;
        float dist = (float) Math.sqrt(dy * dy + dp * dp);
        if (dist > 1.5f && ++legitTicks < 40) {
            float step = Math.min(dist, 6f + dist * 0.35f + human.nextFloat() * 3f);
            mc.player.setYRot(yaw + dy / dist * step);
            mc.player.setXRot(net.minecraft.util.Mth.clamp(pitch + dp / dist * step, -90f, 90f));
            return;
        }
        if (legitTicks >= 40) { legitPlan = null; return; } // never got there: pick again next time
        // The last turn is only known to the server once this tick's movement goes out: click on the
        // next tick, where the look it already has lands on the face. Clicking the same tick is what
        // an anti-cheat sees as a placement made with the old look.
        RotationManager rm = RotationManager.INSTANCE;
        BlockHitResult clickAt = PlaceSolver.lookLandsOn(mc.player, legitPlan, rm.serverYaw(), rm.serverPitch(), Math.min(4.5, mc.player.blockInteractionRange()));
        if (clickAt == null) {
            if (++legitTicks >= 40) legitPlan = null;
            return;
        }
        BlockPos pos = legitPos;
        legitPlan = null;
        BlockState wanted = placement.stateAt(pos);
        if (!StateMatch.needsPlacing(mc.level.getBlockState(pos), wanted)) return;
        debugPlaced++;
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, clickAt);
        mc.player.swing(InteractionHand.MAIN_HAND);
        if (wanted.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.DELAY)
                || wanted.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.MODE_COMPARATOR)) {
            toAdjust.add(pos);
        }
        // A player's pace, and now and then a longer pause.
        legitWait = 4 + human.nextInt(5) + (human.nextInt(12) == 0 ? 10 + human.nextInt(15) : 0);
    }

    // -- Paste: the whole build at once, as an operator ---------------------------------------------

    private volatile List<dev.inky.client.schematic.PastePlanner.Box> pastePlan;
    private Placement pastedFor;
    private volatile double planProgress = -1;
    private int pasteIndex, pasteCommands;
    private boolean toldWaiting;
    private long pasteBlocks, pasteStarted;
    private final java.util.ArrayDeque<dev.inky.client.schematic.PastePlanner.Box> pasteDeferred = new java.util.ArrayDeque<>();

    /**
     * Pastes the whole placement with commands: worked out as the fewest boxes (PastePlanner) off the
     * game thread, then sent as fast as OP Commands Per Tick and OP Blocks Per Tick allow. Parts in
     * chunks that are not loaded wait until they are.
     */
    public void paste() {
        if (placement == null || mc.player == null) return;
        if (!isOperator()) {
            InkyClient.NOTIFICATIONS.push("Hologram: pasting needs operator permission on this server", false);
            return;
        }
        Placement target = placement;
        int generation = ++pasteGeneration;
        pastedFor = target;
        pastePlan = null;
        pasteDeferred.clear();
        farPaster.clear();
        planProgress = 0;
        boolean air = pasteAir.get() || clearFirst.getValue() == ClearFirst.EVERYTHING;
        // Plants and trees: worked out here, on the game thread, from the chunks the client has.
        List<dev.inky.client.schematic.PastePlanner.Box> clears = clearFirst.getValue() == ClearFirst.PLANTS
            ? dev.inky.client.schematic.ClearPlanner.plan(target, mc.level) : List.of();
        InkyClient.NOTIFICATIONS.push("Hologram: working out the paste for " + target.schematic().name()
            + (clears.isEmpty() ? "" : ", clearing plants and trees first"), false);
        Thread t = new Thread(() -> {
            try {
                var planned = dev.inky.client.schematic.PastePlanner.plan(target, air, pct -> planProgress = pct);
                List<dev.inky.client.schematic.PastePlanner.Box> boxes = new ArrayList<>(clears.size() + planned.size());
                boxes.addAll(clears); // before anything is built
                boxes.addAll(planned);
                mc.execute(() -> {
                    if (placement != target || pasteGeneration != generation) return; // moved, changed or stopped meanwhile
                    pastePlan = boxes;
                    pasteIndex = 0;
                    pasteCommands = 0;
                    pasteBlocks = 0;
                    pasteStarted = System.currentTimeMillis();
                    toldWaiting = false;
                    planProgress = -1;
                    InkyClient.LOG.info("[Hologram] paste of {}: {} commands for {} blocks, {} of them clearing plants first", target.schematic().name(), boxes.size(),
                        planned.stream().mapToLong(dev.inky.client.schematic.PastePlanner.Box::volume).sum(), clears.size());
                });
            } catch (Throwable e) {
                InkyClient.LOG.warn("[Hologram] could not work out the paste", e);
                mc.execute(() -> { planProgress = -1; pastedFor = null; });
            }
        }, "Inky paste planner");
        t.setDaemon(true);
        t.start();
    }

    private int pasteGeneration;

    /**
     * Stops a paste where it is: what went in stays in, and can still be undone. The OP printer is
     * switched off too, or it would carry on building the rest.
     */
    public void stopPaste() {
        if (!pasting()) return;
        pasteGeneration++;
        fixing = false;
        double done = pasteProgress();
        pastePlan = null;
        planProgress = -1;
        pasteDeferred.clear();
        dev.inky.client.schematic.CommandPacer.clear();
        farPaster.clear(); // lets go of any chunks it force-loaded
        if (printer.get() && printerMode.getValue() == PrintMode.OP) printer.setValue(false);
        InkyClient.NOTIFICATIONS.push("Hologram: paste stopped at " + Math.round(done * 100) + "%; what went in can be undone", false);
        InkyClient.LOG.info("[Hologram] paste stopped: {}", debugPaste());
    }

    /** Stops whatever is going out: a paste, an undo or a redo. */
    public void stop() {
        if (undoing()) stopUndo();
        else if (pasting()) stopPaste();
        else InkyClient.NOTIFICATIONS.push("Hologram: nothing to stop", false);
    }

    /** True while a paste is being worked out or sent. */
    public boolean pasting() {
        return planProgress >= 0 || pastePlan != null;
    }

    /** How far the paste is, 0 to 1, for the panel. */
    public double pasteProgress() {
        if (planProgress >= 0) return planProgress * 0.1; // planning is the first tenth
        var plan = pastePlan;
        if (plan == null || plan.isEmpty()) return 1;
        double near = pasteIndex / (double) plan.size();
        // Parts out of render go after, a region at a time: half the bar once there are any.
        if (farPaster.regionsLeft() > 0 || farPaster.regionsDone() > 0) near = (near + farPaster.progress()) / 2;
        return 0.1 + 0.9 * near;
    }

    /** Out-of-render regions still to paste, for the panel. */
    public int farRegionsLeft() { return farPaster.regionsLeft(); }

    /** Commands a tick may send when pasting by layers: many, but not a flood. */
    private static final int LAYER_COMMAND_CAP = 2000;

    private final dev.inky.client.schematic.FarPaster farPaster = new dev.inky.client.schematic.FarPaster(this::sendFar);

    private void sendPaste() {
        var plan = pastePlan;
        if (plan == null || placement != pastedFor || mc.getConnection() == null) return;
        int layers = pasteLayers.asInt();
        int commands = Math.min(layers > 0 ? LAYER_COMMAND_CAP : opRate.asInt(), dev.inky.client.schematic.CommandPacer.room());
        long blocks = opBlocks.asInt();
        // What was waiting for its chunk to load goes first, if it has.
        for (int n = pasteDeferred.size(); n > 0 && commands > 0 && blocks > 0; n--) {
            var box = pasteDeferred.poll();
            if (!loaded(box)) { pasteDeferred.add(box); continue; }
            send(box);
            commands--;
            blocks -= box.cost();
        }
        // By layers: everything starting in the next few layers goes this tick. The plan is bottom first.
        int layerTop = Integer.MAX_VALUE;
        boolean windowSet = layers <= 0;
        while (pasteIndex < plan.size() && commands > 0 && blocks > 0) {
            var box = plan.get(pasteIndex);
            if (!box.clears() && !windowSet) {
                layerTop = box.y0() + layers;
                windowSet = true;
            }
            if (!box.clears() && box.y0() >= layerTop) break;
            pasteIndex++;
            if (!loaded(box)) {
                // Out of render: the server has to load it; or wait for it, with that off.
                if (pasteFar.get()) farPaster.add(box); else pasteDeferred.add(box);
                continue;
            }
            send(box);
            commands--;
            blocks -= box.cost();
        }
        if (!farPaster.idle() && commands > 0 && blocks > 0) farPaster.tick(commands, blocks);
        if (!farPaster.idle()) return;
        if (pasteIndex >= plan.size() && !pasteDeferred.isEmpty() && !toldWaiting) {
            toldWaiting = true;
            InkyClient.NOTIFICATIONS.push("Hologram: pasted what is loaded; " + pasteDeferred.size()
                + " parts wait for their chunks. Move closer and they go in", true);
        }
        if (pasteIndex >= plan.size() && pasteDeferred.isEmpty()) {
            double seconds = (System.currentTimeMillis() - pasteStarted) / 1000.0;
            InkyClient.NOTIFICATIONS.push(fixing
                ? "Hologram: fixed " + pasteBlocks + " blocks; checking again"
                : String.format(java.util.Locale.ROOT, "Hologram: pasted %s, %d blocks in %d commands, %.1f s",
                    pastedFor.schematic().name(), pasteBlocks, pasteCommands, seconds), true);
            InkyClient.LOG.info("[Hologram] {} {} blocks in {} commands in {} s", fixing ? "fixed" : "pasted", pasteBlocks, pasteCommands, seconds);
            pastePlan = null;
            if (fixing) {
                fixing = false;
                rescanAt = tickCount + 20; // once the server's answers are in: check it took
            }
        }
    }

    private boolean loaded(dev.inky.client.schematic.PastePlanner.Box b) {
        return mc.level.isLoaded(new BlockPos(b.x0(), b.y0(), b.z0())) && mc.level.isLoaded(new BlockPos(b.x1(), b.y0(), b.z1()))
            && mc.level.isLoaded(new BlockPos(b.x0(), b.y0(), b.z1())) && mc.level.isLoaded(new BlockPos(b.x1(), b.y0(), b.z0()));
    }

    private void send(dev.inky.client.schematic.PastePlanner.Box box) {
        if (box.clears()) noteCleared(pastedFor, box);
        else note(pastedFor, box.x0(), box.y0(), box.z0(), box.x1(), box.y1(), box.z1(), box.state());
        dev.inky.client.schematic.CommandPacer.send(dev.inky.client.schematic.PastePlanner.command(box));
        pasteCommands++;
        if (box.clears()) return;
        pasteBlocks += box.volume();
        debugPlaced += (int) Math.min(Integer.MAX_VALUE, box.volume());
    }

    /** A fill out of render: sent as it is, since what it replaces cannot be seen to be noted. */
    private void sendFar(dev.inky.client.schematic.PastePlanner.Box box) {
        if (box.clears()) {
            // What it takes away out of render cannot be seen, so it cannot come back with an undo.
            noteSkipped(pastedFor, 0);
            dev.inky.client.schematic.CommandPacer.send(dev.inky.client.schematic.PastePlanner.command(box));
            pasteCommands++;
            return;
        }
        noteSkipped(pastedFor, box.volume());
        dev.inky.client.schematic.CommandPacer.send(dev.inky.client.schematic.PastePlanner.command(box));
        pasteCommands++;
        pasteBlocks += box.volume();
        debugPlaced += (int) Math.min(Integer.MAX_VALUE, box.volume());
    }

    /** For the self-test: the paste in numbers. */
    public String debugPaste() {
        return pasteCommands + " commands, " + pasteBlocks + " blocks, " + pasteDeferred.size() + " waiting for chunks, "
            + farPaster.regionsDone() + " far regions done, " + farPaster.regionsLeft() + " left";
    }

    // -- Undo and redo --------------------------------------------------------------------------------

    /** What each recent paste replaced, newest first; the last five are kept. */
    private final java.util.ArrayDeque<dev.inky.client.schematic.UndoRecord> undoStack = new java.util.ArrayDeque<>();
    /** What each undo replaced (the paste itself), so it can be put back again. */
    private final java.util.ArrayDeque<dev.inky.client.schematic.UndoRecord> redoStack = new java.util.ArrayDeque<>();
    private dev.inky.client.schematic.UndoRecord recording;
    private Placement recordingFor;
    private static final int UNDO_KEPT = 5;
    private volatile List<dev.inky.client.schematic.PastePlanner.Box> restorePlan;
    private volatile boolean restorePlanning;
    private final java.util.ArrayDeque<dev.inky.client.schematic.PastePlanner.Box> restoreDeferred = new java.util.ArrayDeque<>();
    private int restoreIndex;
    private long restoreBlocks;
    private String restoreName;
    private boolean restoreIsRedo;
    /** While an undo or redo goes out: what it replaces, which the other one then puts back. */
    private dev.inky.client.schematic.UndoRecord restoreCapture;

    /** Pastes that can be undone. */
    public int undoable() { return undoStack.size(); }

    /** Undos that can be redone. */
    public int redoable() { return redoStack.size(); }

    /** True while an undo or a redo is being worked out or sent. */
    public boolean undoing() { return restorePlan != null || restorePlanning; }

    /** True when what is going out is a redo. */
    public boolean redoing() { return undoing() && restoreIsRedo; }

    /**
     * Notes what stands in a box before a command fills it with {@code state}, into the record for
     * this placement (a new one the first time it is pasted to), so the paste can be undone.
     */
    private void note(Placement p, int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
        if (p == null || mc.level == null) return;
        recordFor(p);
        noteInto(recording, x0, y0, z0, x1, y1, z1, state);
    }

    /** A clearing fill: only the blocks it will take away are noted, so an undo puts back just those. */
    private void noteCleared(Placement p, dev.inky.client.schematic.PastePlanner.Box box) {
        if (p == null || mc.level == null) return;
        var filter = dev.inky.client.schematic.ClearPlanner.filter(box.replace());
        if (filter == null) return;
        recordFor(p);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = box.y0(); y <= box.y1(); y++)
            for (int z = box.z0(); z <= box.z1(); z++)
                for (int x = box.x0(); x <= box.x1(); x++) {
                    BlockState there = mc.level.getBlockState(pos.set(x, y, z));
                    if (filter.test().test(there)) recording.note(x, y, z, there, box.state());
                }
    }

    /** Blocks pasted out of render: counted in the record, since they cannot be put back. */
    private void noteSkipped(Placement p, long blocks) {
        if (p == null) return;
        recordFor(p);
        recording.skip(blocks);
    }

    /** The undo record for this placement's paste, new the first time it is pasted to. */
    private void recordFor(Placement p) {
        if (recordingFor != p || recording == null) {
            BlockPos o = p.origin();
            recording = new dev.inky.client.schematic.UndoRecord(p.schematic().name(), o.getX(), o.getY(), o.getZ(),
                p.placedSizeX(), p.schematic().sizeY(), p.placedSizeZ());
            recordingFor = p;
            undoStack.push(recording);
            while (undoStack.size() > UNDO_KEPT) undoStack.removeLast();
            redoStack.clear(); // a new paste: what was undone before it is not coming back over it
        }
    }

    private void noteInto(dev.inky.client.schematic.UndoRecord record, int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = y0; y <= y1; y++)
            for (int z = z0; z <= z1; z++)
                for (int x = x0; x <= x1; x++) record.note(x, y, z, mc.level.getBlockState(pos.set(x, y, z)), state);
    }

    /**
     * Puts back what the most recent paste replaced. A paste still going is stopped first, and the
     * OP printer is switched off so it does not paste the build straight back in.
     */
    public void undo() { restore(false); }

    /** Puts back the paste the last undo took away. */
    public void redo() { restore(true); }

    private void restore(boolean redo) {
        if (mc.player == null) return;
        String what = redo ? "redo" : "undo";
        var stack = redo ? redoStack : undoStack;
        if (undoing()) {
            InkyClient.NOTIFICATIONS.push("Hologram: an " + (restoreIsRedo ? "redo" : "undo") + " is going; stop it first (Stop in the menu, or .schem stop)", false);
            return;
        }
        if (stack.isEmpty()) {
            InkyClient.NOTIFICATIONS.push("Hologram: nothing to " + what, false);
            return;
        }
        if (!isOperator()) {
            InkyClient.NOTIFICATIONS.push("Hologram: " + what + " needs operator permission on this server", false);
            return;
        }
        var record = stack.pop();
        if (!redo && record == recording) {
            recording = null;
            recordingFor = null;
            // Whatever of the paste had not gone out yet stays out.
            pastePlan = null;
            pasteDeferred.clear();
            farPaster.clear();
        }
        if (printer.get() && printerMode.getValue() == PrintMode.OP) {
            printer.setValue(false);
            InkyClient.NOTIFICATIONS.push("Hologram: the OP printer is off, so it does not undo the " + what, false);
        }
        restoreName = record.name();
        restoreIsRedo = redo;
        restoreRecord = record;
        restoreCapture = record.blank();
        restorePlanning = true;
        int generation = ++restoreGeneration;
        InkyClient.NOTIFICATIONS.push("Hologram: " + (redo ? "redoing " : "undoing ") + record.name() + " (" + record.changed() + " blocks)", false);
        if (!redo && record.skipped() > 0) {
            InkyClient.NOTIFICATIONS.push("Hologram: " + record.skipped() + " blocks were pasted out of render, where what was there could not be seen; those stay", false);
        }
        Thread t = new Thread(() -> {
            var boxes = record.plan();
            mc.execute(() -> {
                if (restoreGeneration != generation) return; // stopped while being worked out
                restorePlan = boxes;
                restorePlanning = false;
                restoreIndex = 0;
                restoreBlocks = 0;
                restoreDeferred.clear();
            });
        }, "Inky undo planner");
        t.setDaemon(true);
        t.start();
    }

    private int restoreGeneration;
    /** The record an undo or redo is putting back, until it is done. */
    private dev.inky.client.schematic.UndoRecord restoreRecord;

    /**
     * Stops an undo or redo where it is. What it already put back can be taken back with the other
     * one (redo after a stopped undo), and what it had not reached yet goes back on its own list, so
     * pressing Undo again carries on from there.
     */
    public void stopUndo() {
        if (!undoing()) return;
        restoreGeneration++;
        boolean redo = restoreIsRedo;
        var sameStack = redo ? redoStack : undoStack;
        var otherStack = redo ? undoStack : redoStack;
        var plan = restorePlan;
        // What was not sent yet: a record of just that, to finish later.
        var rest = restoreRecord.blank();
        if (plan == null) {
            rest = restoreRecord; // still being worked out: nothing went out
        } else {
            for (int i = restoreIndex; i < plan.size(); i++) noteRest(rest, plan.get(i));
            for (var box : restoreDeferred) noteRest(rest, box);
        }
        if (rest.changed() > 0) sameStack.push(rest);
        if (restoreCapture != null && restoreCapture.changed() > 0) otherStack.push(restoreCapture);
        while (undoStack.size() > UNDO_KEPT) undoStack.removeLast();
        while (redoStack.size() > UNDO_KEPT) redoStack.removeLast();
        String what = redo ? "redo" : "undo";
        InkyClient.NOTIFICATIONS.push("Hologram: " + what + " stopped; " + restoreBlocks + " blocks done"
            + (rest.changed() > 0 ? ", press " + (redo ? "Redo" : "Undo") + " again to finish the other " + rest.changed() : ""), false);
        InkyClient.LOG.info("[Hologram] {} stopped: {} blocks done, {} left", what, restoreBlocks, rest.changed());
        restorePlan = null;
        restorePlanning = false;
        restoreDeferred.clear();
        restoreCapture = null;
        restoreRecord = null;
        dev.inky.client.schematic.CommandPacer.clear();
    }

    /** Notes a box not yet sent as still to put back: its cells, as the box would have made them. */
    private static void noteRest(dev.inky.client.schematic.UndoRecord rest, dev.inky.client.schematic.PastePlanner.Box box) {
        for (int y = box.y0(); y <= box.y1(); y++)
            for (int z = box.z0(); z <= box.z1(); z++)
                for (int x = box.x0(); x <= box.x1(); x++) rest.note(x, y, z, box.state(), null);
    }

    /** How far an undo or redo is, 0 to 1. */
    public double undoProgress() {
        var plan = restorePlan;
        return plan == null || plan.isEmpty() ? 0 : restoreIndex / (double) plan.size();
    }

    /**
     * Sends the undo or redo at the same pace as a paste. What each box replaces is noted too, so an
     * undo can be redone and a redo undone again.
     */
    private void sendUndo() {
        var plan = restorePlan;
        if (plan == null || mc.getConnection() == null) return;
        int commands = Math.min(opRate.asInt(), dev.inky.client.schematic.CommandPacer.room());
        long blocks = opBlocks.asInt();
        for (int n = restoreDeferred.size(); n > 0 && commands > 0 && blocks > 0; n--) {
            var box = restoreDeferred.poll();
            if (!loaded(box)) { restoreDeferred.add(box); continue; }
            sendRestore(box);
            commands--;
            blocks -= box.volume();
        }
        while (restoreIndex < plan.size() && commands > 0 && blocks > 0) {
            var box = plan.get(restoreIndex++);
            if (!loaded(box)) { restoreDeferred.add(box); continue; }
            sendRestore(box);
            commands--;
            blocks -= box.volume();
        }
        if (restoreIndex >= plan.size() && restoreDeferred.isEmpty()) {
            String done = restoreIsRedo ? "redone" : "undone";
            (restoreIsRedo ? undoStack : redoStack).push(restoreCapture);
            while (undoStack.size() > UNDO_KEPT) undoStack.removeLast();
            while (redoStack.size() > UNDO_KEPT) redoStack.removeLast();
            InkyClient.NOTIFICATIONS.push("Hologram: " + done + " " + restoreName + ", " + restoreBlocks + " blocks", true);
            InkyClient.LOG.info("[Hologram] {} {}: {} blocks in {} commands", done, restoreName, restoreBlocks, plan.size());
            restorePlan = null;
            restoreCapture = null;
            restoreRecord = null;
        }
    }

    private void sendRestore(dev.inky.client.schematic.PastePlanner.Box box) {
        noteInto(restoreCapture, box.x0(), box.y0(), box.z0(), box.x1(), box.y1(), box.z1(), box.state());
        dev.inky.client.schematic.CommandPacer.send(dev.inky.client.schematic.PastePlanner.command(box));
        restoreBlocks += box.volume();
    }

    // -- OP: commands ------------------------------------------------------------------------------

    private int opY, opZ;
    private final Map<Long, Long> opSent = new HashMap<>();

    /**
     * Builds with commands, a row at a time from the bottom layer up: each run of the same block
     * along a row is one fill, and "strict" places blocks exactly as given, without the block
     * updates that would pop a door's lower half off before its top is in. Blocks that normally come
     * with their other half (door tops, bed heads) are set too, since commands do not add them.
     */
    private void printOp() {
        BlockPos min = placement.origin(), max = placement.maxCorner();
        int budget = Math.min(opRate.asInt(), dev.inky.client.schematic.CommandPacer.room());
        if (budget <= 0) return;
        int rowsLeft = 64; // rows looked at a tick, so a nearly finished build does not stall the game
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (budget > 0 && rowsLeft-- > 0) {
            int y = min.getY() + opY, z = min.getZ() + opZ;
            int runStart = 0;
            BlockState runState = null;
            for (int x = min.getX(); x <= max.getX() + 1 && budget > 0; x++) {
                BlockState want = null;
                if (x <= max.getX()) {
                    pos.set(x, y, z);
                    BlockState w = placement.stateAt(pos);
                    Long sentAt = opSent.get(pos.asLong());
                    boolean recentlySent = sentAt != null && tickCount - sentAt < 40;
                    if (!w.isAir() && !StateMatch.technical(w) && w.getBlock() != net.minecraft.world.level.block.Blocks.MOVING_PISTON
                            && mc.level.isLoaded(pos) && !recentlySent && !StateMatch.matches(mc.level.getBlockState(pos), w)) {
                        want = w;
                    }
                }
                if (want != null && want == runState) continue; // the run goes on
                if (runState != null) {
                    sendFill(runStart, x - 1, y, z, runState);
                    budget--;
                }
                runState = want;
                runStart = x;
            }
            if (budget <= 0) break; // this row is not finished: carry on with it next tick
            if (++opZ > max.getZ() - min.getZ()) {
                opZ = 0;
                if (++opY > max.getY() - min.getY()) opY = 0;
            }
        }
        opSent.values().removeIf(t -> tickCount - t > 200);
    }

    private void sendFill(int x0, int x1, int y, int z, BlockState state) {
        state = StateMatch.forPasting(state);
        note(placement, x0, y, z, x1, y, z, state);
        String block = net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(state);
        String cmd = x0 == x1
            ? "setblock " + x0 + " " + y + " " + z + " " + block + " strict"
            : "fill " + x0 + " " + y + " " + z + " " + x1 + " " + y + " " + z + " " + block + " strict";
        dev.inky.client.schematic.CommandPacer.send(cmd);
        debugPlaced += x1 - x0 + 1;
        for (int x = x0; x <= x1; x++) opSent.put(BlockPos.asLong(x, y, z), tickCount);
    }

    /** Works out the click and starts turning to it; the block goes in once the server has the look. */
    private boolean start(BlockPos pos, BlockState wanted, ItemStack stack) {
        PlaceSolver.Plan plan = antiCheatSafe.get()
            ? PlaceSolver.solveNatural(mc.player, pos, wanted, stack, mc.player.blockInteractionRange())
            : PlaceSolver.solve(mc.player, pos, wanted, stack);
        if (plan == null) {
            debugNoClick++;
            unplaceable.put(pos.immutable(), tickCount + 40); // try again once something is built beside it
            if (!printer.get()) InkyClient.NOTIFICATIONS.push("Hologram: no block beside it to place " + stack.getHoverName().getString() + " against", false);
            return false;
        }
        pending = plan;
        pendingPos = pos;
        pendingTicks = 0;
        finishPending();
        return true;
    }

    /** Each tick while a placement waits: keep the look, and place once the server has it. */
    private void finishPending() {
        if (pending == null) return;
        RotationManager rm = RotationManager.INSTANCE;
        boolean aligned = rm.face(pending.yaw(), pending.pitch());
        if (debugAlign > 0) { debugAlign--; InkyClient.LOG.info("[align] want {} {} server has {} {} -> {}", pending.yaw(), pending.pitch(), rm.serverYaw(), rm.serverPitch(), aligned); }
        if (!aligned) {
            if (++pendingTicks > 10) { pending = null; debugGaveUp++; } // the look never went through: give up on this one
            return;
        }
        PlaceSolver.Plan plan = pending;
        // The click has to agree with the look the server already has, the way an anti-cheat checks it:
        // a placement sent with a look that misses the face is flagged and undone.
        BlockHitResult clickAt = plan.hit();
        if (antiCheatSafe.get()) {
            clickAt = PlaceSolver.lookLandsOn(mc.player, plan, rm.serverYaw(), rm.serverPitch(), mc.player.blockInteractionRange());
            if (clickAt == null) {
                if (++pendingTicks > 10) { pending = null; debugGaveUp++; }
                return;
            }
        }
        pending = null;
        debugPlaced++;
        BlockPos placedAt = pendingPos;
        BlockHitResult click = clickAt;
        rm.withServerRotation(mc.player, () -> {
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, click);
            mc.player.swing(InteractionHand.MAIN_HAND);
        });
        BlockState wanted = placement.stateAt(placedAt);
        if (wanted.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.DELAY)
                || wanted.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.MODE_COMPARATOR)) {
            toAdjust.add(placedAt);
        }
    }

    /**
     * Clicks a placed repeater or comparator until its delay or mode is the schematic's, one click
     * every few ticks so the server's answer is in before the next.
     */
    private void adjustPlaced() {
        if (toAdjust.isEmpty() || mc.gui.screen() != null) return;
        if (adjustWait > 0) { adjustWait--; return; }
        BlockPos pos = toAdjust.peek();
        BlockState there = mc.level.getBlockState(pos), wanted = placement == null ? null : placement.stateAt(pos);
        if (wanted == null) {
            toAdjust.clear();
            return;
        }
        if (there.isAir()) {
            adjustWait = 3; // the block is not in yet
            return;
        }
        int clicks = StateMatch.adjustClicks(there, wanted);
        if (clicks == 0 || mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(pos)) > mc.player.blockInteractionRange()) {
            toAdjust.poll();
            return;
        }
        // A click on the block itself: repeaters and comparators change on a plain right click.
        var hit = new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.4, 0), net.minecraft.core.Direction.UP, pos, false);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        mc.player.swing(InteractionHand.MAIN_HAND);
        adjustWait = 3;
    }

    // -- Drawing ------------------------------------------------------------------------------------

    /** Shows the save selection: the module draws it, so it is switched on. */
    public void showSelection() {
        if (!isEnabled()) enable();
    }

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null) return;
        Vec3 cam = ModuleManager.cameraPos();
        drawSelection(event, cam);
        if (placement == null) return;
        if (chestHints.get() && !chestHintList.isEmpty()) {
            List<AABB> chests = new ArrayList<>();
            for (ChestHint c : chestHintList) {
                if (c.pos().distToCenterSqr(mc.player.position()) > range.asInt() * range.asInt()) continue;
                chests.add(new AABB(c.pos()).inflate(0.03).move(-cam.x, -cam.y, -cam.z));
            }
            if (!chests.isEmpty()) RenderUtil.boxes(event.getCollector(), event.getPoseStack(), chests, 0.35f, 1f, 0.45f, 0.95f);
        }
        BlockPos min = placement.origin(), max = placement.maxCorner();
        RenderUtil.box(event.getCollector(), event.getPoseStack(),
            new AABB(min.getX(), min.getY(), min.getZ(), max.getX() + 1, max.getY() + 1, max.getZ() + 1).move(-cam.x, -cam.y, -cam.z),
            0.3f, 0.75f, 1f, 0.9f);

        // The lowest layer still to build is the one to work on: bright, and the rest fainter.
        int focusY = Integer.MAX_VALUE;
        if (nextLayer.get()) for (BlockPos p : ghosts) focusY = Math.min(focusY, p.getY());
        float bright = opacity.asFloat(), faint = nextLayer.get() ? bright * 0.35f : bright;
        int focusAlpha = Math.round(bright * 255) << 24, otherAlpha = Math.round(faint * 255) << 24;
        List<AABB> boxes = new ArrayList<>(), focusEdges = new ArrayList<>(), otherEdges = new ArrayList<>();
        for (BlockPos p : ghosts) {
            BlockState wanted = placement.stateAt(p);
            boolean focus = p.getY() == focusY || !nextLayer.get();
            AABB box = new AABB(p).move(-cam.x, -cam.y, -cam.z);
            if (GhostRender.hasModel(wanted)) {
                GhostRender.draw(event.getCollector(), event.getPoseStack(), wanted, p, cam, (focus ? focusAlpha : otherAlpha) | 0xFFFFFF, 0.98f);
            } else {
                boxes.add(box.deflate(0.1));
            }
            if (outlines.get()) (focus ? focusEdges : otherEdges).add(box.deflate(0.005));
        }
        if (!boxes.isEmpty()) {
            for (AABB b : boxes) RenderUtil.fill(event.getCollector(), event.getPoseStack(), b, 0.4f, 0.7f, 1f, bright * 0.6f);
        }
        if (!focusEdges.isEmpty()) RenderUtil.boxes(event.getCollector(), event.getPoseStack(), focusEdges, 0.45f, 0.85f, 1f, 0.95f);
        if (!otherEdges.isEmpty()) RenderUtil.boxes(event.getCollector(), event.getPoseStack(), otherEdges, 0.45f, 0.85f, 1f, 0.25f);

        // Wrong blocks: a faint red box, only near you by default, so terrain does not turn into a red grid.
        if (wrongBlocks.getValue() != WrongBlocks.OFF && !wrong.isEmpty()) {
            double nearSq = 8.5 * 8.5;
            List<AABB> red = new ArrayList<>();
            for (BlockPos p : wrong) {
                if (wrongBlocks.getValue() == WrongBlocks.NEAR && p.distToCenterSqr(mc.player.position()) > nearSq) continue;
                red.add(new AABB(p).inflate(0.005).move(-cam.x, -cam.y, -cam.z));
            }
            if (!red.isEmpty()) RenderUtil.boxes(event.getCollector(), event.getPoseStack(), red, 1f, 0.3f, 0.3f, 0.55f);
        }
        // What the last rescan found not right: orange, through walls, so every one can be found.
        if (!missingMarks.isEmpty()) {
            List<AABB> marks = new ArrayList<>();
            double far = 256 * 256;
            for (BlockPos p : missingMarks) {
                if (p.distToCenterSqr(cam) > far) continue;
                marks.add(new AABB(p).deflate(0.06).move(-cam.x, -cam.y, -cam.z));
                if (marks.size() >= 8000) break;
            }
            if (!marks.isEmpty()) RenderUtil.boxes(event.getCollector(), event.getPoseStack(), marks, 1f, 0.6f, 0.1f, 0.95f);
        }
        BlockPos aimed = easyPlace.get() ? lookedAtGhost() : null;
        if (aimed != null) {
            RenderUtil.box(event.getCollector(), event.getPoseStack(), new AABB(aimed).inflate(0.02).move(-cam.x, -cam.y, -cam.z), 1f, 1f, 1f, 1f);
        }
    }

    /** The box being picked to save: yellow, with its corners marked. */
    private void drawSelection(RenderWorldEvent event, Vec3 cam) {
        var c1 = dev.inky.client.schematic.WorldSaver.corner1();
        var c2 = dev.inky.client.schematic.WorldSaver.corner2();
        if (c1 != null) RenderUtil.box(event.getCollector(), event.getPoseStack(), new AABB(c1).inflate(0.02).move(-cam.x, -cam.y, -cam.z), 1f, 0.35f, 0.35f, 1f);
        if (c2 != null) RenderUtil.box(event.getCollector(), event.getPoseStack(), new AABB(c2).inflate(0.02).move(-cam.x, -cam.y, -cam.z), 0.35f, 0.55f, 1f, 1f);
        if (!dev.inky.client.schematic.WorldSaver.hasSelection()) return;
        BlockPos a = dev.inky.client.schematic.WorldSaver.min(), b = dev.inky.client.schematic.WorldSaver.max();
        RenderUtil.box(event.getCollector(), event.getPoseStack(),
            new AABB(a.getX(), a.getY(), a.getZ(), b.getX() + 1, b.getY() + 1, b.getZ() + 1).inflate(0.01).move(-cam.x, -cam.y, -cam.z),
            1f, 0.85f, 0.2f, 1f);
    }

    /** The materials list and progress, drawn with the HUD (HudLayer). */
    public void renderPanel(GuiGraphicsExtractor g) {
        if (!isEnabled() || placement == null || !materials.get() || mc.player == null || mc.gui.screen() != null) return;
        Font font = mc.font;
        List<Material> list = materials();
        int shown = Math.min(12, list.size());
        int w = 190, lineH = 11, h = 26 + shown * lineH;
        int x = 6, y = 34;
        Draw.shadow(g, x, y, w, h, 6, 5, 0x70000000);
        Draw.round(g, x, y, w, h, 6, 0x50FFFFFF);
        Draw.round(g, x + 1, y + 1, w - 2, h - 2, 5, 0xF0121218);
        Schematic s = placement.schematic();
        Draw.str(g, font, s.name(), x + 6, y + 5, Palette.TEXT_HI);
        String prog = rescanning ? "rescanning " + Math.round(rescanProgress() * 100) + "%" : undoing() ? (restoreIsRedo ? "redoing " : "undoing ") + Math.round(undoProgress() * 100) + "%"
            : pasting() ? "pasting " + Math.round(pasteProgress() * 100) + "%" + (farPaster.regionsLeft() > 0 ? ", far " + farPaster.regionsLeft() : "")
            : scannedOnce ? Math.round(progress() * 100) + "% built" : "checking...";
        Draw.str(g, font, prog, x + w - 6 - Draw.width(font, prog), y + 5, Palette.SUCCESS);
        int ly = y + 18;
        for (int i = 0; i < shown; i++) {
            Material m = list.get(i);
            g.pose().pushMatrix();
            g.pose().translate(x + 6, ly - 1);
            g.pose().scale(10 / 16f, 10 / 16f);
            g.item(new ItemStack(m.item()), 0, 0);
            g.pose().popMatrix();
            String name = new ItemStack(m.item()).getHoverName().getString();
            if (Draw.width(font, name) > 100) name = name.substring(0, Math.min(name.length(), 16)) + "…";
            Draw.str(g, font, name, x + 19, ly, Palette.TEXT_MID);
            String count = m.stillToPlace() == 0 ? "done" : m.stillToPlace() + (m.toFind() > 0 ? " (" + m.toFind() + " short)"
                : m.short_() > 0 ? " (in chests)" : "");
            Draw.str(g, font, count, x + w - 6 - Draw.width(font, count), ly, m.stillToPlace() == 0 ? Palette.SUCCESS : m.toFind() > 0 ? Palette.WARN : Palette.TEXT_HI);
            ly += lineH;
        }
    }

    @Override
    public String getInfo() {
        return placement == null ? null : placement.schematic().name();
    }
}
