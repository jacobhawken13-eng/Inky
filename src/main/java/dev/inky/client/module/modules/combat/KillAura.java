package dev.inky.client.module.modules.combat;

import dev.inky.client.core.FriendManager;
import dev.inky.client.core.RotationManager;
import dev.inky.client.core.TargetTracker;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.module.modules.player.AutoEat;
import dev.inky.client.util.CombatUtil;
import dev.inky.client.util.InventoryUtil;
import dev.inky.client.util.PlayerUtil;
import dev.inky.client.util.RotationUtil;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Attacks nearby entities automatically.
 *
 * <p>Separate through-walls range, selectable priority, randomised rate, silent or client
 * rotation, and optional weapon switching with swap-back. Like Meteor's KillAura it can require a
 * weapon in hand or the attack key held, pauses while you eat or use an item, and can skip named,
 * tamed and baby mobs.
 */
public class KillAura extends Module {

    public enum Priority { CLOSEST, LOWEST_HEALTH, CLOSEST_ANGLE }
    public enum Rotate   { SILENT, CLIENT, NONE }

    public final NumberSetting<Float>   range      = register(new NumberSetting<>("Range", "Line-of-sight attack range", 4.2f, 1.0, 6.0));
    public final NumberSetting<Float>   wallRange  = register(new NumberSetting<>("Wall Range", "Through-walls attack range", 3.0f, 0.0, 6.0));
    public final BooleanSetting         players    = register(new BooleanSetting("Players", "Target players", true));
    public final BooleanSetting         mobs       = register(new BooleanSetting("Mobs", "Target hostile and neutral mobs", true));
    public final BooleanSetting         animals    = register(new BooleanSetting("Animals", "Target passive animals", false));
    public final BooleanSetting         ignoreNamed = register(new BooleanSetting("Ignore Named", "Skip mobs with a name tag", false));
    public final BooleanSetting         ignoreTamed = register(new BooleanSetting("Ignore Tamed", "Skip pets that belong to someone", true));
    public final BooleanSetting         ignoreBabies = register(new BooleanSetting("Ignore Babies", "Skip baby mobs and animals", false));
    public final EnumSetting<Priority>  priority   = register(new EnumSetting<>("Priority", "Target selection", Priority.CLOSEST_ANGLE));
    public final NumberSetting<Integer> predictTicks = register(new NumberSetting<>("Predict", "Aim where the target will be this many ticks ahead: the look goes out now and the hit follows a tick later (0 = off)", 1, 0, 4));
    public final NumberSetting<Integer> maxTargets = register(new NumberSetting<>("Max Targets", "Entities hit per cycle", 1, 1, 8));
    public final NumberSetting<Float>   minCps     = register(new NumberSetting<>("Min CPS", "Minimum attacks per second", 8f, 1f, 20f));
    public final NumberSetting<Float>   maxCps     = register(new NumberSetting<>("Max CPS", "Maximum attacks per second", 12f, 1f, 20f));
    public final BooleanSetting         syncCooldown = register(new BooleanSetting("Sync Cooldown", "Wait for the vanilla cooldown", true));
    public final EnumSetting<Rotate>    rotate     = register(new EnumSetting<>("Rotate", "Rotation mode", Rotate.SILENT));
    public final BooleanSetting         weaponOnly = register(new BooleanSetting("Weapon Only", "Only attack while holding a sword, axe, spear, mace or trident", false));
    public final BooleanSetting         onlyOnClick = register(new BooleanSetting("Only On Click", "Only attack while the attack key is held", false));
    public final BooleanSetting         pauseOnUse = register(new BooleanSetting("Pause On Use", "Do not attack while eating, drinking, blocking or drawing a bow", true));
    public final BooleanSetting         autoSwitch = register(new BooleanSetting("Auto Switch", "Swap to the strongest weapon", false));
    public final BooleanSetting         swapBack   = register(new BooleanSetting("Swap Back", "Return to the previous slot", true));

    private final Random random = new Random();
    private long lastAttack;
    private long nextDelayMs;

    public KillAura() {
        super("KillAura", "Attacks entities in range automatically", Category.COMBAT);
        swapBack.visibleWhen(autoSwitch::get);
    }

    /** A candidate plus its precomputed sort key. */
    private record Candidate(LivingEntity entity, double key) {}

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;
        if (mc.gui.screen() != null) return;
        if (onlyOnClick.get() && !mc.options.keyAttack.isDown()) return;
        if (pauseOnUse.get() && (mc.player.isUsingItem() || AutoEat.isEating())) return;
        if (weaponOnly.get() && !autoSwitch.get() && !isWeapon(mc.player.getMainHandItem())) return;

        if (syncCooldown.get() && mc.player.getAttackStrengthScale(0f) < 1.0f) return;
        long now = System.currentTimeMillis();
        if (now - lastAttack < nextDelayMs) return;

        double scan = Math.max(range.asDouble(), wallRange.asDouble());
        List<LivingEntity> nearby = PlayerUtil.getNearbyLiving(scan);
        if (nearby.isEmpty()) return;

        // Sort keys are computed once per entity rather than inside the comparator. A comparator
        // that raycasts or derives rotations gets called O(n log n) times, not n.
        List<Candidate> candidates = new ArrayList<>();
        for (LivingEntity t : nearby) {
            if (!isValidTarget(t)) continue;
            candidates.add(new Candidate(t, sortKey(t)));
        }
        if (candidates.isEmpty()) return;
        candidates.sort(Comparator.comparingDouble(Candidate::key));

        int prevSlot = mc.player.getInventory().getSelectedSlot();
        boolean switched = false;
        if (autoSwitch.get()) {
            int weapon = InventoryUtil.findBestWeapon();
            if (weapon != -1 && weapon != prevSlot) {
                InventoryUtil.switchToSlot(weapon);
                switched = true;
            }
        }
        if (weaponOnly.get() && !isWeapon(mc.player.getMainHandItem())) {
            if (switched) InventoryUtil.switchToSlot(prevSlot);
            return;
        }

        LivingEntity primary = candidates.get(0).entity();
        TargetTracker.set(primary);

        float[] rots = RotationUtil.getPredictedRotations(mc.player, primary, predictTicks.asInt());
        switch (rotate.getValue()) {
            case SILENT -> RotationManager.INSTANCE.request(rots[0], rots[1], 100);
            case CLIENT -> {
                mc.player.setYRot(rots[0]);
                mc.player.setXRot(Mth.clamp(rots[1], -90f, 90f));
            }
            case NONE -> { }
        }

        // The server checks a hit against the look in your last movement packet. With a rotation,
        // the look goes out in this tick's packet and the hit follows once the server has it; a
        // hit sent first missed on the server side and was flagged as a hitbox violation.
        boolean needLook = rotate.getValue() != Rotate.NONE;
        int hits = 0;
        for (Candidate c : candidates) {
            if (hits >= maxTargets.asInt()) break;
            if (needLook && !RotationManager.INSTANCE.lookHits(c.entity().getBoundingBox(), scan)) continue;
            Criticals crits = Criticals.INSTANCE;
            if (crits != null && !crits.allowAttack(c.entity())) break; // jumping for a critical: hit on the way down
            mc.gameMode.attack(mc.player, c.entity());
            mc.player.swing(InteractionHand.MAIN_HAND);
            hits++;
        }

        if (switched && swapBack.get()) InventoryUtil.switchToSlot(prevSlot);
        if (hits == 0) return; // try again next tick, without spending the attack delay

        lastAttack = now;
        nextDelayMs = rollDelay();
    }

    private static boolean isWeapon(ItemStack stack) {
        return stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES) || stack.is(ItemTags.SPEARS)
            || stack.is(Items.MACE) || stack.is(Items.TRIDENT);
    }

    private double sortKey(LivingEntity t) {
        return switch (priority.getValue()) {
            case CLOSEST       -> mc.player.distanceToSqr(t);
            case LOWEST_HEALTH -> t.getHealth();
            case CLOSEST_ANGLE -> {
                float[] r = RotationUtil.getEntityRotations(mc.player, t);
                yield RotationUtil.angleDifference(mc.player.getYRot(), r[0]);
            }
        };
    }

    private boolean isValidTarget(LivingEntity t) {
        if (t == mc.player || !t.isAlive()) return false;
        if (FriendManager.INSTANCE.isFriend(t)) return false;

        boolean isPlayer = t instanceof Player;
        boolean isAnimal = CombatUtil.isAnimal(t);
        boolean isMob    = !isPlayer && !isAnimal;

        if (isPlayer && !players.get()) return false;
        if (isAnimal && !animals.get()) return false;
        if (isMob    && !mobs.get())    return false;
        if (isPlayer && (((Player) t).isCreative() || t.isSpectator())) return false;
        if (!isPlayer) {
            if (ignoreNamed.get() && t.hasCustomName()) return false;
            if (ignoreTamed.get() && t instanceof OwnableEntity pet && pet.getOwnerReference() != null) return false;
            if (ignoreBabies.get() && t.isBaby()) return false;
        }

        double dist = mc.player.distanceTo(t);
        // Cheap range test first; the line-of-sight raycast only runs for entities that pass it.
        if (dist > Math.max(range.asDouble(), wallRange.asDouble())) return false;
        double max = PlayerUtil.hasLineOfSight(t) ? range.asDouble() : wallRange.asDouble();
        return dist <= max;
    }

    private long rollDelay() {
        float lo = Math.min(minCps.asFloat(), maxCps.asFloat());
        float hi = Math.max(minCps.asFloat(), maxCps.asFloat());
        float cps = lo + random.nextFloat() * (hi - lo);
        return (long) (1000f / Math.max(0.1f, cps));
    }
}
