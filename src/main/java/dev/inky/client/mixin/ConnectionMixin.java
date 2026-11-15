package dev.inky.client.mixin;

import dev.inky.client.module.modules.misc.BrandSpoof;
import dev.inky.client.module.modules.misc.PacketControl;
import dev.inky.client.module.modules.movement.NoFall;
import dev.inky.client.module.modules.player.AntiHunger;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Outbound packet rewriting, for NoFall packet mode, Fly, AntiHunger and BrandSpoof, noting the
 * rotation each movement packet tells the server, and PacketControl's hold on what goes out.
 *
 * <p>Every send overload funnels into the three-argument form, so that is the only target.
 * Movement packets are mutated in place rather than cancelled and re-sent. The old version
 * re-sent through {@code send} behind a re-entrancy flag that was never reset if the send threw,
 * which silently disabled both modules for the rest of the session; with nothing re-sent there is
 * no flag. The only packets dropped are sprint commands that AntiHunger replaces with its own, and
 * the brand and channel list BrandSpoof hides.
 */
@Mixin(Connection.class)
public class ConnectionMixin {

    @Inject(
        method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V",
        at = @At("HEAD"),
        cancellable = true
    )
    private void inky$onSend(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        // PacketControl first: a packet it holds comes through here again when it is let go.
        PacketControl control = PacketControl.INSTANCE;
        if (control != null && control.onOutgoing((Connection) (Object) this, packet, listener, flush)) {
            ci.cancel();
            return;
        }
        if (packet instanceof ServerboundCustomPayloadPacket custom && BrandSpoof.INSTANCE != null) {
            ServerboundCustomPayloadPacket replacement = BrandSpoof.INSTANCE.filter(custom);
            if (replacement != custom) {
                ci.cancel();
                // The replacement passes through here again unchanged: a vanilla brand is left alone.
                if (replacement != null) ((Connection) (Object) this).send(replacement, listener, flush);
            }
            return;
        }
        AntiHunger hunger = AntiHunger.INSTANCE;
        if (packet instanceof ServerboundPlayerCommandPacket command) {
            if (hunger != null && hunger.filterSprintPacket(command)) ci.cancel();
            return;
        }
        if (!(packet instanceof ServerboundMovePlayerPacket move)) return;
        // What the server will believe you are looking at, for actions that must wait for it.
        if (move.hasRotation() && dev.inky.client.core.RotationManager.INSTANCE != null) {
            dev.inky.client.core.RotationManager.INSTANCE.onRotationSent(move.getYRot(0f), move.getXRot(0f));
        }

        boolean landSafely = (NoFall.INSTANCE != null && NoFall.INSTANCE.shouldSpoofGround())
                          || (dev.inky.client.module.modules.movement.Fly.INSTANCE != null
                              && dev.inky.client.module.modules.movement.Fly.INSTANCE.shouldSpoofGround())
                          || (dev.inky.client.module.modules.movement.Rewind.INSTANCE != null
                              && dev.inky.client.module.modules.movement.Rewind.INSTANCE.shouldSpoofGround());
        // AntiHunger sees every movement packet, so it can track which ones go up.
        Boolean hungerFlag = hunger != null ? hunger.groundFlag(move) : null;
        Boolean flag = landSafely ? Boolean.TRUE : hungerFlag;
        if (flag != null && flag != move.isOnGround()) ((MovePlayerPacketAccessor) move).inky$setOnGround(flag);
    }
}
