package dev.inky.client.mixin;

import dev.inky.client.module.modules.misc.ServerScanner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ServerScanner: pings, plugin messages on channels the game does not know, and the resource
 * pack's address. Only read, never changed; most handlers first run on the network thread and are
 * then run again on the main thread, which is the one counted.
 */
@Mixin(ClientCommonPacketListenerImpl.class)
public class ServerScannerMixin {

    @Inject(method = "handlePing", at = @At("HEAD"))
    private void inky$ping(ClientboundPingPacket packet, CallbackInfo ci) {
        var scanner = ServerScanner.INSTANCE;
        if (scanner != null && Minecraft.getInstance().isSameThread() && Minecraft.getInstance().player != null) scanner.onPing();
    }

    @Inject(method = "handleCustomPayload(Lnet/minecraft/network/protocol/common/ClientboundCustomPayloadPacket;)V", at = @At("HEAD"))
    private void inky$payload(ClientboundCustomPayloadPacket packet, CallbackInfo ci) {
        var scanner = ServerScanner.INSTANCE;
        // The game drops unknown payloads before moving to the main thread, so this runs on the
        // network thread only: hand it over, since the scanner's sets are not thread-safe.
        if (scanner != null && packet.payload() instanceof DiscardedPayload unknown) {
            var id = unknown.id();
            Minecraft.getInstance().execute(() -> scanner.onUnknownChannel(id));
        }
    }

    @Inject(method = "handleResourcePackPush", at = @At("HEAD"))
    private void inky$resourcePack(ClientboundResourcePackPushPacket packet, CallbackInfo ci) {
        var scanner = ServerScanner.INSTANCE;
        if (scanner != null && Minecraft.getInstance().isSameThread()) scanner.onResourcePack(packet.url());
    }
}
