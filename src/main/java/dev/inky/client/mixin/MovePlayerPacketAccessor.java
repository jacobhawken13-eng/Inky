package dev.inky.client.mixin;

import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Flips a movement packet onGround flag in place. The field is final, so {@link Mutable} is
 * required.
 */
@Mixin(ServerboundMovePlayerPacket.class)
public interface MovePlayerPacketAccessor {
    @Mutable
    @Accessor("onGround")
    void inky$setOnGround(boolean onGround);
}
