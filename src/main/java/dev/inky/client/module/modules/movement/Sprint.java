package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.player.LocalPlayer;

/**
 * Sprints for you.
 *
 * <p>The game's rules, for reference: you can start sprinting while moving forward with more than
 * 3 hunger bars (or in creative), when not sneaking, not using an item that slows you and not
 * gliding. You stop when you stop moving forward, run into a wall (clipping a corner does not
 * count) or run out of food. A sprinting hit deals extra knockback, then cuts your speed to 60%
 * and ends the sprint.
 *
 * <ul>
 *   <li><b>Strict</b> follows those rules exactly, like holding the sprint key.</li>
 *   <li><b>Omni</b> also sprints sideways and backwards (Meteor's Rage mode).</li>
 * </ul>
 * Keep Sprint skips the slowdown and the sprint stop after a hit. NoSlow's switches for items,
 * sneaking and hunger are respected.
 */
public class Sprint extends Module {

    public static Sprint INSTANCE;

    public enum Mode { STRICT, OMNI }

    public final EnumSetting<Mode> mode = register(new EnumSetting<>("Mode",
        "Strict sprints like holding the sprint key; Omni sprints in every direction", Mode.STRICT));
    public final BooleanSetting keepSprint = register(new BooleanSetting("Keep Sprint",
        "Keep sprinting and your speed after hitting something", false));
    public final BooleanSetting stopInWater = register(new BooleanSetting("Stop In Water",
        "Omni: do not sprint while wading in water (swimming still works)", true));

    public Sprint() {
        super("Sprint", "Sprints automatically whenever you move", Category.MOVEMENT);
        INSTANCE = this;
        stopInWater.visibleWhen(() -> mode.getValue() == Mode.OMNI);
    }

    private boolean canSprint(LocalPlayer p) {
        if (p.isPassenger() || p.isFallFlying()) return false;
        NoSlow noSlow = NoSlow.INSTANCE;
        boolean fed = p.getFoodData().hasEnoughFood() || p.getAbilities().mayfly || (noSlow != null && noSlow.sprintHungry());
        if (!fed) return false;
        if (p.isCrouching() && !p.isUnderWater() && !(noSlow != null && noSlow.noSneakSlow())) return false;
        if (p.isUsingItem() && !(noSlow != null && noSlow.noItemSlow())) return false;
        var keys = p.input.keyPresses;
        if (mode.getValue() == Mode.STRICT) {
            // The rest of the game's own rules (LocalPlayer.isSprintingPossible): Blindness stops
            // you sprinting, and so does wading in water unless you are flying or swimming under it.
            if (p.hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS)) return false;
            if (p.isInWater() && !p.isUnderWater() && !p.getAbilities().flying) return false;
        }
        if (mode.getValue() == Mode.OMNI) {
            if (stopInWater.get() && p.isInWater() && !p.isSwimming()) return false;
            return keys.forward() || keys.backward() || keys.left() || keys.right();
        }
        return p.input.hasForwardImpulse() && !(p.horizontalCollision && !p.minorHorizontalCollision);
    }

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p != null && !p.isSprinting() && canSprint(p)) p.setSprinting(true);
    }

    /** Omni: keep the sprint the game would drop because you are not moving forward. */
    public boolean holdSprint(LocalPlayer p) {
        return isEnabled() && mode.getValue() == Mode.OMNI && canSprint(p);
    }

    public boolean keepSprintOnHit() {
        return isEnabled() && keepSprint.get();
    }

    @Override
    protected void onDisable() {
        if (mc.player != null && !mc.options.keySprint.isDown()) mc.player.setSprinting(false);
    }
}
