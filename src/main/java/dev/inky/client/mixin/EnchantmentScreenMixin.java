package dev.inky.client.mixin;

import dev.inky.client.module.modules.player.EnchantOracle;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** EnchantOracle: its panel beside the enchanting table window. */
@Mixin(EnchantmentScreen.class)
public class EnchantmentScreenMixin {

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void inky$oracle(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        EnchantmentScreen screen = (EnchantmentScreen) (Object) this;
        var accessor = (AbstractContainerScreenAccessor) screen;
        EnchantOracle oracle = EnchantOracle.INSTANCE;
        if (oracle != null) {
            oracle.render(graphics, screen, screen.getMenu(), accessor.inky$hoveredSlot(),
                accessor.inky$leftPos(), accessor.inky$topPos(), accessor.inky$imageWidth());
        }
        var forge = dev.inky.client.module.modules.player.EnchantForge.INSTANCE;
        if (forge != null) forge.render(graphics, screen.getMenu(), accessor.inky$leftPos(), accessor.inky$topPos());
    }
}
