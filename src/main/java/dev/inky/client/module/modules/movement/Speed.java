package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Faster ground and air movement.
 *
 * <p>Movement is applied in {@code Entity.move} through the movement mixin, the moment the player
 * actually moves, after the game has added input, friction and gravity.
 *
 * <p>How vanilla walking works, for reference: each tick your input adds
 * {@code speed * 0.216 / friction^3} on the ground (0.1 walking, 0.13 sprinting, on ordinary blocks
 * with friction 0.6) or 0.02 in the air (0.026 sprinting), then horizontal speed is multiplied by
 * {@code friction * 0.91}. That settles at about 4.3 blocks per second walking and 5.6 sprinting,
 * and a sprint jump adds a 0.2 push forward. Strafe replaces that with a set speed in the direction
 * you press, BunnyHop also jumps as soon as you land, and Boost multiplies the vanilla result.
 */
public class Speed extends Module {

    public static Speed INSTANCE;

    public enum Mode { STRAFE, BUNNYHOP, BOOST }

    public final EnumSetting<Mode> mode = register(new EnumSetting<>("Mode",
        "Strafe moves at a set speed, BunnyHop also jumps continuously, Boost multiplies normal walking", Mode.STRAFE));
    public final NumberSetting<Float> moveSpeed = register(new NumberSetting<>("Move Speed",
        "Speed in blocks per second (normal sprinting is about 5.6)", 9f, 4f, 40f));
    public final NumberSetting<Float> boost = register(new NumberSetting<>("Boost",
        "Multiplier on normal ground movement", 1.5f, 1.05f, 3f));
    public final NumberSetting<Float> hopStrength = register(new NumberSetting<>("Hop Strength",
        "Upward speed of each hop; 0.42 is a normal jump, lower hops stay closer to the ground", 0.42f, 0.2f, 0.6f));
    public final BooleanSetting onlyOnGround = register(new BooleanSetting("Only On Ground",
        "Only speed you up while on the ground", false));
    public final BooleanSetting sprintOnly = register(new BooleanSetting("Sprint Only",
        "Only while sprinting", false));
    public final BooleanSetting keepMomentum = register(new BooleanSetting("Keep Momentum",
        "In the air, turning does not cost you speed", true));
    public final BooleanSetting pauseSneaking = register(new BooleanSetting("Pause While Sneaking",
        "Walk normally while sneaking", true));
    public final BooleanSetting pauseInSlowBlocks = register(new BooleanSetting("Pause In Water And Webs",
        "Move normally in water, lava, cobwebs, powder snow, berry bushes and on ladders", true));

    public Speed() {
        super("Speed", "Move faster on the ground and in the air", Category.MOVEMENT);
        INSTANCE = this;
        moveSpeed.visibleWhen(() -> mode.getValue() != Mode.BOOST);
        boost.visibleWhen(() -> mode.getValue() == Mode.BOOST);
        hopStrength.visibleWhen(() -> mode.getValue() == Mode.BUNNYHOP);
        onlyOnGround.visibleWhen(() -> mode.getValue() == Mode.STRAFE);
        keepMomentum.visibleWhen(() -> mode.getValue() != Mode.BOOST);
    }

    private static boolean inSlowBlock(LocalPlayer p) {
        if (p.isInWater() || p.isInLava() || p.onClimbable()) return true;
        AABB box = p.getBoundingBox();
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            BlockState state = p.level().getBlockState(pos);
            if (state.is(Blocks.COBWEB) || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.SWEET_BERRY_BUSH)) return true;
        }
        return false;
    }

    /** The movement to use for this move, or null to leave vanilla movement alone. */
    public Vec3 modify(Vec3 delta) {
        LocalPlayer p = mc.player;
        if (!isEnabled() || p == null || p.isPassenger() || p.isFallFlying() || p.getAbilities().flying) return null;
        if (sprintOnly.get() && !p.isSprinting()) return null;
        if (pauseSneaking.get() && p.isShiftKeyDown()) return null;
        if (pauseInSlowBlocks.get() && inSlowBlock(p)) return null;

        var keys = p.input.keyPresses;
        double forward = (keys.forward() ? 1 : 0) - (keys.backward() ? 1 : 0);
        double strafe = (keys.left() ? 1 : 0) - (keys.right() ? 1 : 0);
        if (forward == 0 && strafe == 0) return null;

        if (mode.getValue() == Mode.BOOST) {
            // Scale this move only, not the stored velocity, so the boost never compounds.
            if (!p.onGround()) return null;
            double m = boost.asDouble();
            return new Vec3(delta.x * m, delta.y, delta.z * m);
        }
        if (mode.getValue() == Mode.STRAFE && onlyOnGround.get() && !p.onGround()) return null;

        double len = Math.sqrt(forward * forward + strafe * strafe);
        forward /= len;
        strafe /= len;
        double yaw = Math.toRadians(p.getYRot());
        double dx = -Math.sin(yaw) * forward + Math.cos(yaw) * strafe;
        double dz = Math.cos(yaw) * forward + Math.sin(yaw) * strafe;

        double magnitude = moveSpeed.asDouble() / 20.0;
        if (!p.onGround() && keepMomentum.get()) magnitude = Math.max(Math.hypot(delta.x, delta.z), magnitude);

        double y = delta.y;
        if (mode.getValue() == Mode.BUNNYHOP && p.onGround() && !keys.jump()) {
            p.jumpFromGround();
            y = hopStrength.asDouble() + p.getJumpBoostPower();
        }
        Vec3 out = new Vec3(dx * magnitude, y, dz * magnitude);
        p.setDeltaMovement(out);
        return out;
    }
}
