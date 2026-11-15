package dev.inky.client.mixin;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.misc.PacketControl;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * PacketControl: incoming packets, as they come off the network and before the game handles them.
 *
 * <p>A packet held back is handed to the same method again later, on the same network thread, so
 * it is handled exactly as if it had only just arrived. The flag marks that second pass; it is only
 * ever read and written on that one thread.
 */
@Mixin(Connection.class)
public abstract class ConnectionReadMixin {

    @Shadow private Channel channel;

    @Shadow protected abstract void channelRead0(ChannelHandlerContext context, Packet<?> packet);

    @Unique private boolean inky$replaying;

    @Inject(
        method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V",
        at = @At("HEAD"),
        cancellable = true
    )
    private void inky$onRead(ChannelHandlerContext context, Packet<?> packet, CallbackInfo ci) {
        PacketControl control = PacketControl.INSTANCE;
        if (inky$replaying || control == null || !control.watchesIncoming()) return;
        Runnable replay = () -> {
            inky$replaying = true;
            try {
                channelRead0(context, packet);
            } catch (Throwable e) {
                InkyClient.LOG.warn("[packets] a held packet could not be handled: {}", packet.type().id(), e);
            } finally {
                inky$replaying = false;
            }
        };
        if (control.onIncoming((Connection) (Object) this, packet, channel.eventLoop(), replay)) ci.cancel();
    }
}
