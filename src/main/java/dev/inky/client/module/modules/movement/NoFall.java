package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Prevents fall damage.
 *
 * <p>How fall damage works, for reference: the server adds up how far you have dropped since you
 * were last on the ground, and when you land it deals {@code floor(distance - 3)} damage (a fifth
 * of that on hay bales and honey, none on slime blocks unless sneaking, none into water, cobwebs
 * or powder snow). Whether you are on the ground comes from your own movement packets.
 *
 * <ul>
 *   <li><b>Packet</b> reports being on the ground every tick while you fall, so the server's count
 *       starts again each tick and never reaches the 4 blocks that hurt (even at top speed you fall
 *       under 4 blocks a tick). Anti-cheat plugins check for this.</li>
 *   <li><b>Cancel</b> skips fall damage in your own game. Singleplayer only.</li>
 *   <li><b>Place</b> puts water, powder snow, a cobweb, a hay bale or a slime block where you are
 *       about to land, like a water bucket clutch, and picks the water back up afterwards.</li>
 * </ul>
 * Pause With Mace lets the fall count while you hold a mace, since a mace smash needs it.
 */
public class NoFall extends Module {

    public enum Mode { PACKET, CANCEL, PLACE }
    public enum Landing { WATER_BUCKET, POWDER_SNOW, COBWEB, HAY_BALE, SLIME_BLOCK }

    public static NoFall INSTANCE;

    public final EnumSetting<Mode> mode = register(new EnumSetting<>("Mode",
        "Packet reports being on the ground, Cancel works in singleplayer, Place puts something soft where you land", Mode.PACKET));
    public final EnumSetting<Landing> landing = register(new EnumSetting<>("Place Item",
        "What to place where you land; if it is not in your hotbar, the others are tried", Landing.WATER_BUCKET));
    public final NumberSetting<Float> minFall = register(new NumberSetting<>("Min Fall",
        "Only place for falls at least this many blocks long", 4.0f, 3.0f, 30.0f));
    public final BooleanSetting pickUpWater = register(new BooleanSetting("Pick Up Water",
        "Pick the water back up after landing", true));
    public final BooleanSetting pauseWithMace = register(new BooleanSetting("Pause With Mace",
        "Take falls normally while holding a mace, so mace smashes still work", true));

    private int pickupTicks = -1;
    private int bucketSlot = -1;

    public NoFall() {
        super("NoFall", "Prevents fall damage", Category.MOVEMENT);
        INSTANCE = this;
        landing.visibleWhen(() -> mode.getValue() == Mode.PLACE);
        minFall.visibleWhen(() -> mode.getValue() == Mode.PLACE);
        pickUpWater.visibleWhen(() -> mode.getValue() == Mode.PLACE);
    }

    @Override
    protected void onEnable() { pickupTicks = -1; }

    private boolean holdingMace(LocalPlayer p) {
        return pauseWithMace.get() && p.getMainHandItem().is(Items.MACE);
    }

    /** True when the packet mixin should report being on the ground this tick. */
    public boolean shouldSpoofGround() {
        LocalPlayer p = mc.player;
        return isEnabled() && mode.getValue() == Mode.PACKET && p != null
            && !p.onGround() && !p.isFallFlying() && !p.getAbilities().flying
            && p.getDeltaMovement().y < 0 && p.fallDistance >= 2.0 && !holdingMace(p);
    }

    /** True when the fall-damage cancel mixin should fire. */
    public boolean shouldCancelDamage() {
        return isEnabled() && mode.getValue() == Mode.CANCEL && !(mc.player != null && holdingMace(mc.player));
    }

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null || mode.getValue() != Mode.PLACE) return;
        if (pickupTicks >= 0) { tickPickup(p); return; }
        if (p.onGround() || p.getDeltaMovement().y >= 0 || p.isFallFlying() || p.getAbilities().flying || p.isInWater()) return;
        if (holdingMace(p) || mc.gui.screen() != null) return;

        BlockHitResult hit = p.level().clip(new ClipContext(p.position(), p.position().add(0, -6, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, p));
        if (hit.getType() == HitResult.Type.MISS) return;
        if (!p.level().getFluidState(hit.getBlockPos()).isEmpty()) return; // landing in liquid already
        double drop = p.getY() - hit.getLocation().y;
        if (p.fallDistance + drop < minFall.asFloat()) return;
        // Place once landing is at most two ticks away, and never out of reach.
        double speed = -p.getDeltaMovement().y;
        if (drop > Math.max(1.5, speed * 2 + 0.5) || drop > 4.0) return;
        place(p, hit.getBlockPos());
    }

    private static Item itemFor(Landing l) {
        return switch (l) {
            case WATER_BUCKET -> Items.WATER_BUCKET;
            case POWDER_SNOW  -> Items.POWDER_SNOW_BUCKET;
            case COBWEB       -> Items.COBWEB;
            case HAY_BALE     -> Items.HAY_BLOCK;
            case SLIME_BLOCK  -> Items.SLIME_BLOCK;
        };
    }

    private void place(LocalPlayer p, BlockPos ground) {
        int slot = InventoryUtil.findItemHotbar(itemFor(landing.getValue()));
        for (Landing other : Landing.values()) {
            if (slot >= 0) break;
            slot = InventoryUtil.findItemHotbar(itemFor(other));
        }
        if (slot < 0) return;

        int previous = p.getInventory().getSelectedSlot();
        InventoryUtil.switchToSlot(slot);
        Item item = p.getInventory().getItem(slot).getItem();
        if (item == Items.WATER_BUCKET || item == Items.POWDER_SNOW_BUCKET) {
            // Buckets aim with your view, and the use packet carries your rotation, so look straight down for it.
            useLookingDown(p);
            if (item == Items.WATER_BUCKET && pickUpWater.get()) {
                pickupTicks = 0;
                bucketSlot = slot;
            }
        } else {
            BlockHitResult click = new BlockHitResult(Vec3.atCenterOf(ground).add(0, 0.5, 0), Direction.UP, ground, false);
            mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, click);
            p.swing(InteractionHand.MAIN_HAND);
        }
        InventoryUtil.switchToSlot(previous);
    }

    private void tickPickup(LocalPlayer p) {
        if (++pickupTicks > 40) { pickupTicks = -1; return; }
        if (!p.onGround() && !p.isInWater()) return;
        if (bucketSlot < 0 || !p.getInventory().getItem(bucketSlot).is(Items.BUCKET)) { pickupTicks = -1; return; }
        int previous = p.getInventory().getSelectedSlot();
        InventoryUtil.switchToSlot(bucketSlot);
        useLookingDown(p);
        InventoryUtil.switchToSlot(previous);
        pickupTicks = -1;
    }

    private void useLookingDown(LocalPlayer p) {
        float pitch = p.getXRot();
        p.setXRot(90f);
        mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
        p.setXRot(pitch);
    }
}
