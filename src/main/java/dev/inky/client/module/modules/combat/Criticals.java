package dev.inky.client.module.modules.combat;

import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.event.events.AttackEntityEvent;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

/**
 * Critical hits.
 *
 * <ul>
 *   <li><b>Jump</b>: the way a player gets them. When KillAura, TriggerBot or AutoClicker is about
 *       to hit while you stand on the ground, you jump instead, and the hit waits until you are
 *       falling. Nothing is sent that a player could not send, so anti-cheats that replay your
 *       movement (Grim) have nothing to flag. Your own clicks are never held back.</li>
 *   <li><b>Packet</b>: sends a tiny hop and fall just before the attack, so the server believes
 *       you were descending. Faster, but those extra movement packets are exactly what such
 *       anti-cheats catch.</li>
 * </ul>
 */
public class Criticals extends Module {

    public static Criticals INSTANCE;

    public enum Mode { JUMP, PACKET }

    public final EnumSetting<Mode> mode = register(new EnumSetting<>("Mode",
        "Jump: jump and hit while falling, which anti-cheats cannot tell from play. Packet: fake a hop with extra packets",
        Mode.JUMP));

    /**
     * The tick an automatic attack last asked for a jump. A tick stamp rather than a flag cleared
     * on TickEvent: attackers that tick before this module (AutoClicker) had their request wiped
     * before the keys were read.
     */
    private long tick, jumpWantedAt = Long.MIN_VALUE;

    public Criticals() {
        super("Criticals", "Always land critical hits", Category.COMBAT);
        INSTANCE = this;
    }

    public void onEvent(TickEvent event) {
        tick++;
    }

    /**
     * Asked by the automatic attackers just before they hit. False means wait: in Jump mode a
     * jump has been started, or you are still rising, and the hit should land once you fall.
     */
    public boolean allowAttack(Entity target) {
        if (!isEnabled() || mode.getValue() != Mode.JUMP || mc.player == null) return true;
        if (!(target instanceof LivingEntity living) || !living.isAlive()) return true;
        LocalPlayer p = mc.player;
        if (!canCrit(p)) return true;
        if (p.onGround()) {
            jumpWantedAt = tick;
            return false;
        }
        return p.getDeltaMovement().y < 0 && p.fallDistance > 0;
    }

    /** Read while the keys are applied: press jump for a critical. */
    public boolean shouldJump(LocalPlayer p) {
        // Requested this tick, or last tick by an attacker that ran before this module's tick.
        if (!isEnabled() || !p.onGround() || tick - jumpWantedAt > 1) return false;
        jumpWantedAt = Long.MIN_VALUE;
        return true;
    }

    /** Vanilla gives a critical only in these conditions (Player.attack), so jumping otherwise is wasted. */
    private static boolean canCrit(LocalPlayer p) {
        return !p.isInWater() && !p.isInLava() && !p.isPassenger() && !p.onClimbable() && !p.getAbilities().flying
            && !p.hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS);
    }

    public void onEvent(AttackEntityEvent event) {
        if (mode.getValue() != Mode.PACKET) return;
        if (mc.player == null || mc.player.connection == null) return;
        // Only a living target can take a critical hit. Crystals, boats, item frames and the like
        // got the fake hop too, which achieved nothing but extra movement packets.
        if (!(event.getTarget() instanceof LivingEntity living) || !living.isAlive()) return;
        // Vanilla only crits with a (nearly) fully charged attack and never while sprinting, so
        // the hop is wasted, and a pattern anti-cheats notice, in every other case.
        if (mc.player.getAttackStrengthScale(0.5f) < 0.9f || mc.player.isSprinting()) return;
        if (!mc.player.onGround() || mc.player.isInWater() || mc.player.isInLava() || mc.player.isPassenger()
                || mc.player.onClimbable()) return;

        double x = mc.player.getX(), y = mc.player.getY(), z = mc.player.getZ();
        send(x, y + 0.0625, z, false);
        send(x, y, z, false);
    }

    private void send(double x, double y, double z, boolean onGround) {
        mc.player.connection.send(new ServerboundMovePlayerPacket.Pos(x, y, z, onGround, false));
    }
}
