package dev.inky.client.module.modules.combat;

import dev.inky.client.event.events.AttackEntityEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

/**
 * Makes ground attacks register as critical hits by sending a tiny hop-and-fall sequence
 * immediately before the attack packet, so the server believes the player was descending.
 */
public class Criticals extends Module {

    public Criticals() {
        super("Criticals", "Always land critical hits", Category.COMBAT);
    }

    public void onEvent(AttackEntityEvent event) {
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
