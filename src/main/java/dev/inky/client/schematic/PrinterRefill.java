package dev.inky.client.schematic;

import dev.inky.client.InkyClient;
import dev.inky.client.core.RotationManager;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Keeps the printer supplied. When the hotbar runs out of a block the build needs:
 * <ol>
 *   <li>a stack of it from the rest of your inventory goes onto the hotbar;</li>
 *   <li>failing that, a chest (or barrel, or shulker box) in reach that is remembered to hold it
 *       (ContainerMemory) is opened, what the build is short of is taken, and it is closed again;</li>
 *   <li>failing that, you are told what ran out and the nearest remembered chest that has some.</li>
 * </ol>
 * The chest is opened the way the printer places: looking at it first, and clicking only once the
 * server has that look. In Legit mode your view really turns to it, at a player's pace.
 */
public final class PrinterRefill {

    private enum Step { IDLE, TURNING, OPENING, TAKING }

    private final Minecraft mc = Minecraft.getInstance();
    private final Random human = new Random();
    private Step step = Step.IDLE;
    private BlockPos chest;
    private Vec3 aimAt;
    private int ticks, wait;
    private boolean legit;
    /** Still to take, most wanted first. */
    private final Map<Item, Integer> want = new LinkedHashMap<>();
    /** Chests that would not open, and until when to leave them. */
    private final Map<BlockPos, Long> failed = new HashMap<>();
    private final Map<Item, Long> toldOut = new HashMap<>();

    /** For the self-test. */
    public int debugSwaps, debugOpened, debugTaken;

    public boolean busy() { return step != Step.IDLE; }

    /** For the self-test: log each step. */
    public static boolean debug = Boolean.getBoolean("inky.testBuildTools");

    private void to(Step next, String why) {
        if (debug) InkyClient.LOG.info("[refill] {} -> {} ({})", step, next, why);
        step = next;
    }

    public void cancel() {
        if (step == Step.TAKING && mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu) mc.player.closeContainer();
        step = Step.IDLE;
        want.clear();
    }

    /**
     * The printer found blocks to place but not the items for them in the hotbar. Starts whatever
     * gets them there, and says whether it did anything (the printer then waits for it).
     *
     * @param missing  items needed within reach right now
     * @param shortOf  everything the build is still short of, and how many: taken from a chest too
     * @param needed   every item the build uses, so the hotbar keeps those
     */
    public boolean start(Set<Item> missing, Map<Item, Integer> shortOf, Set<Item> needed, boolean legitMode, double reach) {
        if (mc.player == null || busy() || mc.gui.screen() != null) return busy();
        legit = legitMode;
        // 1. From the inventory onto the hotbar.
        var inv = mc.player.getInventory();
        for (Item item : missing) {
            for (int i = 9; i < 36; i++) {
                if (!inv.getItem(i).is(item)) continue;
                int hotbar = freeHotbar(needed);
                if (hotbar < 0) return false;
                InventoryUtil.swapWithHotbar(InventoryUtil.toScreenSlot(i), hotbar);
                debugSwaps++;
                return true;
            }
        }
        // 2. From a remembered chest in reach.
        long now = System.currentTimeMillis();
        failed.values().removeIf(t -> t < now);
        for (ContainerMemory.Stored s : ContainerMemory.near(mc, reach - 0.3)) {
            if (failed.containsKey(s.pos())) continue;
            boolean has = false;
            for (Item item : missing) if (s.count(item) > 0) { has = true; break; }
            if (!has) continue;
            want.clear();
            for (Item item : missing) want.put(item, Math.max(64, shortOf.getOrDefault(item, 64)));
            shortOf.forEach((item, n) -> { if (n > 0) want.putIfAbsent(item, n); });
            chest = s.pos();
            Vec3 centre = mc.level.getBlockState(chest).getShape(mc.level, chest).bounds().getCenter().add(Vec3.atLowerCornerOf(chest));
            aimAt = centre;
            to(Step.TURNING, "chest " + s.pos().toShortString() + " for " + want);
            ticks = 0;
            return true;
        }
        // 3. Nothing to hand: say so, once in a while.
        for (Item item : missing) {
            Long told = toldOut.get(item);
            if (told != null && now - told < 30_000) continue;
            toldOut.put(item, now);
            String name = new ItemStack(item).getHoverName().getString();
            ContainerMemory.Stored where = null;
            for (ContainerMemory.Stored s : ContainerMemory.near(mc, 512)) if (s.count(item) > 0) { where = s; break; }
            InkyClient.NOTIFICATIONS.push(where == null
                ? "Printer: out of " + name + ", and no chest you opened has any"
                : "Printer: out of " + name + "; the chest at " + where.pos().toShortString() + " has " + where.count(item), false);
        }
        return false;
    }

    /** A hotbar slot to put a stack in: an empty one, else one holding nothing the build uses. */
    private int freeHotbar(Set<Item> needed) {
        var inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) if (inv.getItem(i).isEmpty()) return i;
        for (int i = 0; i < 9; i++) if (!needed.contains(inv.getItem(i).getItem()) && i != inv.getSelectedSlot()) return i;
        return -1;
    }

    /** Each tick while refilling. */
    public void tick() {
        if (mc.player == null || mc.level == null || step == Step.IDLE) { step = Step.IDLE; return; }
        RotationManager rm = RotationManager.INSTANCE;
        switch (step) {
            case TURNING -> {
                if (++ticks > 60 || !(mc.level.getBlockEntity(chest) instanceof net.minecraft.world.level.block.entity.BaseContainerBlockEntity)) {
                    giveUp();
                    return;
                }
                Vec3 eye = mc.player.getEyePosition();
                Vec3 d = aimAt.subtract(eye);
                float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
                float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
                if (legit) {
                    float py = mc.player.getYRot(), pp = mc.player.getXRot();
                    float dy = Mth.wrapDegrees(yaw - py), dp = pitch - pp;
                    float dist = (float) Math.sqrt(dy * dy + dp * dp);
                    if (dist > 1.5f) {
                        float stepSize = Math.min(dist, 6f + dist * 0.35f + human.nextFloat() * 3f);
                        mc.player.setYRot(py + dy / dist * stepSize);
                        mc.player.setXRot(Mth.clamp(pp + dp / dist * stepSize, -90f, 90f));
                        return;
                    }
                } else {
                    rm.face(yaw, pitch);
                }
                if (mc.player.isShiftKeyDown()) return; // a click while sneaking would place, not open
                // Click once the server's look lands on the chest, where the server's look lands.
                double reach = mc.player.blockInteractionRange();
                Vec3 look = eye.add(rm.serverLook().scale(reach));
                var state = mc.level.getBlockState(chest);
                BlockHitResult hit = state.getShape(mc.level, chest).clip(eye, look, chest);
                if (hit == null) return;
                ContainerMemory.expect(chest);
                rm.withServerRotation(mc.player, () -> {
                    mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
                    mc.player.swing(InteractionHand.MAIN_HAND);
                });
                debugOpened++;
                to(Step.OPENING, "clicked");
                ticks = 0;
            }
            case OPENING -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    to(Step.TAKING, "open: " + mc.player.containerMenu.getClass().getSimpleName());
                    wait = 3;
                } else if (++ticks > 20) {
                    giveUp();
                }
            }
            case TAKING -> {
                var menu = mc.player.containerMenu;
                if (menu == mc.player.inventoryMenu) { to(Step.IDLE, "closed"); return; } // closed on us
                if (wait-- > 0) return;
                wait = legit ? 3 + human.nextInt(4) : 1;
                var inv = mc.player.getInventory();
                for (int i = 0; i < menu.slots.size(); i++) {
                    var slot = menu.slots.get(i);
                    if (slot.container == inv) continue;
                    ItemStack stack = slot.getItem();
                    Integer left = want.get(stack.getItem());
                    if (stack.isEmpty() || left == null || left <= 0) continue;
                    if (inv.getFreeSlot() < 0 && inv.getSlotWithRemainingSpace(stack) < 0) break; // full
                    // Read before the move: it empties this very stack.
                    Item item = stack.getItem();
                    int count = stack.getCount();
                    InventoryUtil.quickMove(i);
                    want.put(item, left - count);
                    debugTaken += count;
                    return;
                }
                // Done, or full: close it and get back to building.
                mc.player.closeContainer();
                to(Step.IDLE, "done, left to take " + want);
                want.clear();
            }
            default -> { }
        }
    }

    private void giveUp() {
        failed.put(chest, System.currentTimeMillis() + 30_000);
        to(Step.IDLE, "gave up");
        want.clear();
    }
}
