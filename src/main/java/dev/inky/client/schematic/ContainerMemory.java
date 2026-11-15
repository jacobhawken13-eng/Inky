package dev.inky.client.schematic;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What is in the chests, barrels and shulker boxes you have opened: the game only tells a client
 * what a container holds while it is open, so this remembers it from then on. The materials list
 * counts it, the hologram points out the ones holding what a build still needs, and the printer
 * takes from them when it runs out.
 *
 * <p>Kept for this session, per dimension. A double chest is kept once, under one of its halves.
 * A container that is gone when looked up next is forgotten.
 */
public final class ContainerMemory {

    /** A remembered container and what it held when last open. */
    public record Stored(ResourceKey<Level> dimension, BlockPos pos, Map<Item, Integer> items, long seenAt) {
        public int count(Item item) { return items.getOrDefault(item, 0); }
    }

    private static final Map<ResourceKey<Level>, Map<Long, Stored>> byDimension = new HashMap<>();

    private static int openMenuId = -1;
    private static BlockPos openPos;
    private static BlockPos expected;
    private static long expectedUntil;

    private ContainerMemory() {}

    /** The printer is about to open this container itself, where the crosshair may not be. */
    public static void expect(BlockPos pos) {
        expected = pos.immutable();
        expectedUntil = System.currentTimeMillis() + 3000;
    }

    /** Every tick: while a container is open, what it holds now. */
    public static void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            openMenuId = -1;
            return;
        }
        AbstractContainerMenu menu = mc.player.containerMenu;
        if (menu == null || menu == mc.player.inventoryMenu) {
            openMenuId = -1;
            openPos = null;
            return;
        }
        if (menu.containerId != openMenuId) {
            openMenuId = menu.containerId;
            openPos = null;
            BlockPos at = null;
            if (expected != null && System.currentTimeMillis() < expectedUntil) at = expected;
            else if (mc.hitResult instanceof BlockHitResult b && mc.hitResult.getType() == HitResult.Type.BLOCK) at = b.getBlockPos();
            expected = null;
            if (at != null && isContainer(mc.level, at)) openPos = key(mc.level, at);
        }
        if (openPos == null) return;
        Map<Item, Integer> items = new HashMap<>();
        boolean any = false;
        for (var slot : menu.slots) {
            if (slot.container == mc.player.getInventory()) continue;
            any = true;
            ItemStack stack = slot.getItem();
            if (!stack.isEmpty()) items.merge(stack.getItem(), stack.getCount(), Integer::sum);
        }
        if (!any) return;
        byDimension.computeIfAbsent(mc.level.dimension(), k -> new HashMap<>())
            .put(openPos.asLong(), new Stored(mc.level.dimension(), openPos, Map.copyOf(items), System.currentTimeMillis()));
    }

    private static boolean isContainer(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof BaseContainerBlockEntity;
    }

    /** One position for a double chest, whichever half was opened. */
    private static BlockPos key(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            BlockPos other = ChestBlock.getConnectedBlockPos(pos, state);
            if (other.asLong() < pos.asLong()) return other.immutable();
        }
        return pos.immutable();
    }

    /** Remembered containers in this world that are still there, nearest first. */
    public static List<Stored> near(Minecraft mc, double range) {
        if (mc.level == null || mc.player == null) return List.of();
        Map<Long, Stored> here = byDimension.get(mc.level.dimension());
        if (here == null) return List.of();
        List<Stored> out = new ArrayList<>();
        var eye = mc.player.getEyePosition();
        here.values().removeIf(s -> mc.level.isLoaded(s.pos()) && !isContainer(mc.level, s.pos()));
        for (Stored s : here.values()) {
            if (s.pos().distToCenterSqr(eye) <= range * range) out.add(s);
        }
        out.sort(java.util.Comparator.comparingDouble(s -> s.pos().distToCenterSqr(eye)));
        return out;
    }

    /** How many of each item the remembered containers within range hold. */
    public static Map<Item, Integer> totals(Minecraft mc, double range) {
        Map<Item, Integer> out = new HashMap<>();
        for (Stored s : near(mc, range)) s.items().forEach((item, n) -> out.merge(item, n, Integer::sum));
        return out;
    }

    /** Forgets everything, for tests. */
    public static void clear() { byDimension.clear(); }
}
