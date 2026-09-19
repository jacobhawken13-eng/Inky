package dev.inky.client.module.modules.player;

import dev.inky.client.InkyClient;
import dev.inky.client.core.RotationManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.CombatUtil;
import dev.inky.client.util.InventoryUtil;
import dev.inky.client.util.PlayerUtil;
import dev.inky.client.util.RotationUtil;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * AFK mob farming at a grinder.
 *
 * <p>Stand where the mobs arrive and turn it on. It hits the closest mob in reach, but only when
 * the attack cooldown is full, so every swing does full damage and sweeps; spamming clicks at a
 * farm does a fraction of the damage. Max Mob Health waits for fall-damage XP farms to soften
 * mobs first, so you get the XP without killing them too early.
 *
 * <p>Your spot is remembered when you turn it on. Return To Spot walks back there after
 * knockback, and Collect Drops walks to items on the floor nearby and back. It never attacks
 * players, villagers, pets or armour stands, pauses while AutoEat eats, stops before the weapon
 * breaks (for mending swords) and stops at low health. Keeps working with the game tabbed out.
 */
public class MobFarm extends Module {

    public static MobFarm INSTANCE;

    public final NumberSetting<Float> range = register(new NumberSetting<>("Range",
        "Attack reach in blocks, measured to the mob's hitbox; survival reach is 3", 3.0f, 1f, 6f));
    public final BooleanSetting hostile = register(new BooleanSetting("Hostile Mobs",
        "Zombies, skeletons, spiders, creepers, blazes, slimes and other monsters", true));
    public final BooleanSetting neutral = register(new BooleanSetting("Neutral Mobs",
        "Endermen, zombified piglins, iron golems and other mobs that only fight back when hit", false));
    public final BooleanSetting animals = register(new BooleanSetting("Animals",
        "Cows, pigs, sheep, chickens and other animals, for food farms", false));
    public final NumberSetting<Float> maxHealth = register(new NumberSetting<>("Max Mob Health",
        "Only hit mobs at or below this health (0 hits any); 1 suits fall-damage XP farms", 0f, 0f, 40f));
    public final BooleanSetting throughWalls = register(new BooleanSetting("Through Walls",
        "Also hit mobs you cannot see", false));
    public final BooleanSetting ignoreNamed = register(new BooleanSetting("Ignore Named",
        "Never hit mobs with a name tag", true));
    public final BooleanSetting ignoreBabies = register(new BooleanSetting("Ignore Babies",
        "Never hit baby mobs (handy for animal breeding pens)", false));
    public final BooleanSetting autoWeapon = register(new BooleanSetting("Auto Weapon",
        "Hold the strongest weapon in your hotbar", true));
    public final BooleanSetting saveWeapon = register(new BooleanSetting("Save Weapon",
        "Never swing a weapon that is about to break", true));
    public final NumberSetting<Integer> saveAt = register(new NumberSetting<>("Save At",
        "Uses left at which a weapon is put away", 10, 1, 200));
    public final BooleanSetting returnToSpot = register(new BooleanSetting("Return To Spot",
        "Walk back to where you turned it on after being knocked away", true));
    public final BooleanSetting collect = register(new BooleanSetting("Collect Drops",
        "Walk to dropped items near your spot, then back", false));
    public final NumberSetting<Float> collectRadius = register(new NumberSetting<>("Collect Radius",
        "How far from your spot to fetch items, in blocks", 5f, 1f, 16f));
    public final NumberSetting<Float> stopHealth = register(new NumberSetting<>("Stop At Health",
        "Turn off when your health drops to this (0 never)", 6f, 0f, 19f));
    public final BooleanSetting background = register(new BooleanSetting("Work In Background",
        "Keep farming with the game tabbed out, without opening the pause menu", true));

    private Vec3 anchor;
    private Vec3 walkTarget;
    private int kills, ticks;
    /** Entity id to the tick it was last hit, so its death can be counted. */
    private final Map<Integer, Integer> recentHits = new HashMap<>();
    private int itemTargetId = -1, itemTicks;
    private final Set<Integer> skippedItems = new HashSet<>();
    private boolean warnedWeapon;

    public MobFarm() {
        super("MobFarm", "AFK mob farming: full-strength hits at your grinder, drop pickup and weapon saving", Category.PLAYER);
        INSTANCE = this;
        saveAt.visibleWhen(saveWeapon::get);
        collectRadius.visibleWhen(collect::get);
    }

    @Override
    protected void onEnable() {
        kills = 0;
        recentHits.clear();
        skippedItems.clear();
        itemTargetId = -1;
        walkTarget = null;
        warnedWeapon = false;
        anchor = mc.player != null ? mc.player.position() : null;
    }

    @Override
    protected void onDisable() {
        walkTarget = null;
        recentHits.clear();
    }

    @Override
    public void onWorldChanged() {
        anchor = null;
        walkTarget = null;
        recentHits.clear();
        skippedItems.clear();
    }

    @Override
    public String getInfo() {
        return kills + (kills == 1 ? " kill" : " kills");
    }

    public int kills() { return kills; }
    public Vec3 anchor() { return anchor; }

    /** True while the lost-focus pause should be skipped so farming continues in the background. */
    public boolean keepRunningUnfocused() {
        return isEnabled() && background.get();
    }

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null) return;
        ticks++;
        if (anchor == null) anchor = p.position();

        if (stopHealth.asFloat() > 0f && p.getHealth() <= stopHealth.asFloat()) {
            stop("MobFarm stopped: your health is low");
            return;
        }
        countKills();
        walkTarget = pickWalkTarget(p);

        if (mc.gui.screen() != null) return;
        if (p.isUsingItem() || AutoEat.isEating()) return;
        // Vanilla scales damage by this; only a full bar gives full damage and a sweep.
        if (p.getAttackStrengthScale(0.5f) < 1f) return;

        LivingEntity target = pickTarget(p);
        if (target == null || !readyWeapon(p)) return;

        float[] rots = RotationUtil.getEntityRotations(p, target);
        RotationManager.INSTANCE.request(rots[0], rots[1], 100);
        // The look goes out in this tick's movement packet; hit once the server has it.
        if (!RotationManager.INSTANCE.lookHits(target.getBoundingBox(), p.entityInteractionRange())) return;
        mc.gameMode.attack(p, target);
        p.swing(InteractionHand.MAIN_HAND);
        recentHits.put(target.getId(), ticks);
    }

    private void stop(String message) {
        InkyClient.NOTIFICATIONS.push(message, false);
        InkyClient.LOG.info("[MobFarm] {} ({} kills)", message, kills);
        disable();
    }

    /** A mob we hit recently that is now dying counts as a kill; forget anything else after 5 s. */
    private void countKills() {
        var it = recentHits.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            Entity entity = mc.level.getEntity(e.getKey());
            if (entity instanceof LivingEntity living && living.isDeadOrDying()) {
                kills++;
                it.remove();
            } else if (entity == null || ticks - e.getValue() > 100) {
                it.remove();
            }
        }
    }

    // -- Targets ------------------------------------------------------------------------

    private LivingEntity pickTarget(LocalPlayer p) {
        LivingEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (LivingEntity t : PlayerUtil.getNearbyLiving(range.asDouble() + 4)) {
            if (!wanted(t)) continue;
            double d = reach(p, t);
            if (d > range.asDouble() || d >= bestDistance) continue;
            if (!throughWalls.get() && !visible(p, t)) continue;
            best = t;
            bestDistance = d;
        }
        return best;
    }

    private boolean wanted(LivingEntity t) {
        if (!(t instanceof Mob) || !t.isAlive() || t instanceof AbstractVillager) return false;
        if (t instanceof OwnableEntity pet && pet.getOwnerReference() != null) return false;
        // Neutral is checked first: zombified piglins are both, and hitting one angers them all.
        boolean kind;
        if (t instanceof NeutralMob) kind = neutral.get();
        else if (t instanceof Enemy) kind = hostile.get();
        else if (t instanceof Animal) kind = animals.get();
        else kind = false;
        if (!kind) return false;
        if (ignoreNamed.get() && t.hasCustomName()) return false;
        if (ignoreBabies.get() && t.isBaby()) return false;
        return maxHealth.asFloat() <= 0f || t.getHealth() <= maxHealth.asFloat();
    }

    /** Distance from your eyes to the nearest point of the mob's hitbox, as the server measures reach. */
    private static double reach(LocalPlayer p, LivingEntity t) {
        Vec3 eye = p.getEyePosition();
        return eye.distanceTo(closest(t.getBoundingBox(), eye));
    }

    private static Vec3 closest(AABB box, Vec3 point) {
        return new Vec3(
            Math.max(box.minX, Math.min(point.x, box.maxX)),
            Math.max(box.minY, Math.min(point.y, box.maxY)),
            Math.max(box.minZ, Math.min(point.z, box.maxZ)));
    }

    /** Visible if any of the hitbox centre, its nearest point or the mob's eyes can be seen. */
    private boolean visible(LocalPlayer p, LivingEntity t) {
        Vec3 eye = p.getEyePosition();
        AABB box = t.getBoundingBox();
        return clear(p, eye, box.getCenter()) || clear(p, eye, closest(box.deflate(0.05), eye)) || clear(p, eye, t.getEyePosition());
    }

    private boolean clear(LocalPlayer p, Vec3 from, Vec3 to) {
        return mc.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p))
            .getType() == HitResult.Type.MISS;
    }

    // -- Weapon -------------------------------------------------------------------------

    private boolean protectedWeapon(ItemStack stack) {
        return saveWeapon.get() && stack.isDamageableItem() && stack.getMaxDamage() - stack.getDamageValue() <= saveAt.asInt();
    }

    /** Selects the strongest safe weapon. Returns false when the only thing to swing is about to break. */
    private boolean readyWeapon(LocalPlayer p) {
        var inv = p.getInventory();
        if (autoWeapon.get()) {
            int selected = inv.getSelectedSlot();
            int best = protectedWeapon(inv.getItem(selected)) ? -1 : selected;
            double bestDamage = best < 0 ? -1 : CombatUtil.getAttackDamage(inv.getItem(selected));
            boolean skippedOne = false;
            for (int i = 0; i < 9; i++) {
                ItemStack stack = inv.getItem(i);
                if (protectedWeapon(stack)) { skippedOne = true; continue; }
                double damage = CombatUtil.getAttackDamage(stack);
                if (damage > bestDamage) { bestDamage = damage; best = i; }
            }
            if (skippedOne && !warnedWeapon) {
                warnedWeapon = true;
                InkyClient.NOTIFICATIONS.push("MobFarm: put away a weapon that is about to break", false);
            }
            if (best >= 0) InventoryUtil.switchToSlot(best);
        }
        if (protectedWeapon(p.getMainHandItem())) {
            stop("MobFarm stopped: your weapon is about to break");
            return false;
        }
        return true;
    }

    // -- Walking ------------------------------------------------------------------------

    private Vec3 pickWalkTarget(LocalPlayer p) {
        if (anchor == null || p.isPassenger() || p.getAbilities().flying || p.isFallFlying()) return null;
        if (collect.get()) {
            ItemEntity item = nearestItem(p);
            if (item != null) return item.position();
        }
        if (returnToSpot.get() && horizontal(p.position(), anchor) > 0.35) return anchor;
        return null;
    }

    /** The item being fetched, or the nearest reachable one near your spot. Gives up on one after 4 s. */
    private ItemEntity nearestItem(LocalPlayer p) {
        if (itemTargetId != -1) {
            Entity e = mc.level.getEntity(itemTargetId);
            if (!(e instanceof ItemEntity item) || !item.isAlive()) {
                itemTargetId = -1;
            } else if (++itemTicks > 80) {
                skippedItems.add(itemTargetId);
                itemTargetId = -1;
            } else {
                return item;
            }
        }
        double radius = collectRadius.asDouble();
        ItemEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof ItemEntity item) || !item.isAlive() || skippedItems.contains(item.getId())) continue;
            if (horizontal(item.position(), anchor) > radius || Math.abs(item.getY() - anchor.y) > 1.0) continue;
            if (!clear(p, p.position().add(0, 0.5, 0), item.position().add(0, 0.25, 0))) continue;
            double d = item.distanceToSqr(p);
            if (d < bestDistance) { bestDistance = d; best = item; }
        }
        if (best != null) { itemTargetId = best.getId(); itemTicks = 0; }
        return best;
    }

    private static double horizontal(Vec3 a, Vec3 b) {
        double dx = a.x - b.x, dz = a.z - b.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /**
     * Movement keys that walk toward the current target, or null to leave the keys alone. Called
     * from the keyboard-input hook. Your own movement keys always win.
     */
    public boolean[] walkKeys(LocalPlayer p, Input keys) {
        if (!isEnabled() || walkTarget == null) return null;
        if (keys.forward() || keys.backward() || keys.left() || keys.right()) return null;
        double dx = walkTarget.x - p.getX(), dz = walkTarget.z - p.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.2) return new boolean[4];
        dx /= len;
        dz /= len;
        // Split the direction into your own forward and left axes, as vanilla's input rotation does.
        double yaw = Math.toRadians(p.getYRot());
        double forward = -Math.sin(yaw) * dx + Math.cos(yaw) * dz;
        double left = Math.cos(yaw) * dx + Math.sin(yaw) * dz;
        return new boolean[] { forward > 0.38, forward < -0.38, left > 0.38, left < -0.38 };
    }
}
