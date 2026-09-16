package dev.inky.client.module.modules.hud;

import dev.inky.client.core.FishingTracker;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.module.HudModule;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;

import java.util.Locale;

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
    public final BooleanSetting showSpeed = register(new BooleanSetting("Speed",
        "How fast bites come where your bobber is: rain helps, a blocked sky halves it", true));
    public final BooleanSetting showRod = register(new BooleanSetting("Rod",
        "Luck of the Sea, Lure and uses left", true));
    public final BooleanSetting showSession = register(new BooleanSetting("Session",
        "Catches, catches per hour and treasure count", true));
    public final BooleanSetting showLast = register(new BooleanSetting("Last Catch",
        "What came up last", true));

    public FishingHud() {
        super("FishingInfo", "Fishing odds, the open-water treasure check and session totals", Anchor.TOP_LEFT, 4, 170);
        INSTANCE = this;
    }

    @Override
    protected void onEnable() {
        FishingTracker.resetSession();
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

    /**
     * How fast the wait counts down for a bobber in this block. Each tick the server adds one for
     * a 25% chance of rain and takes one for a 50% chance of no sky ({@code FishingHook
     * .catchingFish}), so on average rain is a quarter faster and a roof is half as fast. Rain
     * needs open sky, so a roof cancels the bonus as well.
     */
    public float speedAt(BlockPos bobber) {
        if (mc.level == null) return 1f;
        BlockPos above = bobber.above();
        boolean sky = mc.level.canSeeSky(above);
        float speed = 1f;
        if (sky && mc.level.isRainingAt(above)) speed += 0.25f;
        if (!sky) speed -= 0.5f;
        return speed;
    }

    /** The speed where your bobber is, or null when it is not out. */
    public Float speed() {
        LocalPlayer p = mc.player;
        if (p == null || p.fishing == null || mc.level == null) return null;
        return speedAt(p.fishing.blockPosition());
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
        int[] w = weights(open == null || open);
        int total = Math.max(1, w[0] + w[1] + w[2]);
        int yy = y();

        if (showStatus.get()) {
            String status;
            if (!fishing) status = "Rod &fnot cast";
            else if (FishingTracker.isBiting()) status = "&a&lBITE";
            else status = "Waiting &f" + (System.currentTimeMillis() - FishingTracker.castAt()) / 1000 + "s";
            yy = line(g, font, yy, status, Palette.accent);
        }
        if (showOpenWater.get() && open != null) {
            yy = line(g, font, yy, "Open water " + (open ? "&aYes" : "&cNo &7(no treasure)"), Palette.accent);
        }
        if (showOdds.get()) {
            yy = line(g, font, yy, "Fish &f" + pct(w[0], total) + " &7Junk &f" + pct(w[1], total)
                + " &7Treasure &f" + pct(w[2], total), Palette.accent);
        }
        if (showSpeed.get()) {
            Float speed = speed();
            if (speed != null) {
                BlockPos above = p.fishing.blockPosition().above();
                boolean sky = mc.level.canSeeSky(above);
                String why = !sky ? "&csky blocked" : (mc.level.isRainingAt(above) ? "&araining" : "&7clear sky");
                yy = line(g, font, yy, "Speed " + (speed < 1 ? "&c" : speed > 1 ? "&a" : "&f")
                    + String.format(Locale.ROOT, "%.2fx", speed) + " &7(" + why + "&7)", Palette.accent);
            }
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
            double hours = Math.max(1e-6, (System.currentTimeMillis() - FishingTracker.sessionStart()) / 3_600_000.0);
            yy = line(g, font, yy, "Caught &f" + FishingTracker.catches() + " &7(&f" + Math.round(FishingTracker.catches() / hours)
                + "/h&7) Treasure &f" + FishingTracker.treasureCaught(), Palette.accent);
        }
        if (showLast.get() && FishingTracker.lastKind() != null) {
            line(g, font, yy, "Last &f" + FishingTracker.lastStack().getHoverName().getString()
                + " &7(" + FishingTracker.lastKind().name().toLowerCase(Locale.ROOT) + ")", Palette.accent);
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
