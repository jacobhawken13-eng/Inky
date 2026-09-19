package dev.inky.client.module.modules.combat;

import dev.inky.client.core.FriendManager;
import dev.inky.client.core.RotationManager;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.InventoryUtil;
import dev.inky.client.util.RotationUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Charges respawn anchors near a target and detonates them.
 *
 * <p>An uncharged anchor is charged with glowstone; a charged anchor is triggered by using it
 * with anything else in hand, which makes it explode outside the Nether. The previous version
 * only ever charged, so nothing exploded. Anchors closer than the safety distance are left
 * alone, since the blast hits you too.
 */
public class AutoAnchor extends Module {

    public final NumberSetting<Float>   range   = register(new NumberSetting<>("Range", "Anchor interaction range", 4.5f, 1.0f, 6.0f));
    public final NumberSetting<Float>   selfSafe= register(new NumberSetting<>("Self Distance", "Never detonate closer than this", 3.5f, 0f, 8f));
    public final NumberSetting<Integer> delay   = register(new NumberSetting<>("Delay", "Ticks between actions", 2, 0, 20));

    private int ticks;

    public AutoAnchor() {
        super("AutoAnchor", "Charges and detonates respawn anchors", Category.COMBAT);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;
        if (mc.level.dimension() == Level.NETHER) return; // anchors do not explode in the Nether
        if (++ticks <= delay.asInt()) return;
        ticks = 0;

        Player target = nearestEnemy();
        if (target == null) return;

        BlockPos anchor = findAnchorNear(target.blockPosition());
        if (anchor == null) return;

        int charge = mc.level.getBlockState(anchor).getValue(RespawnAnchorBlock.CHARGE);
        int slot;
        if (charge == 0) {
            slot = InventoryUtil.findItemHotbar(Items.GLOWSTONE);
        } else {
            if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(anchor)) < selfSafe.asFloat()) return;
            slot = nonGlowstoneSlot();
        }
        if (slot == -1) return;

        Vec3 aim = Vec3.atCenterOf(anchor).add(0, 0.5, 0);
        float[] rots = RotationUtil.getRotations(mc.player.getEyePosition(), aim);
        RotationManager.INSTANCE.request(rots[0], rots[1], 105);
        // Click once the server has the look, at the point on the anchor's top it sees.
        Vec3 eye = mc.player.getEyePosition();
        var seen = new net.minecraft.world.phys.AABB(anchor).clip(eye, eye.add(RotationManager.INSTANCE.serverLook().scale(range.asDouble() + 1)));
        if (seen.isEmpty() || Math.abs(seen.get().y - (anchor.getY() + 1)) > 1e-5) { ticks = delay.asInt(); return; }
        aim = seen.get();

        int prev = mc.player.getInventory().getSelectedSlot();
        InventoryUtil.switchToSlot(slot);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(aim, Direction.UP, anchor, false));
        mc.player.swing(InteractionHand.MAIN_HAND);
        InventoryUtil.switchToSlot(prev);
    }

    /** A hotbar slot whose item will trigger rather than charge the anchor; empty slots first. */
    private int nonGlowstoneSlot() {
        var inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) if (inv.getItem(i).isEmpty()) return i;
        for (int i = 0; i < 9; i++) if (!inv.getItem(i).is(Items.GLOWSTONE)) return i;
        return -1;
    }

    private Player nearestEnemy() {
        Player best = null;
        double bestDist = Double.MAX_VALUE;
        for (var e : mc.level.entitiesForRendering()) {
            if (!(e instanceof Player p) || p == mc.player || !p.isAlive()) continue;
            if (FriendManager.INSTANCE.isFriend(p)) continue;
            double d = mc.player.distanceToSqr(p);
            if (d < bestDist) { bestDist = d; best = p; }
        }
        return best;
    }

    private BlockPos findAnchorNear(BlockPos around) {
        double rangeSq = range.asDouble() * range.asDouble();
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    BlockPos p = around.offset(dx, dy, dz);
                    if (!mc.level.getBlockState(p).is(Blocks.RESPAWN_ANCHOR)) continue;
                    if (mc.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(p)) > rangeSq) continue;
                    return p;
                }
            }
        }
        return null;
    }
}
