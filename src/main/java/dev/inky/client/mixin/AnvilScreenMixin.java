package dev.inky.client.mixin;

import dev.inky.client.module.modules.misc.BrandSpoof;
import dev.inky.client.util.VanillaText;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * BrandSpoof: the anvil fills its name box from the item's name, and sends a rename when the box
 * differs from it. A server can name an item with a mod's translation key and watch what comes
 * back; here both the box and the comparison use the name as a game without mods reads it.
 */
@Mixin(AnvilScreen.class)
public class AnvilScreenMixin {

    @Redirect(method = {"slotChanged", "onNameChanged"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/network/chat/Component;getString()Ljava/lang/String;"),
        require = 2, allow = 2)
    private String inky$vanillaName(Component name) {
        return BrandSpoof.hideTranslations() ? VanillaText.string(name) : name.getString();
    }
}
