package dev.inky.client.util;

import dev.inky.client.mixin.LivingEntityAccessor;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The potion effects on another player or mob, as far as the server tells every client near it.
 *
 * <p>For its swirl particles, each living entity carries a synced list with one particle per
 * visible effect (LivingEntity.updateSynchronizedMobEffectParticles). Nearly every effect's particle
 * is {@code entity_effect} in the effect's own colour, and the rest have a particle of their own,
 * so the list names the effects exactly. Only their level and time left stay hidden, and effects
 * applied with particles turned off are left out of the list by the server.
 */
public final class SeenEffects {

    private static Map<Integer, Holder<MobEffect>> byColour;
    private static Map<ParticleOptions, Holder<MobEffect>> byParticle;

    private SeenEffects() {}

    /** The effects on {@code entity} the server shows, in the order it lists them. */
    public static List<Holder<MobEffect>> of(LivingEntity entity) {
        List<ParticleOptions> particles = entity.getEntityData().get(LivingEntityAccessor.inky$effectParticles());
        if (particles.isEmpty()) return List.of();
        build();
        List<Holder<MobEffect>> out = new ArrayList<>(particles.size());
        for (ParticleOptions p : particles) {
            Holder<MobEffect> effect = p instanceof ColorParticleOption c ? byColour.get(rgb(c)) : byParticle.get(p);
            if (effect != null && !out.contains(effect)) out.add(effect);
        }
        return out;
    }

    /** True when every effect shown comes from a beacon or conduit. */
    public static boolean ambient(LivingEntity entity) {
        return entity.getEntityData().get(LivingEntityAccessor.inky$effectAmbience());
    }

    private static synchronized void build() {
        if (byColour != null) return;
        Map<Integer, Holder<MobEffect>> colours = new HashMap<>();
        Map<ParticleOptions, Holder<MobEffect>> particles = new HashMap<>();
        BuiltInRegistries.MOB_EFFECT.listElements().forEach(effect -> {
            ParticleOptions p = effect.value().createParticleOptions(new MobEffectInstance(effect));
            if (p instanceof ColorParticleOption c) {
                // Instant Health and Saturation share a colour; only a lasting effect stays in the list.
                colours.merge(rgb(c), effect, (a, b) -> a.value().isInstantaneous() ? b : a);
            } else {
                particles.putIfAbsent(p, effect);
            }
        });
        byParticle = particles;
        byColour = colours;
    }

    private static int rgb(ColorParticleOption c) {
        return Math.round(c.getRed() * 255) << 16 | Math.round(c.getGreen() * 255) << 8 | Math.round(c.getBlue() * 255);
    }
}
