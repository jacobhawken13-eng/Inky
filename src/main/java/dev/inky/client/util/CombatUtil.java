package dev.inky.client.util;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

public final class CombatUtil {

    private CombatUtil() {}

    /**
     * Approximate explosion damage an end crystal at {@code crystalPos} would deal to
     * {@code target}.
     *
     * <p>This is deliberately an estimate. It models distance falloff with the vanilla curve but
     * does not raycast for exposure, and it approximates armour with a flat reduction rather than
     * the real armour-plus-toughness formula, so it ignores Resistance and Blast Protection.
     * Treat it as a ranking heuristic between candidate positions, not a damage prediction.
     */
    public static float calculateCrystalDamage(Vec3 crystalPos, LivingEntity target) {
        Vec3 targetPos = target.position().add(0, target.getBbHeight() / 2.0, 0);
        float dist   = (float) crystalPos.distanceTo(targetPos);
        float radius = 6f;
        if (dist > radius) return 0f;

        double exposure  = 1.0 - (dist / radius);
        double rawDamage = (exposure * exposure + exposure) / 2.0 * 7.0 * (radius * 2) + 1;
        double armourMod = 1.0 - (target.getArmorValue() / 25.0);
        return (float) (rawDamage * armourMod);
    }

    /** True when a crystal may be placed on {@code base}: obsidian or bedrock with air above. */
    public static boolean isValidCrystalPos(BlockPos base, Level level) {
        var baseState = level.getBlockState(base);
        if (!baseState.is(Blocks.OBSIDIAN) && !baseState.is(Blocks.BEDROCK)) return false;
        return level.getBlockState(base.above()).isAir()
            && level.getBlockState(base.above(2)).isAir();
    }

    /** True if the entity is another living player. */
    public static boolean isHostilePlayer(Entity entity, Player self) {
        return entity instanceof Player p && p != self && p.isAlive();
    }

    /** True if the entity is any living non-player. */
    public static boolean isMob(Entity entity) {
        return entity instanceof LivingEntity && !(entity instanceof Player);
    }

    /** True if the entity is a passive animal. */
    public static boolean isAnimal(Entity entity) {
        return entity instanceof Animal;
    }

    /**
     * Total attack damage a stack grants through its attribute modifiers. Weapon classes no
     * longer exist as distinct types, so the component is read instead. An empty hand or a
     * non-weapon returns the unarmed baseline of 1.
     */
    public static double getAttackDamage(ItemStack stack) {
        if (stack.isEmpty()) return 1.0;
        ItemAttributeModifiers modifiers = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if (modifiers == null) return 1.0;
        double damage = 1.0;
        for (ItemAttributeModifiers.Entry entry : modifiers.modifiers()) {
            if (entry.attribute().equals(Attributes.ATTACK_DAMAGE)) {
                damage += entry.modifier().amount();
            }
        }
        return damage;
    }
}
