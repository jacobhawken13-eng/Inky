package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/**
 * Walk on water and lava.
 *
 * <p>The liquid-block mixin gives the chosen fluids a solid collision shape for the local player
 * while they are above the surface and not sneaking, so the normal physics stands you on it.
 * Sneak to sink. If you end up submerged, Swim To Surface lifts you back up.
 */
public class Jesus extends Module {

    public static Jesus INSTANCE;

    public final BooleanSetting water = register(new BooleanSetting("Water", "Walk on water", true));
    public final BooleanSetting lava = register(new BooleanSetting("Lava", "Walk on lava", true));
    public final BooleanSetting swimUp = register(new BooleanSetting("Swim To Surface",
        "Rise back to the surface when you are under", true));

    public Jesus() {
        super("Jesus", "Walk on water and lava", Category.MOVEMENT);
        INSTANCE = this;
    }

    /** True when this fluid block should be solid underfoot for the local player. */
    public boolean solidFor(BlockState state) {
        if (!isEnabled()) return false;
        FluidState fluid = state.getFluidState();
        if (fluid.is(FluidTags.WATER)) return water.get();
        if (fluid.is(FluidTags.LAVA)) return lava.get();
        return false;
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || !swimUp.get() || mc.player.isShiftKeyDown()) return;
        boolean submerged = (water.get() && mc.player.isInWater()) || (lava.get() && mc.player.isInLava());
        if (submerged) {
            var v = mc.player.getDeltaMovement();
            mc.player.setDeltaMovement(v.x, Math.max(v.y, 0.11), v.z);
        }
    }
}
