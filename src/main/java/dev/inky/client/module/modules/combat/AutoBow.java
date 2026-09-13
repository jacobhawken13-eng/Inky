package dev.inky.client.module.modules.combat;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.EntityHitResult;

/**
 * Releases the bow once it is drawn far enough.
 *
 * <p>Uses the game mode release call, which fires the arrow the same way letting go of the
 * button does. Holding the use key down afterwards starts the next draw, so holding right click
 * shoots repeatedly.
 */
public class AutoBow extends Module {

    public final NumberSetting<Integer> chargeTicks = register(
        new NumberSetting<>("Charge", "Ticks to draw before releasing", 20, 3, 40));
    public final BooleanSetting onlyWithTarget = register(
        new BooleanSetting("Only With Target", "Release only when aiming at an entity", false));

    public AutoBow() {
        super("AutoBow", "Releases the bow at full draw", Category.COMBAT);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.gameMode == null) return;
        if (!mc.player.isUsingItem() || !mc.player.getUseItem().is(Items.BOW)) return;
        if (onlyWithTarget.get() && !(mc.hitResult instanceof EntityHitResult)) return;

        if (mc.player.getTicksUsingItem() >= chargeTicks.asInt()) {
            mc.gameMode.releaseUsingItem(mc.player);
        }
    }
}
