package dev.inky.client.module.modules.combat;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.world.phys.Vec3;

import java.util.Random;

/**
 * Anti knockback.
 *
 * <p>Knockback reaches the client as a server velocity update (hits, arrows, fishing rods) or as
 * an explosion push (TNT, crystals, wind charges). The previous version multiplied the player's
 * whole velocity after the update, so at 0% a hit also wiped out your own sprinting, jumping and
 * falling and froze you in the air. Now only the part the update added is scaled:
 * {@code kept = before + (after - before) * percent}. At 0% you keep moving exactly as you were.
 *
 * <p>Pushing is separate from knockback and has its own switches: other entities shoving you,
 * flowing water carrying you, and the nudge out of a block you are standing inside.
 */
public class Velocity extends Module {

    public static Velocity INSTANCE;

    public enum Mode { SCALE, JUMP_RESET }

    public final EnumSetting<Mode> mode = register(new EnumSetting<>("Mode",
        "Scale shrinks knockback to your percentages; Jump Reset takes it but jumps as you are hit, like a skilled player",
        Mode.SCALE));
    public final NumberSetting<Float> horizontal = register(new NumberSetting<>("Horizontal",
        "Percent of sideways knockback you take", 0f, 0f, 100f));
    public final NumberSetting<Float> vertical = register(new NumberSetting<>("Vertical",
        "Percent of upward knockback you take", 0f, 0f, 100f));
    public final NumberSetting<Float> chance = register(new NumberSetting<>("Chance",
        "Percent of hits this applies to; below 100 looks more natural", 100f, 0f, 100f));
    public final BooleanSetting onlyWhenHurt = register(new BooleanSetting("Only When Hurt",
        "Only reduce knockback that comes with damage, so launch pads and fishing rods still move you", false));
    public final BooleanSetting explosions = register(new BooleanSetting("Explosions",
        "Also reduce knockback from TNT, crystals and wind charges", true));
    public final BooleanSetting noEntityPush = register(new BooleanSetting("No Entity Push",
        "Players and mobs cannot shove you by walking into you", true));
    public final BooleanSetting noWaterPush = register(new BooleanSetting("No Water Push",
        "Flowing water does not carry you", false));
    public final BooleanSetting noBlockPush = register(new BooleanSetting("No Block Push",
        "You are not nudged out when standing inside a block", false));
    public final BooleanSetting pauseInLiquid = register(new BooleanSetting("Pause In Liquid",
        "Take normal knockback while in water or lava", false));

    private final Random random = new Random();
    private boolean pendingJump;

    public Velocity() {
        super("Velocity", "Anti knockback: cancel or shrink knockback and stop being pushed", Category.COMBAT);
        INSTANCE = this;
        horizontal.visibleWhen(() -> mode.getValue() == Mode.SCALE);
        vertical.visibleWhen(() -> mode.getValue() == Mode.SCALE);
    }

    @Override
    protected void onDisable() { pendingJump = false; }

    private boolean active() {
        if (!isEnabled() || mc.player == null) return false;
        return !(pauseInLiquid.get() && (mc.player.isInWater() || mc.player.isInLava()));
    }

    private boolean rollChance() {
        float c = chance.asFloat();
        return c >= 100f || random.nextFloat() * 100f < c;
    }

    /**
     * A server velocity update for the local player replaced {@code before} with {@code after}.
     * Returns the velocity to keep instead, or null to leave vanilla's.
     */
    public Vec3 onVelocityUpdate(Vec3 before, Vec3 after) {
        if (!active()) return null;
        if (onlyWhenHurt.get() && mc.player.hurtTime <= 0) return null;
        if (!rollChance()) return null;
        return reduce(before, after);
    }

    /** An explosion pushed the local player from {@code before} to {@code after}. Same contract. */
    public Vec3 onExplosion(Vec3 before, Vec3 after) {
        if (!active() || !explosions.get() || !rollChance()) return null;
        return reduce(before, after);
    }

    private Vec3 reduce(Vec3 before, Vec3 after) {
        if (mode.getValue() == Mode.JUMP_RESET) {
            // Take the knockback, then jump next tick: jumping as you are hit is how skilled players
            // cut knockback, and it looks entirely legitimate.
            if (mc.player.onGround()) pendingJump = true;
            return null;
        }
        double h = horizontal.asFloat() / 100.0, v = vertical.asFloat() / 100.0;
        Vec3 added = after.subtract(before);
        return new Vec3(before.x + added.x * h, before.y + added.y * v, before.z + added.z * h);
    }

    /**
     * Read while the keys are applied: press jump for Jump Reset. A real key press, so the server
     * is told about the jump; calling the jump directly moved you without the key, which an
     * anti-cheat replaying your keys (Grim) sees as movement that cannot happen.
     */
    public boolean consumeJump(net.minecraft.client.player.LocalPlayer p) {
        if (!pendingJump) return false;
        pendingJump = false;
        return isEnabled() && p.onGround();
    }

    public boolean blockEntityPush() { return isEnabled() && noEntityPush.get(); }
    public boolean blockWaterPush()  { return isEnabled() && noWaterPush.get(); }
    public boolean blockBlockPush()  { return isEnabled() && noBlockPush.get(); }
}
