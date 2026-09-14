package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/**
 * Walk on water, lava and powder snow.
 *
 * <p>The liquid and powder snow mixins give those blocks a full collision box for the local player
 * while they are above the surface, so ordinary walking physics stands you on it (the same way the
 * game lets striders walk on lava and leather boots walk on powder snow).
 *
 * <p>You drop in on purpose by sneaking. As in Meteor's Jesus you also drop in when falling from
 * high up (landing on a solid surface would hurt, the liquid does not), into water while burning
 * to put the fire out, and optionally into lava while you have Fire Resistance.
 */
public class Jesus extends Module {

    public static Jesus INSTANCE;

    public final BooleanSetting water = register(new BooleanSetting("Water", "Walk on water", true));
    public final BooleanSetting lava = register(new BooleanSetting("Lava", "Walk on lava", true));
    public final BooleanSetting powderSnow = register(new BooleanSetting("Powder Snow",
        "Walk on powder snow without leather boots", true));
    public final BooleanSetting swimUp = register(new BooleanSetting("Swim To Surface",
        "Rise back to the surface when you are under", true));
    public final BooleanSetting dipOnFall = register(new BooleanSetting("Dip On Fall",
        "Fall into the liquid instead of landing on it when falling from high up, so the fall does not hurt", true));
    public final NumberSetting<Float> dipHeight = register(new NumberSetting<>("Dip Height",
        "Falls longer than this many blocks go into the liquid", 3f, 1f, 20f));
    public final BooleanSetting dipIfBurning = register(new BooleanSetting("Dip If Burning",
        "Go into water while you are on fire, to put it out", true));
    public final BooleanSetting lavaWithFireRes = register(new BooleanSetting("Swim Lava With Fire Resistance",
        "Treat lava normally while you have Fire Resistance", false));

    public Jesus() {
        super("Jesus", "Walk on water, lava and powder snow", Category.MOVEMENT);
        INSTANCE = this;
        dipHeight.visibleWhen(dipOnFall::get);
    }

    private boolean dropping(LocalPlayer p) {
        return p.isShiftKeyDown() || p.getAbilities().flying || p.isSpectator()
            || (dipOnFall.get() && p.fallDistance > dipHeight.asFloat());
    }

    /** True when this fluid block should be solid underfoot for the local player. */
    public boolean solidFor(BlockState state) {
        LocalPlayer p = mc.player;
        if (!isEnabled() || p == null || dropping(p)) return false;
        FluidState fluid = state.getFluidState();
        if (fluid.is(FluidTags.WATER)) return water.get() && !(dipIfBurning.get() && p.isOnFire());
        if (fluid.is(FluidTags.LAVA)) return lava.get() && !(lavaWithFireRes.get() && p.hasEffect(MobEffects.FIRE_RESISTANCE));
        return false;
    }

    /** True when powder snow should be solid underfoot for the local player. */
    public boolean solidPowderSnow() {
        LocalPlayer p = mc.player;
        return isEnabled() && powderSnow.get() && p != null && !dropping(p);
    }

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p == null || !swimUp.get() || p.isShiftKeyDown()) return;
        boolean inWater = water.get() && p.isInWater() && !(dipIfBurning.get() && p.isOnFire());
        boolean inLava = lava.get() && p.isInLava() && !(lavaWithFireRes.get() && p.hasEffect(MobEffects.FIRE_RESISTANCE));
        if (inWater || inLava) {
            var v = p.getDeltaMovement();
            p.setDeltaMovement(v.x, Math.max(v.y, 0.11), v.z);
        }
    }
}
