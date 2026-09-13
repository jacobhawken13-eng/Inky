package dev.inky.client.module.modules.combat;

import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.BlockUtil;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

/**
 * Places a block inside your own position.
 *
 * <p>A block cannot be placed where your hitbox is, and jumping and placing in the same tick
 * does not help because the jump has not moved you yet. So the jump is sent to the server as a
 * short sequence of position packets that raise you clear of the block, the block is placed
 * against the floor, and a final packet puts you back. Locally you never move.
 *
 * <p>Depends on the server accepting the position sequence; strict movement checks reject it.
 */
public class Burrow extends Module {

    private static final double[] RISE = { 0.42, 0.75, 1.01, 1.16 };

    public Burrow() {
        super("Burrow", "Places a block inside your own position", Category.COMBAT);
    }

    @Override
    protected void onEnable() {
        if (mc.player == null || mc.level == null || mc.player.connection == null) { disable(); return; }
        if (!mc.player.onGround()) { disable(); return; }

        int slot = BlockUtil.findPlaceableBlock();
        BlockPos self = mc.player.blockPosition();
        Direction side = BlockUtil.findPlaceSide(self);
        if (slot == -1 || side == null) { disable(); return; }

        double x = mc.player.getX(), y = mc.player.getY(), z = mc.player.getZ();
        for (double dy : RISE) {
            mc.player.connection.send(new ServerboundMovePlayerPacket.Pos(x, y + dy, z, false, false));
        }

        int prevSlot = mc.player.getInventory().getSelectedSlot();
        InventoryUtil.switchToSlot(slot);
        BlockUtil.placeAgainst(self, side);
        InventoryUtil.switchToSlot(prevSlot);

        mc.player.connection.send(new ServerboundMovePlayerPacket.Pos(x, y, z, true, false));
        disable();
    }
}
