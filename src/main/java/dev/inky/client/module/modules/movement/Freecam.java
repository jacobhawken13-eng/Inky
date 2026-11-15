package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.RenderUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Detaches the camera from the body.
 *
 * <p>While Freecam is on, your movement keys drive only the camera: the input mixin gives the real
 * player an empty input, so it simply stands still (and falls normally if it was in the air). The
 * previous version let the keys move the player every tick and then snapped it back to where it
 * started, so the server saw the player walk and teleport back over and over; that is what
 * movement-simulation anti-cheats such as Grim flag. Mouse turning goes to the camera as well, so
 * the player's rotation does not change either.
 */
public class Freecam extends Module {

    public static Freecam INSTANCE;

    public final NumberSetting<Float> speed = register(
        new NumberSetting<>("Speed", "Camera movement speed", 1.0f, 0.1f, 5.0f));
    public final BooleanSetting followPlayer = register(new BooleanSetting("Follow Player",
        "Keep the camera behind the player you were looking at when Freecam turned on (or the nearest one)", false));
    public final NumberSetting<Float> followDistance = register(new NumberSetting<>("Follow Distance",
        "Blocks behind the followed player", 4f, 1f, 12f));
    public final BooleanSetting scrollSpeed = register(new BooleanSetting("Scroll For Speed",
        "Scroll the mouse wheel to change camera speed", true));
    public final BooleanSetting toggleOnDamage = register(new BooleanSetting("Toggle On Damage",
        "Turn Freecam off when your player takes damage", true));
    public final BooleanSetting toggleOnDeath = register(new BooleanSetting("Toggle On Death",
        "Turn Freecam off when you die", true));

    private Vec3 cameraPos, prevCameraPos;
    private float camYaw, camPitch;
    private Entity followed;
    private float lastHealth;

    public Freecam() {
        super("Freecam", "Detaches your camera so you can look around", Category.MOVEMENT);
        INSTANCE = this;
        followDistance.visibleWhen(followPlayer::get);
    }

    @Override
    protected void onEnable() {
        if (mc.player == null) { disable(); return; }
        cameraPos     = mc.player.getEyePosition();
        prevCameraPos = cameraPos;
        camYaw        = mc.player.getYRot();
        camPitch      = mc.player.getXRot();
        followed      = null;
        lastHealth    = mc.player.getHealth();
        if (followPlayer.get()) followed = pickFollowTarget();
    }

    @Override
    protected void onDisable() {
        // Nothing to restore: the player never moved while Freecam was on.
        cameraPos = null;
        followed = null;
    }

    @Override public void onWorldChanged() { cameraPos = null; followed = null; }

    private Entity pickFollowTarget() {
        if (mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof Player looked && looked != mc.player) {
            return looked;
        }
        Player nearest = null;
        double best = 64 * 64;
        for (Player other : mc.level.players()) {
            if (other == mc.player) continue;
            double d = other.distanceToSqr(mc.player);
            if (d < best) { best = d; nearest = other; }
        }
        return nearest;
    }

    /** Receives mouse turn deltas in place of the player. Same scaling as vanilla. */
    public void turn(double dx, double dy) {
        camYaw  += (float) dx * 0.15F;
        camPitch = Mth.clamp(camPitch + (float) dy * 0.15F, -90F, 90F);
    }

    /** For the self-tests: puts the camera at a spot, looking a given way. */
    public void debugPlace(Vec3 pos, float yaw, float pitch) {
        cameraPos = pos;
        prevCameraPos = pos;
        camYaw = yaw;
        camPitch = pitch;
    }

    public float getYaw()   { return camYaw; }
    public float getPitch() { return camPitch; }

    public void onEvent(TickEvent event) {
        if (mc.player == null || cameraPos == null) return;
        float health = mc.player.getHealth();
        if ((toggleOnDeath.get() && mc.player.isDeadOrDying()) || (toggleOnDamage.get() && health < lastHealth)) {
            disable();
            return;
        }
        lastHealth = health;
        prevCameraPos = cameraPos;

        if (followPlayer.get() && followed != null && followed.isAlive() && !followed.isRemoved()) {
            Vec3 back = RenderUtil.viewVector(camYaw, camPitch).scale(-followDistance.asDouble());
            cameraPos = followed.getEyePosition().add(back);
            return;
        }

        // Read the keys directly: the player's own input is empty while Freecam is on.
        var o = mc.options;
        double forward = (o.keyUp.isDown() ? 1 : 0) - (o.keyDown.isDown() ? 1 : 0);
        double strafe = (o.keyLeft.isDown() ? 1 : 0) - (o.keyRight.isDown() ? 1 : 0);
        double vertical = (o.keyJump.isDown() ? 1 : 0) - (o.keyShift.isDown() ? 1 : 0);

        double s = speed.asFloat() * 0.4;
        Vec3 look = RenderUtil.viewVector(camYaw, camPitch);
        double yaw = Math.toRadians(camYaw);
        Vec3 right = new Vec3(Math.cos(yaw), 0, Math.sin(yaw));
        cameraPos = cameraPos.add(look.scale(forward * s)).add(right.scale(strafe * s)).add(0, vertical * s, 0);
    }

    /** True while the scroll wheel should change camera speed instead of the hotbar slot. */
    public boolean capturesScroll() {
        return isEnabled() && scrollSpeed.get() && mc.gui.screen() == null;
    }

    public void onScroll(double amount) {
        if (amount == 0) return;
        speed.setValueRaw(Math.max(0.1, Math.min(5.0, speed.asDouble() * (amount > 0 ? 1.2 : 1 / 1.2))));
    }

    public Vec3 getInterpolatedPos(float tickDelta) {
        if (cameraPos == null) return Vec3.ZERO;
        if (prevCameraPos == null) return cameraPos;
        return prevCameraPos.lerp(cameraPos, tickDelta);
    }
}
