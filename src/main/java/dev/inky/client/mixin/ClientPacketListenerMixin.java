package dev.inky.client.mixin;

import dev.inky.client.module.modules.combat.Velocity;
import dev.inky.client.module.modules.movement.Phase;
import dev.inky.client.module.modules.render.XRay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Velocity (anti knockback), Phase and XRay hooks on incoming packets.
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
        var clickTp = dev.inky.client.module.modules.movement.ClickTP.INSTANCE;
        if (clickTp != null) clickTp.onServerCorrection();
        var packetControl = dev.inky.client.module.modules.misc.PacketControl.INSTANCE;
        if (packetControl != null) packetControl.onServerCorrection();
    }

    // XRay: blocks the server sends after the chunk are real, even where its anti-xray faked the
    // chunk. Recorded at HEAD on the main thread, before the mesh rebuild the update triggers.

    @Inject(method = "handleBlockUpdate", at = @At("HEAD"))
    private void inky$xrayBlockUpdate(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        XRay xray = XRay.INSTANCE;
        if (xray != null && Minecraft.getInstance().isSameThread()) xray.onServerBlock(packet.getPos(), packet.getBlockState());
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("HEAD"))
    private void inky$xraySectionUpdate(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        XRay xray = XRay.INSTANCE;
        if (xray != null && Minecraft.getInstance().isSameThread()) packet.runUpdates(xray::onServerBlock);
    }

    /** ServerScanner: the answers to its tab-completion requests. */
    @Inject(method = "handleCommandSuggestions", at = @At("HEAD"))
    private void inky$suggestions(net.minecraft.network.protocol.game.ClientboundCommandSuggestionsPacket packet, CallbackInfo ci) {
        var scanner = dev.inky.client.module.modules.misc.ServerScanner.INSTANCE;
        if (scanner != null && Minecraft.getInstance().isSameThread()) scanner.onSuggestions(packet);
        var reveal = dev.inky.client.module.modules.render.Reveal.INSTANCE;
        if (reveal != null && Minecraft.getInstance().isSameThread()) reveal.onSuggestions(packet);
    }

    // Reveal: blocks changed by nobody you can see, and the chat lines joins and leaves are matched with.

    @Inject(method = "handleBlockUpdate", at = @At("TAIL"))
    private void inky$chestEspBlock(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        var esp = dev.inky.client.module.modules.render.ChestESP.INSTANCE;
        if (esp != null && Minecraft.getInstance().isSameThread()) esp.onBlockChanged(packet.getPos(), packet.getBlockState());
    }

    /** ChestESP: explosions and several changes in one tick come as section updates, not block updates. */
    @Inject(method = "handleChunkBlocksUpdate", at = @At("TAIL"))
    private void inky$chestEspSection(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        var esp = dev.inky.client.module.modules.render.ChestESP.INSTANCE;
        if (esp != null && Minecraft.getInstance().isSameThread()) packet.runUpdates(esp::onBlockChanged);
    }

    @Inject(method = "handleBlockUpdate", at = @At("HEAD"))
    private void inky$revealBlock(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        var reveal = dev.inky.client.module.modules.render.Reveal.INSTANCE;
        if (reveal != null && Minecraft.getInstance().isSameThread()) reveal.onBlock(packet.getPos(), packet.getBlockState());
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("HEAD"))
    private void inky$revealSection(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        var reveal = dev.inky.client.module.modules.render.Reveal.INSTANCE;
        if (reveal == null || !Minecraft.getInstance().isSameThread()) return;
        // Many at once is an explosion, a piston or a builder plugin, not a hand.
        java.util.List<net.minecraft.core.BlockPos> positions = new java.util.ArrayList<>();
        java.util.List<net.minecraft.world.level.block.state.BlockState> states = new java.util.ArrayList<>();
        packet.runUpdates((pos, state) -> { positions.add(pos.immutable()); states.add(state); });
        if (positions.size() > 3) return;
        for (int i = 0; i < positions.size(); i++) reveal.onBlock(positions.get(i), states.get(i));
    }

    @Inject(method = "handleBlockEvent", at = @At("HEAD"))
    private void inky$revealBlockEvent(net.minecraft.network.protocol.game.ClientboundBlockEventPacket packet, CallbackInfo ci) {
        var reveal = dev.inky.client.module.modules.render.Reveal.INSTANCE;
        if (reveal != null && Minecraft.getInstance().isSameThread()) reveal.onBlockEvent(packet.getPos(), packet.getBlock(), packet.getB0(), packet.getB1());
    }

    // Reveal: packets that name the entity behind something, which may be a player hidden from you.

    @Inject(method = "handleTakeItemEntity", at = @At("HEAD"))
    private void inky$revealPickup(net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket packet, CallbackInfo ci) {
        var reveal = dev.inky.client.module.modules.render.Reveal.INSTANCE;
        if (reveal != null && Minecraft.getInstance().isSameThread()) reveal.onTakeItem(packet.getItemId(), packet.getPlayerId());
    }

    @Inject(method = "handleDamageEvent", at = @At("HEAD"))
    private void inky$revealDamage(net.minecraft.network.protocol.game.ClientboundDamageEventPacket packet, CallbackInfo ci) {
        var reveal = dev.inky.client.module.modules.render.Reveal.INSTANCE;
        if (reveal != null && Minecraft.getInstance().isSameThread()) reveal.onDamage(packet.entityId(), packet.sourceCauseId(), packet.sourceDirectId());
    }

    @Inject(method = "handleAddEntity", at = @At("TAIL"))
    private void inky$revealProjectile(net.minecraft.network.protocol.game.ClientboundAddEntityPacket packet, CallbackInfo ci) {
        var reveal = dev.inky.client.module.modules.render.Reveal.INSTANCE;
        var mc = Minecraft.getInstance();
        if (reveal == null || !mc.isSameThread() || mc.level == null) return;
        var entity = mc.level.getEntity(packet.getId());
        if (entity != null) reveal.onProjectile(entity, packet.getData());
    }

    @Inject(method = "handleSetEntityPassengersPacket", at = @At("HEAD"))
    private void inky$revealRider(net.minecraft.network.protocol.game.ClientboundSetPassengersPacket packet, CallbackInfo ci) {
        var reveal = dev.inky.client.module.modules.render.Reveal.INSTANCE;
        if (reveal != null && Minecraft.getInstance().isSameThread()) reveal.onPassengers(packet.getVehicle(), packet.getPassengers());
    }

    @Inject(method = "handlePlayerChat", at = @At("HEAD"))
    private void inky$revealPlayerChat(net.minecraft.network.protocol.game.ClientboundPlayerChatPacket packet, CallbackInfo ci) {
        var reveal = dev.inky.client.module.modules.render.Reveal.INSTANCE;
        if (reveal != null && Minecraft.getInstance().isSameThread()) reveal.onPlayerChat(packet.sender());
    }

    @Inject(method = "handleTabListCustomisation", at = @At("HEAD"))
    private void inky$revealTabList(net.minecraft.network.protocol.game.ClientboundTabListPacket packet, CallbackInfo ci) {
        var reveal = dev.inky.client.module.modules.render.Reveal.INSTANCE;
        if (reveal != null && Minecraft.getInstance().isSameThread()) reveal.onTabList(packet.header(), packet.footer());
    }

    @Inject(method = "handleSystemChat", at = @At("HEAD"))
    private void inky$revealChat(net.minecraft.network.protocol.game.ClientboundSystemChatPacket packet, CallbackInfo ci) {
        var reveal = dev.inky.client.module.modules.render.Reveal.INSTANCE;
        if (reveal != null && !packet.overlay() && Minecraft.getInstance().isSameThread()) reveal.onSystemChat(packet.content());
        // Self-test only: reads the answer to /locate. Does nothing unless its test is running.
        if (!packet.overlay() && Minecraft.getInstance().isSameThread()) dev.inky.client.core.EndPortalFinderSelfTest.onSystemChat(packet.content());
    }

    /** EndPortalFinder: global level events, which point at an End portal someone fills anywhere. BaseFinder: all of them. */
    @Inject(method = "handleLevelEvent", at = @At("HEAD"))
    private void inky$globalEvent(net.minecraft.network.protocol.game.ClientboundLevelEventPacket packet, CallbackInfo ci) {
        if (!Minecraft.getInstance().isSameThread()) return;
        var finder = dev.inky.client.module.modules.render.EndPortalFinder.INSTANCE;
        if (finder != null && packet.isGlobalEvent()) finder.onGlobalEvent(packet.getType(), packet.getPos());
        var bases = dev.inky.client.module.modules.render.BaseFinder.INSTANCE;
        if (bases != null) bases.onLevelEvent(packet.getType(), packet.getPos());
    }

    /** Reveal and BaseFinder: sounds played at a place, which say what is going on out of view. */
    @Inject(method = "handleSoundEvent", at = @At("HEAD"))
    private void inky$sound(net.minecraft.network.protocol.game.ClientboundSoundPacket packet, CallbackInfo ci) {
        if (!Minecraft.getInstance().isSameThread()) return;
        String id = packet.getSound().value().location().toString();
        var reveal = dev.inky.client.module.modules.render.Reveal.INSTANCE;
        if (reveal != null) reveal.onSound(id, packet.getSource(), packet.getX(), packet.getY(), packet.getZ());
        var bases = dev.inky.client.module.modules.render.BaseFinder.INSTANCE;
        if (bases != null) bases.onSound(id, packet.getX(), packet.getY(), packet.getZ());
    }

    // DigRadar: every block change below its line, as the server really made it.

    @Inject(method = "handleBlockUpdate", at = @At("HEAD"))
    private void inky$digBlock(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        var radar = dev.inky.client.module.modules.render.DigRadar.INSTANCE;
        if (radar != null && radar.isEnabled() && Minecraft.getInstance().isSameThread()) radar.onBlock(packet.getPos(), packet.getBlockState());
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("HEAD"))
    private void inky$digSection(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        var radar = dev.inky.client.module.modules.render.DigRadar.INSTANCE;
        if (radar != null && radar.isEnabled() && Minecraft.getInstance().isSameThread()) packet.runUpdates(radar::onBlock);
    }

    @Inject(method = "handleBlockEntityData", at = @At("HEAD"))
    private void inky$digBlockEntity(net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
        var radar = dev.inky.client.module.modules.render.DigRadar.INSTANCE;
        if (radar != null && radar.isEnabled() && Minecraft.getInstance().isSameThread()) {
            radar.onBlockEntity(packet.getPos(), String.valueOf(net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(packet.getType())));
        }
    }

    // LeakWatch (.probe watch): every packet that can name a place the server otherwise hides. Each
    // call returns at once unless a watch is running.

    @Inject(method = "handleBlockUpdate", at = @At("HEAD"))
    private void inky$watchBlock(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        if (dev.inky.client.core.LeakWatch.active() && Minecraft.getInstance().isSameThread())
            dev.inky.client.core.LeakWatch.block(packet.getPos(), packet.getBlockState());
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("HEAD"))
    private void inky$watchSection(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        if (dev.inky.client.core.LeakWatch.active() && Minecraft.getInstance().isSameThread())
            packet.runUpdates(dev.inky.client.core.LeakWatch::block);
    }

    @Inject(method = "handleLightUpdatePacket", at = @At("HEAD"))
    private void inky$watchLight(net.minecraft.network.protocol.game.ClientboundLightUpdatePacket packet, CallbackInfo ci) {
        if (!dev.inky.client.core.LeakWatch.active() || !Minecraft.getInstance().isSameThread()) return;
        var data = packet.getLightData();
        dev.inky.client.core.LeakWatch.light(packet.getX(), packet.getZ(), data.getBlockYMask(), data.getBlockUpdates());
    }

    @Inject(method = "handleBlockEntityData", at = @At("HEAD"))
    private void inky$watchBlockEntity(net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
        if (!dev.inky.client.core.LeakWatch.active() || !Minecraft.getInstance().isSameThread()) return;
        var p = packet.getPos();
        dev.inky.client.core.LeakWatch.at(dev.inky.client.core.LeakWatch.Kind.BLOCK_ENTITY, p.getX(), p.getY(), p.getZ(),
            String.valueOf(net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(packet.getType())));
    }

    @Inject(method = "handleBlockEvent", at = @At("HEAD"))
    private void inky$watchBlockEvent(net.minecraft.network.protocol.game.ClientboundBlockEventPacket packet, CallbackInfo ci) {
        if (!dev.inky.client.core.LeakWatch.active() || !Minecraft.getInstance().isSameThread()) return;
        var p = packet.getPos();
        dev.inky.client.core.LeakWatch.at(dev.inky.client.core.LeakWatch.Kind.BLOCK_EVENT, p.getX(), p.getY(), p.getZ(),
            net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(packet.getBlock()).getPath() + " event " + packet.getB0());
    }

    @Inject(method = "handleLevelEvent", at = @At("HEAD"))
    private void inky$watchLevelEvent(net.minecraft.network.protocol.game.ClientboundLevelEventPacket packet, CallbackInfo ci) {
        if (!dev.inky.client.core.LeakWatch.active() || !Minecraft.getInstance().isSameThread() || packet.isGlobalEvent()) return;
        var p = packet.getPos();
        dev.inky.client.core.LeakWatch.at(dev.inky.client.core.LeakWatch.Kind.LEVEL_EVENT, p.getX(), p.getY(), p.getZ(), "level event " + packet.getType());
    }

    @Inject(method = "handleSoundEvent", at = @At("HEAD"))
    private void inky$watchSound(net.minecraft.network.protocol.game.ClientboundSoundPacket packet, CallbackInfo ci) {
        if (!dev.inky.client.core.LeakWatch.active() || !Minecraft.getInstance().isSameThread()) return;
        dev.inky.client.core.LeakWatch.at(dev.inky.client.core.LeakWatch.Kind.SOUND, packet.getX(), packet.getY(), packet.getZ(),
            packet.getSound().value().location().getPath());
    }

    @Inject(method = "handleExplosion", at = @At("HEAD"))
    private void inky$watchExplosion(ClientboundExplodePacket packet, CallbackInfo ci) {
        if (!dev.inky.client.core.LeakWatch.active() || !Minecraft.getInstance().isSameThread()) return;
        var c = packet.center();
        dev.inky.client.core.LeakWatch.at(dev.inky.client.core.LeakWatch.Kind.EXPLOSION, c.x, c.y, c.z, "explosion");
    }

    @Inject(method = "handleParticleEvent", at = @At("HEAD"))
    private void inky$watchParticles(net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket packet, CallbackInfo ci) {
        if (!dev.inky.client.core.LeakWatch.active() || !Minecraft.getInstance().isSameThread()) return;
        dev.inky.client.core.LeakWatch.at(dev.inky.client.core.LeakWatch.Kind.PARTICLE, packet.getX(), packet.getY(), packet.getZ(),
            net.minecraft.core.registries.BuiltInRegistries.PARTICLE_TYPE.getKey(packet.getParticle().getType()).getPath()
                + (packet.isOverrideLimiter() ? " (long range)" : ""));
    }

    @Inject(method = "handleAddEntity", at = @At("TAIL"))
    private void inky$watchAddEntity(net.minecraft.network.protocol.game.ClientboundAddEntityPacket packet, CallbackInfo ci) {
        var mc = Minecraft.getInstance();
        if (dev.inky.client.core.LeakWatch.active() && mc.isSameThread() && mc.level != null)
            dev.inky.client.core.LeakWatch.entityAdded(mc.level.getEntity(packet.getId()));
    }

    @Inject(method = "handleRemoveEntities", at = @At("HEAD"))
    private void inky$watchRemove(net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket packet, CallbackInfo ci) {
        var mc = Minecraft.getInstance();
        if (!dev.inky.client.core.LeakWatch.active() || !mc.isSameThread() || mc.level == null) return;
        for (int id : packet.getEntityIds()) dev.inky.client.core.LeakWatch.entityRemoved(mc.level.getEntity(id));
    }

    @Inject(method = "handleEntityPositionSync", at = @At("HEAD"))
    private void inky$watchPositionSync(net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket packet, CallbackInfo ci) {
        if (dev.inky.client.core.LeakWatch.active() && Minecraft.getInstance().isSameThread())
            dev.inky.client.core.LeakWatch.orphan(packet.id(), packet.values().position(), "position sync");
    }

    @Inject(method = "handleTeleportEntity", at = @At("HEAD"))
    private void inky$watchTeleport(net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket packet, CallbackInfo ci) {
        if (dev.inky.client.core.LeakWatch.active() && Minecraft.getInstance().isSameThread())
            dev.inky.client.core.LeakWatch.orphan(packet.id(), packet.relatives().isEmpty() ? packet.change().position() : null, "teleport");
    }

    @Inject(method = "handleSetEntityData", at = @At("HEAD"))
    private void inky$watchEntityData(net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket packet, CallbackInfo ci) {
        if (dev.inky.client.core.LeakWatch.active() && Minecraft.getInstance().isSameThread())
            dev.inky.client.core.LeakWatch.orphan(packet.id(), null, "entity data");
    }

    /** Reveal: a sound made by an entity you may not have. */
    @Inject(method = "handleSoundEntityEvent", at = @At("HEAD"))
    private void inky$entitySound(net.minecraft.network.protocol.game.ClientboundSoundEntityPacket packet, CallbackInfo ci) {
        if (!Minecraft.getInstance().isSameThread()) return;
        var reveal = dev.inky.client.module.modules.render.Reveal.INSTANCE;
        if (reveal != null) reveal.onEntitySound(packet.getId(), packet.getSound().value().location().toString(), packet.getSource());
    }

    /** ChestESP: the containers each chunk packet lists, checked against its blocks once they are in. */
    @Inject(method = "handleLevelChunkWithLight", at = @At("TAIL"))
    private void inky$chestEspChunk(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        var esp = dev.inky.client.module.modules.render.ChestESP.INSTANCE;
        if (esp == null || !Minecraft.getInstance().isSameThread()) return;
        java.util.List<java.util.Map.Entry<net.minecraft.core.BlockPos, net.minecraft.world.level.block.entity.BlockEntityType<?>>> listed = new java.util.ArrayList<>();
        packet.getChunkData().getBlockEntitiesTagsConsumer(packet.getX(), packet.getZ())
            .accept((pos, type, tag) -> listed.add(java.util.Map.entry(pos.immutable(), type)));
        esp.onChunkBlockEntities(packet.getX(), packet.getZ(), listed);
    }

    @Inject(method = "handleLevelChunkWithLight", at = @At("HEAD"))
    private void inky$xrayChunk(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        XRay xray = XRay.INSTANCE;
        if (xray != null && Minecraft.getInstance().isSameThread()) xray.onChunkData(packet.getX(), packet.getZ());
    }
}
