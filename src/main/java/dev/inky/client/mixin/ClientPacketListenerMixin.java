package dev.inky.client.mixin;

import dev.inky.client.module.modules.combat.Velocity;
import dev.inky.client.module.modules.movement.Phase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Velocity (anti knockback) and Phase hooks on incoming packets.
 *
 * <p>Both knockback handlers first run on the network thread, where vanilla immediately
 * reschedules them onto the main thread, and then run again there. The HEAD capture only records
 * on the main thread, and the TAIL injection is only ever reached on the main thread, so the
 * before/after pair always belongs to the same, real application of the packet.
 */
@Mixin(ClientPacketListener.class)
public class ClientPacketListenerMixin {

    @Unique
    private Vec3 inky$motionBeforeVelocity;

    @Unique
    private Vec3 inky$motionBeforeExplosion;

    @Inject(method = "handleSetEntityMotion", at = @At("HEAD"))
    private void inky$velocityBefore(ClientboundSetEntityMotionPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        inky$motionBeforeVelocity = mc.isSameThread() && mc.player != null && packet.id() == mc.player.getId()
                ? mc.player.getDeltaMovement() : null;
    }

    @Inject(method = "handleSetEntityMotion", at = @At("TAIL"))
    private void inky$velocityAfter(ClientboundSetEntityMotionPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 before = inky$motionBeforeVelocity;
        inky$motionBeforeVelocity = null;
        Velocity v = Velocity.INSTANCE;
        if (before == null || v == null || mc.player == null || packet.id() != mc.player.getId()) return;
        Vec3 kept = v.onVelocityUpdate(before, mc.player.getDeltaMovement());
        if (kept != null) mc.player.setDeltaMovement(kept);
    }

    @Inject(method = "handleExplosion", at = @At("HEAD"))
    private void inky$explosionBefore(ClientboundExplodePacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        inky$motionBeforeExplosion = mc.player != null && mc.isSameThread() ? mc.player.getDeltaMovement() : null;
    }

    @Inject(method = "handleExplosion", at = @At("TAIL"))
    private void inky$explosionAfter(ClientboundExplodePacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 before = inky$motionBeforeExplosion;
        inky$motionBeforeExplosion = null;
        // Phase: a wind charge it fired has landed; the server's post-blast window is open.
        if (before != null && packet.playerKnockback().isPresent() && Phase.INSTANCE != null) {
            Phase.INSTANCE.onExplosionKnockback();
        }
        Velocity v = Velocity.INSTANCE;
        if (before == null || v == null || mc.player == null) return;
        Vec3 kept = v.onExplosion(before, mc.player.getDeltaMovement());
        if (kept != null) mc.player.setDeltaMovement(kept);
    }

    /** Phase: notices when the server puts the player back after a clip. */
    @Inject(method = "handleMovePlayer", at = @At("TAIL"))
    private void inky$phaseCorrection(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        Phase phase = Phase.INSTANCE;
        if (phase != null) phase.onServerCorrection();
    }
}
