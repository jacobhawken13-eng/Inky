package dev.inky.client.mixin;

import net.minecraft.client.Options;
import net.minecraft.client.OptionInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes the private gamma option so the brightness override can reach it. */
@Mixin(Options.class)
public interface OptionsAccessor {
    @Accessor("gamma")
    OptionInstance<Double> inky$gamma();
}
