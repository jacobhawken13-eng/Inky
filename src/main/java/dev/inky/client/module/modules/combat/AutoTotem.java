package dev.inky.client.module.modules.combat;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Keeps a totem of undying in your off-hand: always, when your health is low, during long falls, or
 * when an end crystal is close.
 */
public class AutoTotem extends Module {

    /** Ticks to wait after a swap before trying again, so we do not spam the server. */
    private static final int COOLDOWN_TICKS = 10;

    public final NumberSetting<Float> healthThreshold = register(
        new NumberSetting<>("Health Threshold", "Swap when HP falls below this", 8.0f, 1.0, 20.0));
    public final BooleanSetting alwaysKeep = register(
        new BooleanSetting("Always Keep", "Keep a totem in the off-hand at all times", true));
    public final NumberSetting<Integer> swapDelay = register(new NumberSetting<>("Swap Delay",
        "Ticks to wait before swapping a totem in", 0, 0, 20));
    public final BooleanSetting whileFalling = register(new BooleanSetting("While Falling",
        "Hold a totem during long falls", true));
    public final NumberSetting<Float> fallDistance = register(new NumberSetting<>("Fall Distance",
        "Fall distance that counts as a long fall, in blocks", 10f, 3f, 40f));
    public final BooleanSetting nearCrystals = register(new BooleanSetting("Near Crystals",
        "Hold a totem when an end crystal is close", true));
    public final NumberSetting<Float> crystalRange = register(new NumberSetting<>("Crystal Range",
        "How close an end crystal must be, in blocks", 6f, 2f, 12f));

    private int cooldown;
    /** Ticks left before swapping, or -1 when no swap is pending. */
    private int pending = -1;

    public AutoTotem() {
        super("AutoTotem", "Keeps a totem of undying in your off-hand", Category.COMBAT);
        fallDistance.visibleWhen(whileFalling::get);
        crystalRange.visibleWhen(nearCrystals::get);
    }

    @Override protected void onEnable() { cooldown = 0; pending = -1; }

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        if (mc.gui.screen() != null) return; // do not fight an open inventory
        if (cooldown > 0) { cooldown--; return; }

        ItemStack offHand = p.getItemBySlot(EquipmentSlot.OFFHAND);
        if (offHand.is(Items.TOTEM_OF_UNDYING)) { pending = -1; return; }

        boolean needed = alwaysKeep.get()
            || p.getHealth() <= healthThreshold.asFloat()
            || (whileFalling.get() && !p.onGround() && p.fallDistance >= fallDistance.asFloat())
            || (nearCrystals.get() && crystalNearby(p));
        if (!needed) { pending = -1; return; }

        if (pending < 0) pending = swapDelay.asInt();
        if (pending > 0) { pending--; return; }

        // A swap takes a server round trip to show up. Without a cooldown this fired every tick
        // until it did, which is twenty inventory packets a second.
        if (swapTotem()) {
            cooldown = COOLDOWN_TICKS;
            pending = -1;
        }
    }

    private boolean crystalNearby(LocalPlayer p) {
        return !mc.level.getEntitiesOfClass(EndCrystal.class, p.getBoundingBox().inflate(crystalRange.asDouble())).isEmpty();
    }

    private boolean swapTotem() {
        var inv = mc.player.getInventory();
        for (int slot = 0; slot < 36; slot++) {
            if (!inv.getItem(slot).is(Items.TOTEM_OF_UNDYING)) continue;
            InventoryUtil.swapToOffHand(InventoryUtil.toScreenSlot(slot));
            return true;
        }
        return false;
    }
}
