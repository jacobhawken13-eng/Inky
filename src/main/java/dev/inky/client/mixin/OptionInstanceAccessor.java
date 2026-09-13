package dev.inky.client.mixin;

import net.minecraft.client.OptionInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Writes the backing value of an option directly, bypassing the validating setter.
 *
 * <p>Gamma is clamped to 1.0 by its own validator, but the lightmap reads the stored value
 * without re-clamping, so writing the field is what makes full brightness possible.
 */
@Mixin(OptionInstance.class)
public interface OptionInstanceAccessor<T> {
    @Accessor("value")
    void inky$setValue(T value);
}
