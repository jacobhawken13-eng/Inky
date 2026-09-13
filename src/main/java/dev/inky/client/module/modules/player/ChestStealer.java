package dev.inky.client.module.modules.player;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;

public class ChestStealer extends Module {

    public final NumberSetting<Integer> delayTicks = register(
        new NumberSetting<>("Delay", "Ticks between each item taken", 1, 0, 10)
    );
    public final BooleanSetting closeWhenDone = register(
        new BooleanSetting("Close When Done", "Close the container once emptied", true)
    );

    private int tickCounter;

    public ChestStealer() {
        super("ChestStealer", "Loots open containers into your inventory", Category.PLAYER);
    }

    @Override
    protected void onEnable() { tickCounter = 0; }

    public void onEvent(TickEvent event) {
        if (mc.player == null) return;

        AbstractContainerMenu menu = mc.player.containerMenu;
        if (!(menu instanceof ChestMenu chest)) return;

        if (++tickCounter <= delayTicks.asInt()) return;
        tickCounter = 0;

        int containerSize = chest.getRowCount() * 9;

        // Always scan from the top. Advancing a stored cursor assumed the click took effect
        // immediately, so a full player inventory silently skipped items and then reported done.
        for (int slot = 0; slot < containerSize; slot++) {
            if (chest.getSlot(slot).getItem().isEmpty()) continue;
            InventoryUtil.quickMove(slot);
            return;
        }

        if (closeWhenDone.get()) mc.player.closeContainer();
        disable();
    }
}
