package dev.inky.client.module.modules.combat;

import dev.inky.client.core.RotationManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.CombatUtil;
import dev.inky.client.util.InventoryUtil;
import dev.inky.client.util.RotationUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

public class AutoCrystal extends Module {

    public final NumberSetting<Float> placeRange = register(new NumberSetting<>("Place Range", "Crystal place range", 4.0f, 1.0, 6.0));
    public final NumberSetting<Float> breakRange = register(new NumberSetting<>("Break Range", "Crystal break range", 4.0f, 1.0, 6.0));
    public final NumberSetting<Float> minDamage  = register(new NumberSetting<>("Min Damage", "Minimum damage to place", 6.0f, 0.0, 30.0));
    public final NumberSetting<Float> maxSelfDmg = register(new NumberSetting<>("Max Self Dmg", "Maximum self damage", 8.0f, 0.0, 30.0));
    public final BooleanSetting antiSuicide = register(new BooleanSetting("Anti Suicide", "Never place a lethal crystal", true));
    public final BooleanSetting rotate      = register(new BooleanSetting("Rotate", "Silently look at the crystal", true));
    public final NumberSetting<Integer> delay = register(new NumberSetting<>("Delay", "Ticks between actions", 1, 0, 10));

    private int tickCounter;

    public AutoCrystal() {
        super("AutoCrystal", "Places and detonates end crystals", Category.COMBAT);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;
        if (dev.inky.client.module.modules.player.AutoEat.isEating()) return;
        if (tickCounter++ < delay.asInt()) return;
        tickCounter = 0;

        // Collect players and crystals in a single pass. Scanning every entity once per crystal
        // made this quadratic, which is brutal on a crowded server.
        List<Player> players = new ArrayList<>();
        List<EndCrystal> crystals = new ArrayList<>();
        for (var entity : mc.level.entitiesForRendering()) {
            if (entity instanceof Player p && p != mc.player && p.isAlive()) players.add(p);
            else if (entity instanceof EndCrystal c) crystals.add(c);
        }
        if (players.isEmpty()) return;

        // Phase 1: detonate an existing crystal that is near somebody.
        double breakSq = breakRange.asDouble() * breakRange.asDouble();
        for (EndCrystal crystal : crystals) {
            if (mc.player.distanceToSqr(crystal) > breakSq) continue;
            boolean nearPlayer = false;
            for (Player p : players) {
                if (p.distanceToSqr(crystal) <= 36.0) { nearPlayer = true; break; }
            }
            if (!nearPlayer) continue;

            if (rotate.get()) {
                float[] rots = RotationUtil.getRotations(mc.player.getEyePosition(), crystal.position());
                RotationManager.INSTANCE.face(rots[0], rots[1]);
            }
            mc.gameMode.attack(mc.player, crystal);
            mc.player.swing(InteractionHand.MAIN_HAND);
            return;
        }

        // Phase 2: place a new one. Check for the item before doing any search work.
        int crystalSlot = InventoryUtil.findItemHotbar(Items.END_CRYSTAL);
        if (crystalSlot == -1) return;

        Player bestTarget = null;
        double bestDist = Double.MAX_VALUE;
        for (Player p : players) {
            double d = mc.player.distanceToSqr(p);
            if (d < bestDist) { bestDist = d; bestTarget = p; }
        }
        if (bestTarget == null) return;

        BlockPos bestPos    = null;
        float    bestDamage = 0f;
        int searchR = (int) Math.ceil(placeRange.asDouble());
        BlockPos origin = mc.player.blockPosition();
        double placeSq = placeRange.asDouble() * placeRange.asDouble();

        for (int dx = -searchR; dx <= searchR; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -searchR; dz <= searchR; dz++) {
                    BlockPos candidate = origin.offset(dx, dy, dz);
                    if (!CombatUtil.isValidCrystalPos(candidate, mc.level)) continue;

                    Vec3 crystalPos = Vec3.atCenterOf(candidate).add(0, 1, 0);
                    if (crystalPos.distanceToSqr(mc.player.getEyePosition()) > placeSq) continue;

                    float targetDmg = CombatUtil.calculateCrystalDamage(crystalPos, bestTarget);
                    if (targetDmg < minDamage.asFloat() || targetDmg <= bestDamage) continue;

                    float selfDmg = CombatUtil.calculateCrystalDamage(crystalPos, mc.player);
                    if (selfDmg > maxSelfDmg.asFloat()) continue;
                    if (antiSuicide.get() && selfDmg >= mc.player.getHealth()) continue;

                    bestDamage = targetDmg;
                    bestPos    = candidate;
                }
            }
        }

        if (bestPos == null) return;

        int prevSlot = mc.player.getInventory().getSelectedSlot();
        InventoryUtil.switchToSlot(crystalSlot);

        if (rotate.get()) {
            Vec3 aim = Vec3.atCenterOf(bestPos).add(0, 0.5, 0);
            float[] rots = RotationUtil.getRotations(mc.player.getEyePosition(), aim);
            RotationManager.INSTANCE.face(rots[0], rots[1]);
        }

        var hit = new net.minecraft.world.phys.BlockHitResult(
            Vec3.atCenterOf(bestPos).add(0, 0.5, 0), net.minecraft.core.Direction.UP, bestPos, false);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        mc.player.swing(InteractionHand.MAIN_HAND);

        InventoryUtil.switchToSlot(prevSlot);
    }
}
