package dev.inky.client.module.modules.movement;

import dev.inky.client.InkyClient;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Get through doors, floors, ceilings and walls.
 *
 * <p>Every server, singleplayer included, runs the same movement check: a move is accepted only
 * if it does not put you inside a block you were not already in. That rules out walking through
 * walls (a "noclip"), but not jumping straight to open space on the other side. Tested against
 * the integrated server:
 * <ul>
 *   <li><b>Auto Doors</b> opens wooden doors, trapdoors and fence gates as you walk into them and
 *       closes them behind you. It is an ordinary interaction, so it works everywhere.</li>
 *   <li><b>Vertical Clip</b> puts you in the first open space above the ceiling or below the
 *       floor. The server ignores height differences when it checks a move, so this works in
 *       survival and creative.</li>
 *   <li><b>Wall Clip</b> does the same sideways. The server normally only allows sideways
 *       mismatches in creative, but it also skips that check for 40 ticks after a wind charge's
 *       blast hits you (so wind-charge launches are not flagged). In survival Wall Clip therefore
 *       fires a wind charge at your feet and clips the moment its blast reaches you.</li>
 * </ul>
 *
 * <p><b>Distance.</b> A multiplayer server also rejects moving more than 10 blocks per movement
 * packet it received that tick (at most 5 counted; more than 5 counts as 1). A clip therefore
 * sends two packets at your current position first, then the clip itself: three packets allow
 * about 17 blocks, and even if the game's own position packets land in the same server tick the
 * total stays within 5. Clips are capped at {@value #SERVER_MAX_CLIP} blocks on servers.
 * Singleplayer skips that check, so there the Max Clip Distance setting is the only limit.
 */
public class Phase extends Module {

    public static Phase INSTANCE;

    public final BooleanSetting autoDoors = register(new BooleanSetting("Auto Doors",
        "Open wooden doors, trapdoors and fence gates as you walk into them; works on any server", true));
    public final BooleanSetting closeBehind = register(new BooleanSetting("Close Behind",
        "Close doors this opened once you are through", true));
    public final BooleanSetting verticalClip = register(new BooleanSetting("Vertical Clip",
        "Look up and jump under any ceiling in range, or look down and sneak, to clip through (also Page Up / Page Down)", true));
    public final BooleanSetting wallClip = register(new BooleanSetting("Wall Clip",
        "Walk into a wall or door to come out the other side", false));
    public final BooleanSetting useWindCharges = register(new BooleanSetting("Use Wind Charges",
        "In survival, fire a wind charge at your feet first: servers allow sideways clips right after its blast", true));
    public final BooleanSetting voidHover = register(new BooleanSetting("Void Hover",
        "After clipping down under the bedrock, hover with Fly: no blocks can be placed below the world", true));
    public final NumberSetting<Integer> maxClip = register(new NumberSetting<>("Max Clip Distance",
        "Furthest a clip may move you, in blocks; servers cap this at 16, singleplayer allows the full range", 32, 2, 64));

    /** Furthest a single clip may move you on a multiplayer server. */
    static final int SERVER_MAX_CLIP = 16;
    /** Movement packets sent at your current position before a clip, to raise the server's per-tick limit. */
    private static final int FILLER_PACKETS = 2;

    private static final int CLIP_COOLDOWN = 10;
    private static final int DOOR_COOLDOWN = 10;
    private static final float CLIP_PITCH = 45f;
    /** A server correction this soon after a clip means the server rejected the clip. */
    private static final int CORRECTION_WINDOW = 40;
    private static final int WALL_PAUSE = 100;

    /** Doors this module opened (lower half for doors), with the tick they were opened. */
    private final Map<BlockPos, Integer> opened = new HashMap<>();
    /** Last interaction tick per block, so a door is never toggled twice in quick succession. */
    private final Map<BlockPos, Integer> lastUse = new HashMap<>();
    private boolean prevJump, prevSneak;
    private int clipCooldown;
    private int lastClipTick = -1;
    private boolean lastClipWasWall;
    private int wallPausedUntil;

    /** Tick until which a fired wind charge is still expected to land; -1 when none is in flight. */
    private int windChargeDeadline = -1;
    /** Tick until which the server's post-blast window is known to be open. */
    private int windGraceUntil = -1;
    private boolean warnedNoCharges;

    /** Fly was switched on by Void Hover, and its mode before that, so it can be put back. */
    private boolean flyEnabledForVoid;
    private String flyModeBeforeVoid;

    /** Ticks the server skips the sideways check after a wind charge blast (40), minus a safety margin. */
    private static final int WIND_GRACE = 30;
    /** How long to wait for a fired wind charge to land before giving up. */
    private static final int WIND_TIMEOUT = 20;

    public Phase() {
        super("Phase", "Walk through doors, clip through floors, ceilings and walls", Category.MOVEMENT);
        INSTANCE = this;
        closeBehind.visibleWhen(autoDoors::get);
        maxClip.visibleWhen(() -> verticalClip.get() || wallClip.get());
        useWindCharges.visibleWhen(wallClip::get);
        voidHover.visibleWhen(verticalClip::get);
    }

    @Override
    protected void onDisable() {
        opened.clear();
        lastUse.clear();
    }

    @Override
    public void onWorldChanged() {
        opened.clear();
        lastUse.clear();
        lastClipTick = -1;
    }

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null) return;
        if (clipCooldown > 0) clipCooldown--;

        boolean jump = p.input.keyPresses.jump();
        boolean sneak = p.input.keyPresses.shift();
        boolean free = !p.isPassenger();

        if (free && verticalClip.get() && clipCooldown == 0) {
            if (jump && !prevJump && p.getXRot() <= -CLIP_PITCH && hasSolidWithinRange(p, 1)) clipVertical(p, 1);
            else if (sneak && !prevSneak && p.getXRot() >= CLIP_PITCH && p.onGround()) clipVertical(p, -1);
        }
        prevJump = jump;
        prevSneak = sneak;

        if (free && wallClip.get() && clipCooldown == 0 && p.tickCount >= wallPausedUntil
                && p.horizontalCollision && p.input.getMoveVector().y > 0) {
            tryWallClip(p);
        }
        if (free && autoDoors.get() && !p.isSecondaryUseActive()) openDoorsAhead(p);
        if (autoDoors.get() && closeBehind.get()) closePassedDoors(p);
    }

    // -- Clipping ---------------------------------------------------------------------------

    /** Keybind entry points. Return true when they moved you. */
    public boolean clipUp()   { return clipFromKey(1); }
    public boolean clipDown() { return clipFromKey(-1); }

    private boolean clipFromKey(int dir) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return false;
        if (!isEnabled()) {
            InkyClient.NOTIFICATIONS.push("Enable Phase to clip", false);
            return false;
        }
        if (p.isPassenger()) return false;
        return clipVertical(p, dir);
    }

    /** Singleplayer skips the server's distance check, so only the setting limits clips there. */
    private boolean onServer() {
        return !mc.hasSingleplayerServer();
    }

    /** The furthest a clip may go right now: the setting, capped on multiplayer servers. */
    private int clipLimit() {
        return onServer() ? Math.min(maxClip.asInt(), SERVER_MAX_CLIP) : maxClip.asInt();
    }

    /**
     * True when a solid block lies within clip range above (dir 1) or below (dir -1), i.e. there
     * is something to clip through. The look-up-and-jump gesture only fires then, so in open sky
     * it stays an ordinary jump. It used to require a block right against your head, so a ceiling
     * with any headroom under it could only be clipped with the key.
     */
    private boolean hasSolidWithinRange(LocalPlayer p, int dir) {
        AABB box = p.getBoundingBox();
        int range = Math.max(clipLimit(), maxClip.asInt());
        for (int d = 1; d <= range; d++) {
            if (!mc.level.noCollision(p, box.move(0, dir * d, 0))) return true;
        }
        return false;
    }

    /** Moves straight up (dir 1) or down (dir -1) through solid blocks into the first open space. */
    private boolean clipVertical(LocalPlayer p, int dir) {
        clipCooldown = CLIP_COOLDOWN;
        String way = dir > 0 ? "up" : "down";
        AABB box = p.getBoundingBox();
        // Clip from a whole-block height, so you land flush on the block instead of inside its top.
        double baseY = dir > 0 ? Math.ceil(p.getY() - 1.0E-4) : Math.floor(p.getY() + 1.0E-4);
        double shift = baseY - p.getY();
        int limit = clipLimit();
        // Search past the limit, so a clip that is only blocked by the server cap can say so.
        int search = Math.max(limit, maxClip.asInt());
        boolean passedSolid = false;
        for (int d = 1; d <= search; d++) {
            double dy = shift + dir * d;
            if (!mc.level.noCollision(p, box.move(0, dy, 0))) { passedSolid = true; continue; }
            if (!passedSolid) continue; // open space right next to you: that is a jump or a fall, not a clip
            int blocks = (int) Math.round(Math.abs(dy));
            if (blocks > limit) {
                InkyClient.NOTIFICATIONS.push("Open space is " + blocks + " blocks " + way
                    + "; servers allow " + SERVER_MAX_CLIP + " per clip", false);
                return false;
            }
            teleport(p, p.getX(), p.getY() + dy, p.getZ(), false);
            InkyClient.NOTIFICATIONS.push("Clipped " + way + " " + blocks + " blocks", true);
            afterVerticalClip(p);
            return true;
        }
        InkyClient.NOTIFICATIONS.push(passedSolid
            ? "No open space " + way + " within " + search + " blocks"
            : "Nothing to clip through " + way, false);
        return false;
    }

    /**
     * Below the bottom of the world there are no blocks at all: the server refuses to place any, and
     * below 64 blocks under it the void hurts 4 health a tick. After clipping down there, Void Hover
     * turns on Fly (Motion, with Anti Kick) so you hover instead of falling in. Clipping back up above
     * the world turns it off again and restores the Fly mode you had.
     */
    private void afterVerticalClip(LocalPlayer p) {
        Fly fly = Fly.INSTANCE;
        if (fly == null || mc.level == null) return;
        boolean belowWorld = p.getY() < mc.level.getMinY();
        if (belowWorld && voidHover.get()) {
            if (!fly.isEnabled()) {
                flyModeBeforeVoid = fly.mode.getValue().name();
                fly.mode.setValueByName("MOTION");
                fly.antiKick.setValue(true);
                fly.enable();
                flyEnabledForVoid = true;
            }
            InkyClient.NOTIFICATIONS.push("Below the world: hovering with Fly (no blocks can be placed here)", true);
        } else if (!belowWorld && flyEnabledForVoid) {
            flyEnabledForVoid = false;
            if (fly.isEnabled()) fly.disable();
            if (flyModeBeforeVoid != null) fly.mode.setValueByName(flyModeBeforeVoid);
        }
    }

    /** Wall clip on demand, for the self-test. Returns true when it clipped or fired a wind charge. */
    public boolean wallClipNow() {
        return mc.player != null && mc.level != null && tryWallClip(mc.player);
    }

    /** Where a wall clip would land right now, or null when there is no open space behind the wall. */
    private Vec3 wallClipTarget(LocalPlayer p) {
        double yaw = Math.toRadians(p.getYRot());
        double dx = -Math.sin(yaw), dz = Math.cos(yaw);
        // Travel along the nearest axis so you come out square to the wall.
        if (Math.abs(dx) > Math.abs(dz)) { dx = Math.signum(dx); dz = 0; } else { dz = Math.signum(dz); dx = 0; }
        AABB box = p.getBoundingBox();
        boolean passedSolid = false;
        for (double d = 0.25; d <= clipLimit(); d += 0.25) {
            if (!mc.level.noCollision(p, box.move(dx * d, 0, dz * d))) { passedSolid = true; continue; }
            if (!passedSolid) continue;
            return new Vec3(p.getX() + dx * d, p.getY(), p.getZ() + dz * d);
        }
        return null;
    }

    /**
     * Starts a wall clip. In creative, or during a wind charge's grace window, it clips at once. In
     * survival with Use Wind Charges, it fires a wind charge at your feet and clips when the blast
     * arrives ({@link #onExplosionKnockback}). Returns true when it clipped or fired.
     */
    private boolean tryWallClip(LocalPlayer p) {
        if (wallClipTarget(p) == null) return false; // nothing to come out into: do not waste a charge
        boolean graceOpen = windGraceUntil >= p.tickCount;
        if (p.isCreative() || graceOpen || !useWindCharges.get()) return clipWall(p);
        if (windChargeDeadline >= p.tickCount) return false; // one already in flight

        int slot = InventoryUtil.findItemHotbar(Items.WIND_CHARGE);
        if (slot < 0) {
            if (!warnedNoCharges) {
                warnedNoCharges = true;
                InkyClient.NOTIFICATIONS.push("Wall Clip needs wind charges in your hotbar (survival)", false);
            }
            wallPausedUntil = p.tickCount + WALL_PAUSE;
            return false;
        }
        if (p.getCooldowns().isOnCooldown(p.getInventory().getItem(slot))) return false;

        // Fire straight down at your feet. The use packet carries your rotation, so look down for
        // the use itself and turn straight back.
        int previous = p.getInventory().getSelectedSlot();
        float pitch = p.getXRot();
        InventoryUtil.switchToSlot(slot);
        p.setXRot(90f);
        mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
        p.setXRot(pitch);
        InventoryUtil.switchToSlot(previous);

        windChargeDeadline = p.tickCount + WIND_TIMEOUT;
        clipCooldown = WIND_TIMEOUT;
        return true;
    }

    /**
     * Called when an explosion knocks the local player back. If it is the wind charge Wall Clip
     * fired, the server has just opened its post-blast window, so the clip goes through now.
     */
    public void onExplosionKnockback() {
        LocalPlayer p = mc.player;
        if (p == null || windChargeDeadline < p.tickCount) return;
        windChargeDeadline = -1;
        windGraceUntil = p.tickCount + WIND_GRACE;
        warnedNoCharges = false;
        if (!clipWall(p)) InkyClient.NOTIFICATIONS.push("Wind charge landed but there was no space to clip into", false);
    }

    /** Moves through the wall in front of you into the first open space behind it. */
    private boolean clipWall(LocalPlayer p) {
        clipCooldown = CLIP_COOLDOWN;
        Vec3 target = wallClipTarget(p);
        if (target == null) return false;
        teleport(p, target.x, target.y, target.z, true);
        return true;
    }

    /** Test-only: skip the extra packets, to show a long clip is rejected without them. */
    public static boolean testNoFillers;

    private void teleport(LocalPlayer p, double x, double y, double z, boolean wall) {
        if (onServer() && !testNoFillers) {
            // Each movement packet the server receives in a tick adds 10 blocks to what it lets you
            // move that tick. Packets at your own position change nothing but raise that allowance.
            for (int i = 0; i < FILLER_PACKETS; i++) {
                p.connection.send(new ServerboundMovePlayerPacket.Pos(p.getX(), p.getY(), p.getZ(), p.onGround(), p.horizontalCollision));
            }
        }
        p.setPos(x, y, z);
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0;
        p.connection.send(new ServerboundMovePlayerPacket.Pos(x, y, z, false, false));
        lastClipTick = p.tickCount;
        lastClipWasWall = wall;
    }

    /** Called when the server sets the player's position; right after a clip that means it was rejected. */
    public void onServerCorrection() {
        LocalPlayer p = mc.player;
        if (p == null || lastClipTick < 0 || p.tickCount - lastClipTick > CORRECTION_WINDOW) return;
        lastClipTick = -1;
        if (lastClipWasWall) {
            wallPausedUntil = p.tickCount + WALL_PAUSE;
            InkyClient.NOTIFICATIONS.push(useWindCharges.get()
                ? "Server blocked the wall clip" : "Server blocked the wall clip (turn on Use Wind Charges)", false);
        } else {
            InkyClient.NOTIFICATIONS.push("Server blocked the clip", false);
        }
    }

    // -- Doors -------------------------------------------------------------------------------

    private static boolean isOpenable(BlockState s) {
        Block b = s.getBlock();
        if (!s.hasProperty(BlockStateProperties.OPEN)) return false;
        if (b instanceof DoorBlock) return DoorBlock.isWoodenDoor(s); // any door you can open by hand
        if (b instanceof TrapDoorBlock) return b != Blocks.IRON_TRAPDOOR;
        return b instanceof FenceGateBlock;
    }

    /** Doors are two blocks tall; track and toggle them by their lower half. */
    private static BlockPos keyOf(BlockPos pos, BlockState s) {
        if (s.getBlock() instanceof DoorBlock && s.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER) return pos.below();
        return pos.immutable();
    }

    private void openDoorsAhead(LocalPlayer p) {
        Vec2 input = p.input.getMoveVector();
        double forward = input.y, strafe = input.x;
        double len = Math.sqrt(forward * forward + strafe * strafe);
        if (len < 0.1) return;
        double yaw = Math.toRadians(p.getYRot());
        double dx = (-Math.sin(yaw) * forward + Math.cos(yaw) * strafe) / len;
        double dz = ( Math.cos(yaw) * forward + Math.sin(yaw) * strafe) / len;

        // Probe just ahead of you, ignoring the bottom 0.6 so floor trapdoors and steps stay shut.
        AABB ahead = p.getBoundingBox().move(dx * 0.6, 0, dz * 0.6);
        AABB probe = new AABB(ahead.minX, ahead.minY + 0.6, ahead.minZ, ahead.maxX, ahead.maxY, ahead.maxZ);

        for (BlockPos pos : BlockPos.betweenClosed(
                (int) Math.floor(probe.minX), (int) Math.floor(probe.minY), (int) Math.floor(probe.minZ),
                (int) Math.floor(probe.maxX), (int) Math.floor(probe.maxY), (int) Math.floor(probe.maxZ))) {
            BlockState s = mc.level.getBlockState(pos);
            if (!isOpenable(s) || s.getValue(BlockStateProperties.OPEN)) continue;
            VoxelShape shape = s.getCollisionShape(mc.level, pos);
            if (shape.isEmpty() || !shape.bounds().move(pos.getX(), pos.getY(), pos.getZ()).intersects(probe)) continue;

            BlockPos key = keyOf(pos, s);
            if (interact(p, pos, key)) opened.put(key, p.tickCount);
        }
    }

    private void closePassedDoors(LocalPlayer p) {
        Iterator<Map.Entry<BlockPos, Integer>> it = opened.entrySet().iterator();
        while (it.hasNext()) {
            BlockPos key = it.next().getKey();
            BlockState s = mc.level.getBlockState(key);
            if (!isOpenable(s) || !s.getValue(BlockStateProperties.OPEN)) { it.remove(); continue; }

            // Wait until you are clear of the doorway (both halves for doors), then close it.
            AABB doorway = new AABB(key).expandTowards(0, s.getBlock() instanceof DoorBlock ? 1 : 0, 0).inflate(0.4);
            if (p.getBoundingBox().intersects(doorway)) continue;
            if (!p.isWithinBlockInteractionRange(key, 0.0)) { it.remove(); continue; } // walked off: leave it
            if (interact(p, key, key)) it.remove();
        }
    }

    /** Right-clicks the block from your side. Returns false while the block is on cooldown or out of reach. */
    private boolean interact(LocalPlayer p, BlockPos pos, BlockPos key) {
        Integer last = lastUse.get(key);
        if (last != null && p.tickCount - last < DOOR_COOLDOWN) return false;
        if (!p.isWithinBlockInteractionRange(pos, 0.0)) return false;

        Vec3 center = Vec3.atCenterOf(pos);
        Direction face = Direction.getApproximateNearest(p.getEyePosition().subtract(center));
        Vec3 hit = center.add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, new BlockHitResult(hit, face, pos.immutable(), false));
        p.swing(InteractionHand.MAIN_HAND);
        lastUse.put(key, p.tickCount);
        if (lastUse.size() > 64) lastUse.values().removeIf(t -> p.tickCount - t > DOOR_COOLDOWN);
        return true;
    }
}
