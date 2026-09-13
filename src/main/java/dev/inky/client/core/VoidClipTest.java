package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.movement.Fly;
import dev.inky.client.module.modules.movement.Phase;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * Development aid, off unless launched with {@code -Dinky.testVoidServer=true} straight into a
 * local dedicated server (flat world, operator). Clips down through the bedrock floor, checks
 * that Void Hover keeps the player hovering below the world without damage or a kick, tries to
 * place a block against the underside of the bedrock (which the server should refuse), then clips
 * back up. Logs with {@code [voidtest]} and closes the game.
 */
public final class VoidClipTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testVoidServer");

    private static int ticks;
    private static double before, landedY;
    private static float healthBefore;

    private VoidClipTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        Phase phase = Phase.INSTANCE;
        Fly fly = Fly.INSTANCE;
        switch (++ticks) {
            case 100 -> {
                mc.getConnection().sendCommand("gamemode survival");
                mc.getConnection().sendCommand("give @s minecraft:stone 16");
                phase.enable();
                phase.voidHover.setValue(true);
                phase.maxClip.setValueRaw(32);
                if (fly.isEnabled()) fly.disable();
                log(mc, "start, world bottom y " + mc.level.getMinY() + ", on ground " + mc.player.onGround());
            }
            case 140 -> {
                before = mc.player.getY();
                healthBefore = mc.player.getHealth();
                log(mc, "clipDown returned " + phase.clipDown());
                landedY = mc.player.getY();
            }
            case 145 -> log(mc, "after clip: below world " + (mc.player.getY() < mc.level.getMinY())
                    + ", Fly on " + fly.isEnabled() + " mode " + fly.mode.getValue());
            case 245 -> log(mc, "100 ticks hovering: y moved " + fmt(mc.player.getY() - landedY) + " from the landing spot"
                    + ", health " + fmt(mc.player.getHealth()) + " (was " + fmt(healthBefore) + ")"
                    + ", still below world " + (mc.player.getY() < mc.level.getMinY()));
            case 250 -> {
                int slot = InventoryUtil.findItemHotbar(Items.STONE);
                InventoryUtil.switchToSlot(slot);
                BlockPos bedrock = new BlockPos((int) Math.floor(mc.player.getX()), mc.level.getMinY(), (int) Math.floor(mc.player.getZ()));
                Vec3 hit = Vec3.atCenterOf(bedrock).add(0, -0.5, 0);
                var result = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(hit, Direction.DOWN, bedrock, false));
                log(mc, "placing stone under the bedrock (" + mc.level.getBlockState(bedrock).getBlock() + "): result " + result);
            }
            case 270 -> {
                BlockPos below = new BlockPos((int) Math.floor(mc.player.getX()), mc.level.getMinY() - 1, (int) Math.floor(mc.player.getZ()));
                log(mc, "block under the bedrock is " + mc.level.getBlockState(below).getBlock() + ", stone left in hotbar slot: "
                        + mc.player.getInventory().getItem(Math.max(0, InventoryUtil.findItemHotbar(Items.STONE))).getCount());
            }
            case 280 -> {
                before = mc.player.getY();
                log(mc, "clipUp returned " + phase.clipUp());
            }
            case 320 -> log(mc, "40 ticks after clip up: moved " + fmt(mc.player.getY() - before)
                    + ", above world " + (mc.player.getY() >= mc.level.getMinY()) + ", Fly on " + fly.isEnabled()
                    + " mode " + fly.mode.getValue());
            case 340 -> {
                log(mc, "done");
                mc.stop();
            }
            default -> { }
        }
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static void log(Minecraft mc, String msg) {
        InkyClient.LOG.info("[voidtest] {} (pos {}, {}, {})", msg,
                fmt(mc.player.getX()), fmt(mc.player.getY()), fmt(mc.player.getZ()));
    }
}
