package dev.inky.client.mixin;

import dev.inky.client.module.modules.misc.BrandSpoof;
import dev.inky.client.util.VanillaText;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * BrandSpoof: the sign editor starts from the sign's text as strings, and sends them back when it
 * closes. A server can put a mod's translation key on the sign to see whether it comes back
 * translated; here the lines are read the way a game without mods reads them.
 */
@Mixin(AbstractSignEditScreen.class)
public class SignEditScreenMixin {

    @Shadow private SignText text;
    @Shadow @Final private String[] messages;

    @Inject(method = "<init>(Lnet/minecraft/world/level/block/entity/SignBlockEntity;ZZLnet/minecraft/network/chat/Component;)V",
        at = @At("TAIL"))
    private void inky$vanillaLines(SignBlockEntity sign, boolean isFrontText, boolean isFiltered, Component title, CallbackInfo ci) {
        if (!BrandSpoof.hideTranslations()) return;
        for (int i = 0; i < messages.length; i++) messages[i] = VanillaText.string(text.getMessage(i, isFiltered));
    }
}
