package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.NoFall;
import dev.inky.client.module.modules.player.AntiHunger;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Outbound movement packet rewriting, for NoFall packet mode and AntiHunger.
 *
 * <p>Every send overload funnels into the three-argument form, so that is the only target. The
 * packet is mutated in place rather than cancelled and re-sent. The old version re-sent through
 * {@code send} behind a re-entrancy flag that was never reset if the send threw, which silently
 * disabled both modules for the rest of the session; with nothing re-sent there is no flag.
 */
@Mixin(Connection.class)
public class ConnectionMixin {

    @Inject(
        method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V",
        at = @At("HEAD")
    )
    private void inky$onSend(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        if (!(packet instanceof ServerboundMovePlayerPacket move)) return;

        boolean spoof = (NoFall.INSTANCE != null && NoFall.INSTANCE.shouldSpoofGround())
                     || (AntiHunger.INSTANCE != null && AntiHunger.INSTANCE.isEnabled())
                     || (dev.inky.client.module.modules.movement.Fly.INSTANCE != null
                         && dev.inky.client.module.modules.movement.Fly.INSTANCE.shouldSpoofGround());
        if (spoof) ((MovePlayerPacketAccessor) move).inky$setOnGround(true);
    }
}
