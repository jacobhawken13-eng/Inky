package dev.inky.client.module.modules.hud;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.mixin.FishingHookAccessor;
import dev.inky.client.module.HudModule;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Everything worth knowing while fishing.
 *
 * <p>What you catch cannot be predicted: the server rolls it from the loot table with the level's
 * shared random, and the client is only told the result. The odds, though, are fixed and worth
 * seeing. One pool decides the category, with weights of 85 fish, 10 junk and 5 treasure, each
 * shifted by your luck ({@code weight + quality * luck}, quality -1, -2 and +2). Treasure is only
 * in that pool at all while the bobber is in open water: a 5x4x5 area of nothing but water and
 * air around it. Fishing in a hole or under an overhang quietly removes every name tag, saddle,
 * nautilus shell and enchanted book from the table, which is the single most useful thing this
 * shows. The open-water test here is the same one the server runs
 * ({@code FishingHook.calculateOpenWater}).
 */
public class FishingHud extends HudModule {

    public static FishingHud INSTANCE;

    public final BooleanSetting onlyFishing = register(new BooleanSetting("Only While Fishing",
        "Hide everything unless your bobber is out", true));
    public final BooleanSetting showStatus = register(new BooleanSetting("Status",
        "Waiting time and the bite alert", true));
    public final BooleanSetting showOpenWater = register(new BooleanSetting("Open Water",
        "Whether treasure is possible where your bobber is", true));
    public final BooleanSetting showOdds = register(new BooleanSetting("Odds",
        "Chance of fish, junk and treasure with your luck", true));
    public final BooleanSetting showRod = register(new BooleanSetting("Rod",
        "Luck of the Sea, Lure and uses left", true));
    public final BooleanSetting showSession = register(new BooleanSetting("Session",
        "Catches, catches per hour and treasure count", true));
    public final BooleanSetting showLast = register(new BooleanSetting("Last Catch",
        "What came up last", true));

    private enum Kind { FISH, JUNK, TREASURE }

    private static final Set<net.minecraft.world.item.Item> TREASURE = Set.of(
        Items.NAME_TAG, Items.SADDLE, Items.NAUTILUS_SHELL, Items.BOW, Items.ENCHANTED_BOOK, Items.BOOK);

    /** Item entities already accounted for, so a catch is only counted once. */
    private final Set<Integer> known = new HashSet<>();
    private int lastHookId = -1, watchTicks, rebuildTimer;
    private boolean lastBiting;
    private Vec3 lastBobber;
    private long castAt, sessionStart = System.currentTimeMillis();
    private int catches, fish, junk, treasure;
    private String lastCatch;

    public FishingHud() {
        super("FishingInfo", "Fishing odds, the open-water treasure check and session totals", Anchor.TOP_LEFT, 4, 170);
        INSTANCE = this;
    }

    @Override
    protected void onEnable() {
        resetSession();
    }

    public void resetSession() {
        catches = fish = junk = treasure = 0;
        lastCatch = null;
        sessionStart = System.currentTimeMillis();
    }

    public int catches() { return catches; }
    public int treasureCaught() { return treasure; }

    // -- Tracking -------------------------------------------------------------------------

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        var hook = p.fishing;

        if (hook != null) {
            if (lastHookId != hook.getId()) {
                lastHookId = hook.getId();
                castAt = System.currentTimeMillis();
            }
            lastBobber = hook.position();
            lastBiting = ((FishingHookAccessor) hook).inky$isBiting();
        } else if (lastHookId != -1) {
            lastHookId = -1;
            // The catch is thrown from the bobber towards you the moment the rod is reeled in.
            if (lastBiting) watchTicks = 20;
            lastBiting = false;
        }

        if (watchTicks > 0) {
            watchTicks--;
            scanForCatch();
        } else if (++rebuildTimer > 100) {
            rebuildTimer = 0;
            known.clear();
            for (Entity e : mc.level.entitiesForRendering()) if (e instanceof ItemEntity item) known.add(item.getId());
        }
    }

    private void scanForCatch() {
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof ItemEntity item) || !known.add(item.getId())) continue;
            if (lastBobber == null || item.position().distanceToSqr(lastBobber) > 9) continue;
            record(item.getItem());
        }
    }

    private void record(ItemStack stack) {
        Kind kind = classify(stack);
        catches++;
        switch (kind) {
            case FISH -> fish++;
            case JUNK -> junk++;
            case TREASURE -> treasure++;
        }
        lastCatch = stack.getHoverName().getString() + " &7(" + kind.name().toLowerCase(Locale.ROOT) + ")";
    }

    private static Kind classify(ItemStack stack) {
        if (stack.is(ItemTags.FISHES)) return Kind.FISH;
        // A plain rod is junk; an enchanted one came from the treasure pool, as did enchanted books and bows.
        if (stack.is(Items.FISHING_ROD)) return stack.isEnchanted() ? Kind.TREASURE : Kind.JUNK;
        return TREASURE.contains(stack.getItem()) ? Kind.TREASURE : Kind.JUNK;
    }

    // -- Facts ----------------------------------------------------------------------------

    private ItemStack rod() {
        LocalPlayer p = mc.player;
        if (p == null) return ItemStack.EMPTY;
        if (p.getMainHandItem().is(Items.FISHING_ROD)) return p.getMainHandItem();
        if (p.getOffhandItem().is(Items.FISHING_ROD)) return p.getOffhandItem();
        return ItemStack.EMPTY;
    }

    private int enchantLevel(ItemStack stack, ResourceKey<Enchantment> key) {
        if (stack.isEmpty() || mc.level == null) return 0;
        return mc.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(key)
            .map(holder -> EnchantmentHelper.getItemEnchantmentLevel(holder, stack))
            .orElse(0);
    }

    /** Luck the server will roll with: Luck of the Sea plus any luck effect. */
    public float luck() {
        LocalPlayer p = mc.player;
        return enchantLevel(rod(), Enchantments.LUCK_OF_THE_SEA) + (p == null ? 0f : (float) p.getLuck());
    }

    /** Pool weights for fish, junk and treasure, exactly as the loot table computes them. */
    public int[] weights(boolean openWater) {
        float luck = luck();
        return new int[] {
            Math.max(0, Mth.floor(85 - luck)),
            Math.max(0, Mth.floor(10 - 2 * luck)),
            openWater ? Math.max(0, Mth.floor(5 + 2 * luck)) : 0
        };
    }

    /** True or false while the bobber is out, null when it is not. */
    public Boolean openWater() {
        LocalPlayer p = mc.player;
        if (p == null || p.fishing == null || mc.level == null) return null;
        return openWaterAt(p.fishing.blockPosition());
    }

    private enum Water { ABOVE, INSIDE, INVALID }

    /** Whether a bobber in this block would count as open water, by the server's own rule. */
    public boolean openWaterAt(BlockPos pos) {
        Water previous = Water.INVALID;
        for (int y = -1; y <= 2; y++) {
            Water layer = areaType(pos.offset(-2, y, -2), pos.offset(2, y, 2));
            switch (layer) {
                case ABOVE -> { if (previous == Water.INVALID) return false; }
                case INSIDE -> { if (previous == Water.ABOVE) return false; }
                case INVALID -> { return false; }
            }
            previous = layer;
        }
        return true;
    }

    private Water areaType(BlockPos from, BlockPos to) {
        return BlockPos.betweenClosedStream(from, to)
            .map(this::blockType)
            .reduce((a, b) -> a == b ? a : Water.INVALID)
            .orElse(Water.INVALID);
    }

    private Water blockType(BlockPos pos) {
        var state = mc.level.getBlockState(pos);
        if (state.isAir() || state.is(Blocks.LILY_PAD)) return Water.ABOVE;
        var fluid = state.getFluidState();
        return fluid.is(FluidTags.WATER) && fluid.isSource() && state.getCollisionShape(mc.level, pos).isEmpty()
            ? Water.INSIDE : Water.INVALID;
    }

    // -- Drawing --------------------------------------------------------------------------

    @Override
    public int height() { return 16 * 6; }

    @Override
    public void renderHud(GuiGraphicsExtractor g, Font font) {
        LocalPlayer p = mc.player;
        if (p == null) return;
        boolean fishing = p.fishing != null;
        if (!fishing && onlyFishing.get()) return;

        Boolean open = openWater();
        boolean openForOdds = open == null || open;
        int[] w = weights(openForOdds);
        int total = Math.max(1, w[0] + w[1] + w[2]);
        int yy = y();

        if (showStatus.get()) {
            String status;
            if (!fishing) status = "Rod &fnot cast";
            else if (lastBiting) status = "&a&lBITE";
            else status = "Waiting &f" + (System.currentTimeMillis() - castAt) / 1000 + "s";
            yy = line(g, font, yy, status, Palette.accent);
        }
        if (showOpenWater.get() && open != null) {
            yy = line(g, font, yy, "Open water " + (open ? "&aYes" : "&cNo &7(no treasure)"), Palette.accent);
        }
        if (showOdds.get()) {
            yy = line(g, font, yy, "Fish &f" + pct(w[0], total) + " &7Junk &f" + pct(w[1], total)
                + " &7Treasure &f" + pct(w[2], total), Palette.accent);
        }
        if (showRod.get()) {
            ItemStack rod = rod();
            if (!rod.isEmpty()) {
                int lots = enchantLevel(rod, Enchantments.LUCK_OF_THE_SEA), lure = enchantLevel(rod, Enchantments.LURE);
                yy = line(g, font, yy, "Luck &f" + roman(lots) + " &7Lure &f" + roman(lure)
                    + " &7Uses &f" + (rod.getMaxDamage() - rod.getDamageValue()), Palette.accent);
            }
        }
        if (showSession.get()) {
            double hours = Math.max(1e-6, (System.currentTimeMillis() - sessionStart) / 3_600_000.0);
            yy = line(g, font, yy, "Caught &f" + catches + " &7(&f" + Math.round(catches / hours)
                + "/h&7) Treasure &f" + treasure, Palette.accent);
        }
        if (showLast.get() && lastCatch != null) {
            line(g, font, yy, "Last &f" + lastCatch, Palette.accent);
        }
    }

    private static String pct(int weight, int total) {
        return String.format(Locale.ROOT, "%.1f%%", 100.0 * weight / total);
    }

    private static String roman(int level) {
        return switch (level) {
            case 0 -> "-";
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            default -> String.valueOf(level);
        };
    }
}
