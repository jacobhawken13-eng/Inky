package dev.inky.client.mixin;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** The synced effect particles every tracking client gets for a living entity (SeenEffects). */
@Mixin(LivingEntity.class)
public interface LivingEntityAccessor {

    @Accessor("DATA_EFFECT_PARTICLES")
    static EntityDataAccessor<List<ParticleOptions>> inky$effectParticles() {
        throw new AssertionError();
    }

    @Accessor("DATA_EFFECT_AMBIENCE_ID")
    static EntityDataAccessor<Boolean> inky$effectAmbience() {
        throw new AssertionError();
    }
}
