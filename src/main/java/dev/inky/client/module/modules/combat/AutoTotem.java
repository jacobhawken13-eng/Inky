package dev.inky.client.module.modules.combat;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class AutoTotem extends Module {

    /** Ticks to wait after a swap before trying again, so we do not spam the server. */
    private static final int COOLDOWN_TICKS = 10;

    public final NumberSetting<Float> healthThreshold = register(
        new NumberSetting<>("Health Threshold", "Swap when HP falls below this", 8.0f, 1.0, 20.0));
    public final BooleanSetting alwaysKeep = register(
        new BooleanSetting("Always Keep", "Keep a totem in the off-hand at all times", true));

    private int cooldown;

    public AutoTotem() {
        super("AutoTotem", "Keeps a totem of undying in your off-hand", Category.COMBAT);
    }

    @Override protected void onEnable() { cooldown = 0; }

    public void onEvent(TickEvent event) {
        if (mc.player == null) return;
        if (mc.gui.screen() != null) return; // do not fight an open inventory

        if (cooldown > 0) { cooldown--; return; }

        ItemStack offHand = mc.player.getItemBySlot(EquipmentSlot.OFFHAND);
        if (offHand.is(Items.TOTEM_OF_UNDYING)) return;

        boolean needed = alwaysKeep.get() || mc.player.getHealth() <= healthThreshold.asFloat();
        if (!needed) return;

        // A swap takes a server round trip to show up. Without a cooldown this fired every tick
        // until it did, which is twenty inventory packets a second.
        if (swapTotem()) cooldown = COOLDOWN_TICKS;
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
