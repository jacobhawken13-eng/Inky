package dev.inky.client.module.modules.render;

import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.RenderUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.TrappedChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Highlights containers through walls, as far out as the world is loaded.
 *
 * <p>Containers are block entities, and every loaded chunk keeps a list of its block entities. So
 * instead of scanning blocks (which capped the old range at 64), this reads those lists for each
 * chunk inside the range, which reaches the edge of your render distance at negligible cost.
 *
 * <p>Servers with anti-xray (Paper hides chests and ender chests by default) send a buried
 * container as stone. Two things still find them:
 * <ul>
 *   <li><b>Hidden.</b> The chunk packet lists block entities separately from the blocks. Where the
 *       server hides the block but still lists the container, the list says where it is.</li>
 *   <li><b>Remember.</b> A container you have seen stays marked when the server hides it again
 *       (a chunk sent anew, a plugin that only shows what you can see), until the block is
 *       broken.</li>
 * </ul>
 */
public class ChestESP extends Module {

    public final BooleanSetting chests   = register(new BooleanSetting("Chests", "Chests", true));
    public final BooleanSetting trapped  = register(new BooleanSetting("Trapped Chests", "Trapped chests", true));
    public final BooleanSetting barrels  = register(new BooleanSetting("Barrels", "Barrels", true));
    public final BooleanSetting shulkers = register(new BooleanSetting("Shulkers", "Shulker boxes", true));
    public final BooleanSetting enders   = register(new BooleanSetting("Ender Chests", "Ender chests", true));
    public final BooleanSetting fill     = register(new BooleanSetting("Fill", "Tint the box faces", false));
    public final BooleanSetting glow = register(new BooleanSetting("Glow",
        "Outline chests, ender chests and shulkers with the Chams outline shader (its Style) instead of boxes, within 48 blocks", false));
    public final BooleanSetting hidden = register(new BooleanSetting("Hidden Containers",
        "Show containers the server hides as stone (anti-xray) but still sends the data of", true));
    public final BooleanSetting remember = register(new BooleanSetting("Remember",
        "Keep containers you have seen marked when the server hides them again, until they are broken", true));
    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range", "Search radius in blocks, limited by render distance", 256, 16, 1024));

    public final ColorSetting chestColor   = register(new ColorSetting("Chest Colour", "Chest box colour", 0xFFFFC857));
    public final ColorSetting trappedColor = register(new ColorSetting("Trapped Colour", "Trapped chest box colour", 0xFFFF7A59));
    public final ColorSetting barrelColor  = register(new ColorSetting("Barrel Colour", "Barrel box colour", 0xFFC89B6B));
    public final ColorSetting shulkerColor = register(new ColorSetting("Shulker Colour", "Shulker box colour", 0xFFC08BFF));
    public final ColorSetting enderColor   = register(new ColorSetting("Ender Colour", "Ender chest box colour", 0xFF7B5CFF));

    private record Found(BlockPos pos, boolean fullBlock, ColorSetting color) {}

    private final List<Found> cache = new ArrayList<>();
    /** Outline colour of each container drawn with the glow, by position; read by the chest and shulker renderers. */
    private final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap glowColours = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    private static final double GLOW_RANGE = 48;

    public static ChestESP INSTANCE;
    private long lastScan;

    public ChestESP() {
        super("ChestESP", "Highlights containers through walls", Category.RENDER);
        INSTANCE = this;
        chestColor.visibleWhen(chests::get);
        trappedColor.visibleWhen(trapped::get);
        barrelColor.visibleWhen(barrels::get);
        shulkerColor.visibleWhen(shulkers::get);
        enderColor.visibleWhen(enders::get);
    }

    @Override public void onWorldChanged() {
        cache.clear();
        glowColours.clear();
        hiddenFound.clear();
        seen.clear();
        toldHidden = false;
        lastScan = 0;
    }

    // -- Hidden and remembered containers ---------------------------------------------------------

    private enum Kind { CHEST, TRAPPED, ENDER, BARREL, SHULKER }

    /** Containers the chunk packets listed at blocks the server showed as something else. */
    private final java.util.Map<Long, Kind> hiddenFound = new java.util.HashMap<>();
    /** Containers seen at some point, kept while the server hides them. */
    private final java.util.Map<Long, Kind> seen = new java.util.HashMap<>();
    private boolean toldHidden;

    private static Kind kindOf(net.minecraft.world.level.block.entity.BlockEntityType<?> type) {
        if (type == net.minecraft.world.level.block.entity.BlockEntityTypes.TRAPPED_CHEST) return Kind.TRAPPED;
        if (type == net.minecraft.world.level.block.entity.BlockEntityTypes.CHEST) return Kind.CHEST;
        if (type == net.minecraft.world.level.block.entity.BlockEntityTypes.ENDER_CHEST) return Kind.ENDER;
        if (type == net.minecraft.world.level.block.entity.BlockEntityTypes.BARREL) return Kind.BARREL;
        if (type == net.minecraft.world.level.block.entity.BlockEntityTypes.SHULKER_BOX) return Kind.SHULKER;
        return null;
    }

    private ColorSetting colourOf(Kind k) {
        return switch (k) {
            case CHEST -> chests.get() ? chestColor : null;
            case TRAPPED -> trapped.get() ? trappedColor : null;
            case ENDER -> enders.get() ? enderColor : null;
            case BARREL -> barrels.get() ? barrelColor : null;
            case SHULKER -> shulkers.get() ? shulkerColor : null;
        };
    }

    /**
     * A chunk arrived, after its blocks were applied: every container its packet lists at a block
     * that cannot hold one was hidden by the server (ClientPacketListenerMixin).
     */
    public void onChunkBlockEntities(int cx, int cz, List<java.util.Map.Entry<BlockPos, net.minecraft.world.level.block.entity.BlockEntityType<?>>> listed) {
        if (mc.level == null) return;
        hiddenFound.keySet().removeIf(p -> BlockPos.getX(p) >> 4 == cx && BlockPos.getZ(p) >> 4 == cz);
        // Broken while the chunk was away: the new chunk shows air where it was, and no block update came.
        seen.keySet().removeIf(p -> BlockPos.getX(p) >> 4 == cx && BlockPos.getZ(p) >> 4 == cz
            && containerGone(mc.level.getBlockState(BlockPos.of(p))));
        int n = 0;
        for (var e : listed) {
            Kind k = kindOf(e.getValue());
            if (k == null) continue;
            var state = mc.level.getBlockState(e.getKey());
            if (e.getValue().isValid(state)) continue; // shown as it is
            hiddenFound.put(e.getKey().asLong(), k);
            n++;
        }
        if (n > 0) {
            dev.inky.client.InkyClient.LOG.info("ChestESP: chunk {} {} lists {} containers the server shows as other blocks: {}", cx, cz, n,
                hiddenFound.keySet().stream().filter(p -> BlockPos.getX(p) >> 4 == cx && BlockPos.getZ(p) >> 4 == cz).map(p -> BlockPos.of(p).toShortString() + " shown as " + mc.level.getBlockState(BlockPos.of(p)).getBlock().getName().getString()).toList());
            if (isEnabled() && hidden.get() && !toldHidden) {
                toldHidden = true;
                dev.inky.client.InkyClient.NOTIFICATIONS.push("ChestESP: this server hides buried containers but still sends where they are. Showing them", true);
            }
            lastScan = 0;
        }
    }

    /** Containers found hidden, for tests. */
    public int hiddenCount() {
        return hiddenFound.size();
    }

    /** Containers remembered, for tests. */
    public int rememberedCount() {
        return seen.size();
    }

    /**
     * A block the server changed, alone or in a section update: a remembered or hidden container
     * that is now air or broken is gone.
     */
    public void onBlockChanged(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        long key = pos.asLong();
        if (!state.hasBlockEntity()) {
            if (containerGone(state)) {
                seen.remove(key);
                hiddenFound.remove(key);
            }
        } else {
            hiddenFound.remove(key); // shown for real now; the normal scan finds it
        }
    }

    /** Anti-xray hides with solid blocks; air or anything else means the container is gone. */
    private static boolean containerGone(net.minecraft.world.level.block.state.BlockState state) {
        return !state.hasBlockEntity() && (state.isAir() || !state.canOcclude());
    }

    /** True while containers are being drawn with the outline shader. */
    public boolean glowing() {
        return isEnabled() && glow.get() && !dev.inky.client.module.modules.misc.StreamProof.active();
    }

    /** The outline colour for the container at this position, or 0 for none. Render thread. */
    public int glowColour(BlockPos pos) {
        if (!glowing() || pos == null || glowColours.isEmpty()) return 0;
        return glowColours.get(pos.asLong());
    }
    @Override protected void onSettingChanged() { lastScan = 0; }

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;

        long now = System.currentTimeMillis();
        if (now - lastScan > 750) {
            scan();
            lastScan = now;
        }
        if (cache.isEmpty()) return;

        Vec3 cam = ModuleManager.cameraPos();
        java.util.Map<ColorSetting, List<AABB>> groups = new java.util.LinkedHashMap<>();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet boxed = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (Found f : cache) boxed.add(f.pos().asLong());
        for (Found f : cache) {
            if (glowColours.containsKey(f.pos().asLong()) && glowing()) continue; // drawn by the outline shader instead
            AABB box = boxOf(f.pos(), f.fullBlock());
            // A double chest is one box around both halves, as the game outlines it; drawn by the
            // half with the lower position, the other skipped. Two boxes with a seam between them
            // doubled the lines and read as two chests.
            BlockPos other = otherHalf(f.pos());
            if (other != null && boxed.contains(other.asLong())) {
                if (other.asLong() < f.pos().asLong()) continue;
                box = box.minmax(boxOf(other, false));
            }
            groups.computeIfAbsent(f.color(), k -> new ArrayList<>()).add(box.move(-cam.x, -cam.y, -cam.z));
        }

        boolean tint = fill.get();
        for (var e : groups.entrySet()) {
            float[] c = RenderUtil.rgba(e.getKey().argb(), 1f);
            List<AABB> boxes = List.copyOf(e.getValue());
            if (tint) {
                RenderUtil.submitFilled(event.getCollector(), event.getPoseStack(), true, (pose, buf) -> {
                    for (AABB b : boxes) RenderUtil.faces(pose, buf, b, c[0], c[1], c[2], c[3] * 0.18f);
                });
            }
            RenderUtil.boxes(event.getCollector(), event.getPoseStack(), boxes, c[0], c[1], c[2], c[3]);
        }
    }

    /** The box of a container: a full block for barrels and shulkers, the chest model's size for chests. */
    private static AABB boxOf(BlockPos p, boolean fullBlock) {
        double x = p.getX(), y = p.getY(), z = p.getZ();
        return fullBlock
            ? new AABB(x, y, z, x + 1, y + 1, z + 1)
            : new AABB(x + 0.0625, y, z + 0.0625, x + 0.9375, y + 0.875, z + 0.9375);
    }

    /** The other half of a double chest, or null for a single chest or anything else. */
    private BlockPos otherHalf(BlockPos pos) {
        var state = mc.level.getBlockState(pos);
        if (!(state.getBlock() instanceof net.minecraft.world.level.block.ChestBlock)
                || !state.hasProperty(net.minecraft.world.level.block.ChestBlock.TYPE)
                || state.getValue(net.minecraft.world.level.block.ChestBlock.TYPE) == net.minecraft.world.level.block.state.properties.ChestType.SINGLE) {
            return null;
        }
        return pos.relative(net.minecraft.world.level.block.ChestBlock.getConnectedDirection(state));
    }

    private void scan() {
        cache.clear();
        glowColours.clear();
        BlockPos center = mc.player.blockPosition();
        int r = range.asInt();
        long rSq = (long) r * r;
        int chunkR = Math.min(mc.options.getEffectiveRenderDistance(), (r >> 4) + 1);
        int pcx = center.getX() >> 4, pcz = center.getZ() >> 4;

        for (int cx = pcx - chunkR; cx <= pcx + chunkR; cx++) {
            for (int cz = pcz - chunkR; cz <= pcz + chunkR; cz++) {
                var chunk = mc.level.getChunk(cx, cz);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    ColorSetting color = classify(be);
                    if (color == null) continue;
                    BlockPos p = be.getBlockPos();
                    if (p.distSqr(center) > rSq) continue;
                    boolean full = be instanceof BarrelBlockEntity || be instanceof ShulkerBoxBlockEntity;
                    cache.add(new Found(p, full, color));
                    Kind k = kindOf(be.getType());
                    if (k != null) seen.put(p.asLong(), k);
                    // Chests and shulkers are drawn as models, which can carry the outline; barrels are plain blocks.
                    boolean model = !(be instanceof BarrelBlockEntity);
                    if (model && p.distToCenterSqr(mc.player.position()) <= GLOW_RANGE * GLOW_RANGE) {
                        glowColours.put(p.asLong(), 0xFF000000 | color.rgb());
                    }
                }
            }
        }
        addHiddenAndRemembered(center, rSq);
    }

    /** Adds the hidden and remembered containers that the loaded blocks no longer show. */
    private void addHiddenAndRemembered(BlockPos center, long rSq) {
        it.unimi.dsi.fastutil.longs.LongOpenHashSet shown = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (Found f : cache) shown.add(f.pos().asLong());
        java.util.Map<Long, Kind> extra = new java.util.HashMap<>();
        if (hidden.get()) extra.putAll(hiddenFound);
        if (remember.get()) seen.forEach(extra::putIfAbsent);
        for (var e : extra.entrySet()) {
            if (shown.contains(e.getKey())) continue;
            BlockPos p = BlockPos.of(e.getKey());
            if (p.distSqr(center) > rSq) continue;
            ColorSetting c = colourOf(e.getValue());
            if (c != null) cache.add(new Found(p, true, c)); // the real shape is unknown: a full block
        }
    }

    private ColorSetting classify(BlockEntity be) {
        if (be instanceof TrappedChestBlockEntity) return trapped.get() ? trappedColor : null;
        if (be instanceof ChestBlockEntity)        return chests.get() ? chestColor : null;
        if (be instanceof EnderChestBlockEntity)   return enders.get() ? enderColor : null;
        if (be instanceof BarrelBlockEntity)       return barrels.get() ? barrelColor : null;
        if (be instanceof ShulkerBoxBlockEntity)   return shulkers.get() ? shulkerColor : null;
        return null;
    }
}
