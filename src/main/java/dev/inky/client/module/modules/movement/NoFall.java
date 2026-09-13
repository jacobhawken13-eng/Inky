package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.BlockUtil;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;

/**
 * Prevents fall damage, with several methods for different environments.
 *
 * <ul>
 *   <li>PACKET flips the outgoing move packet onGround flag while falling fast. Works where the
 *       server trusts that flag.</li>
 *   <li>CANCEL cancels the fall-damage call directly. The reliable option in singleplayer, where
 *       the integrated server recomputes damage itself and ignores packet spoofing.</li>
 *   <li>AIR_PLACE puts a block under you before you land.</li>
 *   <li>BUCKET drops water below you before you land.</li>
 * </ul>
 */
public class NoFall extends Module {

    public enum Mode { PACKET, CANCEL, AIR_PLACE, BUCKET }

    public static NoFall INSTANCE;

    public final EnumSetting<Mode>      mode    = register(new EnumSetting<>("Mode", "Prevention method", Mode.PACKET));
    public final NumberSetting<Float>   minFall = register(new NumberSetting<>("Min Fall", "Fall distance before acting", 3.0f, 0.0, 10.0));
    public final NumberSetting<Integer> reach   = register(new NumberSetting<>("Reach", "How far below the ground may be", 4, 1, 6));

    public NoFall() {
        super("NoFall", "Prevents fall damage", Category.MOVEMENT);
        INSTANCE = this;
    }

    /** True when the packet mixin should spoof the onGround flag this tick. */
    public boolean shouldSpoofGround() {
        return isEnabled() && mode.getValue() == Mode.PACKET
            && mc.player != null && mc.player.getDeltaMovement().y < -0.5;
    }

    /** True when the fall-damage cancel mixin should fire. */
    public boolean shouldCancelDamage() {
        return isEnabled() && mode.getValue() == Mode.CANCEL;
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        Mode m = mode.getValue();
        if (m != Mode.AIR_PLACE && m != Mode.BUCKET) return;

        if (mc.player.onGround()) return;
        if (mc.player.getDeltaMovement().y >= 0) return;
        if (mc.player.fallDistance < minFall.asFloat()) return;

        BlockPos ground = firstSolidBelow();
        if (ground == null) return;
        double distance = mc.player.getY() - (ground.getY() + 1);
        if (distance < 0 || distance > reach.asInt()) return;

        int slot = m == Mode.BUCKET
                ? InventoryUtil.findItemHotbar(Items.WATER_BUCKET)
                : BlockUtil.findPlaceableBlock();
        if (slot == -1) return;

        int prev = mc.player.getInventory().getSelectedSlot();
        InventoryUtil.switchToSlot(slot);
        BlockUtil.placeBlockOnTopOf(ground);
        InventoryUtil.switchToSlot(prev);
    }

    private BlockPos firstSolidBelow() {
        BlockPos feet = mc.player.blockPosition();
        for (int i = 1; i <= 8; i++) {
            BlockPos p = feet.below(i);
            if (BlockUtil.isSolid(p)) return p;
        }
        return null;
    }
}
