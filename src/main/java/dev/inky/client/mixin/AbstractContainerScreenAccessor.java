package dev.inky.client.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Container window position, so injected buttons line up with the chest texture. */
@Mixin(AbstractContainerScreen.class)
public interface AbstractContainerScreenAccessor {
    @Accessor("leftPos")
    int inky$leftPos();

    @Accessor("topPos")
    int inky$topPos();

    @Accessor("imageWidth")
    int inky$imageWidth();

    /** The slot the mouse is over, for EnchantOracle's prediction of whatever you point at. */
    @Accessor("hoveredSlot")
    net.minecraft.world.inventory.Slot inky$hoveredSlot();
}
