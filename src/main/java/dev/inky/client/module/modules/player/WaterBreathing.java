package dev.inky.client.module.modules.player;

import dev.inky.client.InkyClient;
import dev.inky.client.core.RotationManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Breathe underwater.
 *
 * <p>The server drowns you only while there is water in the block at your eye height
 * ({@code LivingEntity.baseTick}), and refills your air as soon as there is not. A door placed
 * where you stand pushes the water out of both your feet and head blocks: doors cannot be
 * waterlogged, and water is not allowed to flow into them ({@code FlowingFluid.canHoldAnyFluid}
 * excludes doors). Other see-through blocks do not work in 26.2; a cobweb, for example, is
 * washed away by the neighbouring water on the next fluid tick.
 *
 * <p>Water counts as replaceable, so the door goes straight into the water block you are in; it
 * only needs solid ground under it, so you have to be standing on the bottom. A closed door is a
 * 3-pixel slab on one edge of the block, and its facing decides which edge, so the placement
 * faces whichever way keeps that slab clear of your body. Once your air is full the door is
 * broken again (an axe makes it quick). Off the bottom, or with no door, a Water Breathing potion
 * from the hotbar is drunk instead.
 */
public class WaterBreathing extends Module {

    public static WaterBreathing INSTANCE;

    public final BooleanSetting airPocket = register(new BooleanSetting("Air Pocket",
        "Place a door from your hotbar where you stand on the bottom; water cannot get into a door, so you breathe", true));
    public final NumberSetting<Integer> refillAt = register(new NumberSetting<>("Refill At",
        "Act when your air drops to this many bubbles (10 is full)", 3, 1, 9));
    public final BooleanSetting clearPocket = register(new BooleanSetting("Clear Pocket",
        "Break the door once your air is full so you can swim on (an axe makes it quick)", true));
    public final BooleanSetting potions = register(new BooleanSetting("Drink Potions",
        "Drink a Water Breathing potion from your hotbar when a door cannot be placed", true));

    private enum Phase { IDLE, POCKET, CLEARING, DRINKING }

    /** Door slab thickness, in blocks. */
    private static final double SLAB = 3.0 / 16.0;

    private Phase phase = Phase.IDLE;
    /** The door's upper half: the block your head is in. */
    private BlockPos pocket;
    private int phaseTicks, savedSlot = -1;

    /** Pockets placed since launch; read by the server test. */
    public static int debugPockets;

    public WaterBreathing() {
        super("WaterBreathing", "Breathe underwater with a door air pocket or a Water Breathing potion", Category.PLAYER);
        INSTANCE = this;
        refillAt.visibleWhen(() -> airPocket.get() || potions.get());
        clearPocket.visibleWhen(airPocket::get);
    }

    @Override
    protected void onDisable() {
        if (phase == Phase.DRINKING) stopDrinking();
        else if (phase == Phase.CLEARING) finishClearing();
        reset();
    }

    @Override
    public void onWorldChanged() {
        reset();
        savedSlot = -1;
    }

    @Override
    public String getInfo() {
        return switch (phase) {
            case IDLE -> null;
            case POCKET -> "Pocket";
            case CLEARING -> "Clearing";
            case DRINKING -> "Potion";
        };
    }

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null) return;
        phaseTicks++;
        int air = p.getAirSupply(), max = p.getMaxAirSupply();

        switch (phase) {
            case IDLE -> {
                if (!p.isEyeInFluid(FluidTags.WATER) || p.hasEffect(MobEffects.WATER_BREATHING) || p.getAbilities().invulnerable) return;
                if (air > refillAt.asInt() * max / 10) return;
                if (airPocket.get() && placePocket(p)) return;
                if (potions.get()) startDrinking(p);
            }
            case POCKET -> {
                if (!isDoor(pocket)) { trace("the door is gone"); reset(); return; }
                // The door is cleared once your head is out of it: from inside, no face of it faces
                // your eyes, so the break could not be a real click.
                boolean leftIt = !eyeBlock(p).equals(pocket);
                if (!leftIt) return;
                trace("head left the pocket");
                if (clearPocket.get() && inReach(p, pocket)) startClearing(p);
                else reset();
            }
            case CLEARING -> {
                if (!isDoor(pocket) || phaseTicks > 200 || !inReach(p, pocket)) {
                    finishClearing();
                    reset();
                    return;
                }
                Direction face = faceTowardsEyes(p, pocket);
                if (face == null) return; // your head is back inside: wait
                mc.gameMode.continueDestroyBlock(pocket, face);
                p.swing(InteractionHand.MAIN_HAND);
            }
            case DRINKING -> {
                boolean done = phaseTicks > 5 && !p.isUsingItem()
                    && (p.hasEffect(MobEffects.WATER_BREATHING) || !isBreathingPotion(p.getMainHandItem()));
                if (done || phaseTicks > 80 || mc.gui.screen() != null) { stopDrinking(); return; }
                mc.options.keyUse.setDown(true);
            }
        }
    }

    // -- Air pocket -----------------------------------------------------------------------

    private static BlockPos eyeBlock(LocalPlayer p) {
        return BlockPos.containing(p.getX(), p.getEyeY(), p.getZ());
    }

    private static boolean inReach(LocalPlayer p, BlockPos pos) {
        return p.getEyePosition().distanceTo(Vec3.atCenterOf(pos)) <= 4.5;
    }

    private boolean isDoor(BlockPos pos) {
        return pos != null && mc.level.getBlockState(pos).getBlock() instanceof DoorBlock;
    }

    /** Plain water (or seagrass): something a door can be placed into. Waterlogged blocks such as kelp are not. */
    private boolean replaceableWater(BlockPos pos) {
        var state = mc.level.getBlockState(pos);
        return state.getFluidState().is(FluidTags.WATER) && state.canBeReplaced();
    }

    private static int findDoor(LocalPlayer p) {
        var inv = p.getInventory();
        int any = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.is(ItemTags.WOODEN_DOORS)) return i;
            if (any < 0 && stack.getItem() instanceof BlockItem item && item.getBlock() instanceof DoorBlock) any = i;
        }
        return any;
    }

    private record Facing(Direction direction, double clearance) {}

    /**
     * The four facings, best first. A closed door is a slab on the edge opposite its facing (a
     * door facing north sits on the south edge), and the placement fails if that slab would
     * overlap your body, so the facing whose slab is farthest from you comes first.
     */
    private static List<Facing> facings(LocalPlayer p, BlockPos feet) {
        double cx = p.getX() - feet.getX(), cz = p.getZ() - feet.getZ(), half = p.getBbWidth() / 2.0;
        List<Facing> list = new ArrayList<>(List.of(
            new Facing(Direction.NORTH, (1.0 - SLAB) - (cz + half)),
            new Facing(Direction.SOUTH, (cz - half) - SLAB),
            new Facing(Direction.WEST, (1.0 - SLAB) - (cx + half)),
            new Facing(Direction.EAST, (cx - half) - SLAB)));
        list.sort(Comparator.comparingDouble(Facing::clearance).reversed());
        return list;
    }

    private boolean placePocket(LocalPlayer p) {
        if (!p.onGround()) return false;
        BlockPos feet = BlockPos.containing(p.getX(), p.getY(), p.getZ());
        BlockPos head = eyeBlock(p);
        if (!head.equals(feet.above())) return false;
        if (!replaceableWater(feet) || !replaceableWater(head)) return false;
        BlockPos ground = feet.below();
        if (!mc.level.getBlockState(ground).isFaceSturdy(mc.level, ground, Direction.UP)) return false;
        int slot = findDoor(p);
        if (slot < 0) return false;

        // Placed as a player would: looking straight down at the floor under you, facing the way
        // the door should face (the door takes its facing from your yaw). The look goes out in
        // this tick's movement packet and the click follows once the server has it.
        Facing facing = facings(p, feet).get(0);
        if (facing.clearance() < 0) return false;
        float doorYaw = facing.direction().toYRot();
        RotationManager.INSTANCE.request(doorYaw, 90f, 120);
        if (!RotationManager.INSTANCE.aligned(doorYaw, 90f, 1f)) return false;

        Vec3 eye = p.getEyePosition();
        var seen = new net.minecraft.world.phys.AABB(ground).clip(eye, eye.add(0, -p.blockInteractionRange(), 0));
        if (seen.isEmpty()) return false;
        int previous = p.getInventory().getSelectedSlot();
        InventoryUtil.switchToSlot(slot);
        boolean placed = false;
        try {
            // The client predicts the door from your rotation: give it the one the server has, or
            // it shows a door facing the camera, whose collision box can push you out of the pocket.
            var hit = new BlockHitResult(seen.get(), Direction.UP, ground, false);
            boolean[] ok = new boolean[1];
            RotationManager.INSTANCE.withServerRotation(p,
                () -> ok[0] = mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, hit).consumesAction());
            placed = ok[0];
            trace("door facing " + facing.direction() + (placed ? " placed" : " refused"));
        } finally {
            InventoryUtil.switchToSlot(previous);
        }
        if (!placed) return false;

        p.swing(InteractionHand.MAIN_HAND);
        pocket = head;
        setPhase(Phase.POCKET);
        debugPockets++;
        return true;
    }

    /**
     * A face of the block that faces your eyes, the only kind a player can click, or null while
     * your eyes are inside the block. Breaking the door through its top from inside it was flagged.
     */
    private static Direction faceTowardsEyes(LocalPlayer p, BlockPos block) {
        Vec3 eye = p.getEyePosition();
        Direction best = null;
        double bestGap = 0;
        for (Direction d : Direction.values()) {
            double plane = d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? block.get(d.getAxis()) + 1 : block.get(d.getAxis());
            double gap = (eye.get(d.getAxis()) - plane) * d.getAxisDirection().getStep();
            if (gap > bestGap) { bestGap = gap; best = d; }
        }
        return best;
    }

    /** An axe for wooden doors, a pickaxe for metal ones; otherwise whatever is in hand. */
    private void startClearing(LocalPlayer p) {
        var inv = p.getInventory();
        boolean wooden = mc.level.getBlockState(pocket).is(BlockTags.WOODEN_DOORS);
        int tool = -1;
        for (int i = 0; i < 9 && tool < 0; i++) {
            if (inv.getItem(i).is(wooden ? ItemTags.AXES : ItemTags.PICKAXES)) tool = i;
        }
        savedSlot = inv.getSelectedSlot();
        if (tool >= 0) InventoryUtil.switchToSlot(tool);
        Direction face = faceTowardsEyes(p, pocket);
        if (face == null) { reset(); return; }
        mc.gameMode.startDestroyBlock(pocket, face);
        p.swing(InteractionHand.MAIN_HAND);
        setPhase(Phase.CLEARING);
    }

    private void finishClearing() {
        if (mc.gameMode != null) mc.gameMode.stopDestroyBlock();
        restoreSlot();
    }

    // -- Potion ---------------------------------------------------------------------------

    public static boolean isBreathingPotion(ItemStack stack) {
        if (!stack.is(Items.POTION)) return false;
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        return contents != null && (contents.is(Potions.WATER_BREATHING) || contents.is(Potions.LONG_WATER_BREATHING));
    }

    private void startDrinking(LocalPlayer p) {
        var inv = p.getInventory();
        for (int i = 0; i < 9; i++) {
            if (!isBreathingPotion(inv.getItem(i))) continue;
            savedSlot = inv.getSelectedSlot();
            InventoryUtil.switchToSlot(i);
            setPhase(Phase.DRINKING);
            return;
        }
    }

    private void stopDrinking() {
        if (mc.options != null) mc.options.keyUse.setDown(false);
        restoreSlot();
        reset();
    }

    // -- State ----------------------------------------------------------------------------

    /** Launch with -Dinky.traceWaterBreathing=true to log every phase change and why. */
    private static final boolean TRACE = Boolean.getBoolean("inky.traceWaterBreathing");

    private void trace(String why) {
        if (!TRACE || mc.player == null || mc.level == null) return;
        BlockPos eye = eyeBlock(mc.player);
        InkyClient.LOG.info("[waterbreathing] {} -> {} ({}): air {}, eye {} = {}, pocket {} = {}",
            phase, why, phaseTicks, mc.player.getAirSupply(), eye.toShortString(), mc.level.getBlockState(eye).getBlock(),
            pocket == null ? "-" : pocket.toShortString(), pocket == null ? "-" : mc.level.getBlockState(pocket).getBlock());
    }

    private void restoreSlot() {
        if (savedSlot >= 0) InventoryUtil.switchToSlot(savedSlot);
        savedSlot = -1;
    }

    private void setPhase(Phase next) {
        trace("enter " + next);
        phase = next;
        phaseTicks = 0;
    }

    private void reset() {
        if (phase != Phase.IDLE) trace("reset");
        phase = Phase.IDLE;
        pocket = null;
        phaseTicks = 0;
    }
}
