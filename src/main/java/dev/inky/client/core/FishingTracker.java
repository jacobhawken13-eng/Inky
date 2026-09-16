package dev.inky.client.core;

import dev.inky.client.mixin.FishingHookAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.Set;

/**
 * Watches what your fishing rod brings up.
 *
 * <p>The client is never told what was rolled, only that items appeared, so a catch is recognised
 * by the item entities that pop out of the bobber the moment a bite is reeled in. Both the
 * FishingInfo HUD and the TreasureFishing filter read from here, so one watcher serves both.
 */
public final class FishingTracker {

    public enum Kind { FISH, JUNK, TREASURE }

    /** Items that only come from the treasure pool. A rod or book counts only when enchanted. */
    private static final Set<Item> TREASURE_ITEMS = Set.of(Items.NAME_TAG, Items.SADDLE, Items.NAUTILUS_SHELL, Items.BOW);

    private static final Set<Integer> known = new HashSet<>();

    private static int lastHookId = -1, watchTicks, rebuildTimer, ticks, lastCatchTick = Integer.MIN_VALUE;
    private static boolean biting;
    private static Vec3 bobber;
    private static long castAt, sessionStart = System.currentTimeMillis();
    private static int catches, fish, junk, treasure;
    private static ItemStack lastStack = ItemStack.EMPTY;
    private static Kind lastKind;

    private FishingTracker() {}

    public static void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) return;
        ticks++;
        var hook = mc.player.fishing;
        if (hook != null) {
            if (lastHookId != hook.getId()) {
                lastHookId = hook.getId();
                castAt = System.currentTimeMillis();
            }
            bobber = hook.position();
            biting = ((FishingHookAccessor) hook).inky$isBiting();
        } else if (lastHookId != -1) {
            lastHookId = -1;
            // The catch is thrown from the bobber towards you the moment a bite is reeled in.
            if (biting) watchTicks = 20;
            biting = false;
        }

        if (watchTicks > 0) {
            watchTicks--;
            for (Entity e : mc.level.entitiesForRendering()) {
                if (!(e instanceof ItemEntity item) || !known.add(item.getId())) continue;
                if (bobber == null || item.position().distanceToSqr(bobber) > 9) continue;
                record(item.getItem());
            }
        } else if (++rebuildTimer > 100) {
            rebuildTimer = 0;
            known.clear();
            for (Entity e : mc.level.entitiesForRendering()) if (e instanceof ItemEntity item) known.add(item.getId());
        }
    }

    private static void record(ItemStack stack) {
        lastStack = stack.copy();
        lastKind = classify(stack);
        lastCatchTick = ticks;
        catches++;
        switch (lastKind) {
            case FISH -> fish++;
            case JUNK -> junk++;
            case TREASURE -> treasure++;
        }
    }

    public static Kind classify(ItemStack stack) {
        if (stack.is(ItemTags.FISHES)) return Kind.FISH;
        if (stack.is(Items.FISHING_ROD) || stack.is(Items.BOOK) || stack.is(Items.ENCHANTED_BOOK)) {
            return stack.isEnchanted() ? Kind.TREASURE : Kind.JUNK;
        }
        return TREASURE_ITEMS.contains(stack.getItem()) ? Kind.TREASURE : Kind.JUNK;
    }

    public static void resetSession() {
        catches = fish = junk = treasure = 0;
        lastStack = ItemStack.EMPTY;
        lastKind = null;
        sessionStart = System.currentTimeMillis();
    }

    public static boolean isBiting()   { return biting; }
    public static long castAt()        { return castAt; }
    public static long sessionStart()  { return sessionStart; }
    public static int catches()        { return catches; }
    public static int fishCaught()     { return fish; }
    public static int junkCaught()     { return junk; }
    public static int treasureCaught() { return treasure; }
    public static ItemStack lastStack(){ return lastStack; }
    public static Kind lastKind()      { return lastKind; }

    /** Ticks since the last catch, or a large number when there has not been one. */
    public static int ticksSinceCatch() {
        return lastCatchTick == Integer.MIN_VALUE ? Integer.MAX_VALUE : ticks - lastCatchTick;
    }
}
