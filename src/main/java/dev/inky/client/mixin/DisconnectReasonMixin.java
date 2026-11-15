package dev.inky.client.mixin;

import dev.inky.client.schematic.CommandPacer;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.DisconnectionDetails;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The reason for every disconnect, so a paste that got you kicked for packets slows down next time. */
@Mixin(ClientCommonPacketListenerImpl.class)
public class DisconnectReasonMixin {

    @Inject(method = "onDisconnect", at = @At("HEAD"))
    private void inky$pasteKick(DisconnectionDetails details, CallbackInfo ci) {
        CommandPacer.onDisconnect(details.reason());
    }
}
