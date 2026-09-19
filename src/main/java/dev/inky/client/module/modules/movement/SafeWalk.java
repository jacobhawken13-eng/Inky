package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.AABB;

/**
 * Stops you walking off ledges.
 *
 * <p>This switches on the game's own sneaking edge check ({@code Player.maybeBackOffFromEdge}): each
 * move is trimmed back 0.05 blocks at a time until it would no longer drop you further than your
 * step height, exactly as when sneaking, but standing up and at full speed.
 *
 * <p>Min Fall lets you walk off small drops and only holds you back at deep ones. Sneak At Edge
 * crouches for real as your feet reach an edge, the way players bridge by hand.
 */
public class SafeWalk extends Module {

    public static SafeWalk INSTANCE;

    public final NumberSetting<Float> minFall = register(new NumberSetting<>("Min Fall",
        "Only hold you back at drops at least this many blocks deep", 1.0f, 0.6f, 20f));
    public final BooleanSetting sneakAtEdge = register(new BooleanSetting("Sneak At Edge",
        "Crouch for real as your feet reach an edge, like bridging by hand", false));
    public final NumberSetting<Float> edgeMargin = register(new NumberSetting<>("Edge Margin",
        "How much of your feet may still be on the block when you crouch; higher crouches sooner", 0.15f, 0.0f, 0.29f));

    public SafeWalk() {
        super("SafeWalk", "Stops you walking off ledges", Category.MOVEMENT);
        INSTANCE = this;
        edgeMargin.visibleWhen(sneakAtEdge::get);
    }

    /** True when the edge check should hold you back this move. */
    public boolean holdAtEdge(LocalPlayer p) {
        // With Sneak At Edge a real crouch holds you, which the server sees and replays; this
        // hold is client-side only, so an anti-cheat that replays your movement walks you off.
        if (!isEnabled() || sneakAtEdge.get() || p.getAbilities().flying) return false;
        double depth = minFall.asDouble();
        if (depth <= 0.61) return true; // the game's own check already stops at step height
        // Look just past each side of you: if any side drops at least Min Fall, hold at edges.
        AABB box = p.getBoundingBox();
        double reach = box.getXsize() + 0.05;
        double[][] dirs = { { reach, 0 }, { -reach, 0 }, { 0, reach }, { 0, -reach } };
        for (double[] d : dirs) {
            AABB probe = box.move(d[0], 0, d[1]);
            if (p.level().noCollision(p, new AABB(probe.minX, probe.minY - depth, probe.minZ, probe.maxX, probe.minY, probe.maxZ))) {
                return true;
            }
        }
        return false;
    }

    /** True when Sneak At Edge should hold the sneak key this tick. */
    public boolean forceSneak(LocalPlayer p) {
        if (!isEnabled() || !sneakAtEdge.get() || !p.onGround() || p.getAbilities().flying || p.isPassenger()) return false;
        return edgeAhead(p, edgeMargin.asDouble(), Math.max(0.6, minFall.asDouble()));
    }

    /**
     * True when this tick's move would take your feet off the ground at a drop at least
     * {@code depth} deep: your speed plus a step in the direction of the keys, with {@code margin}
     * of your feet allowed over the edge. Crouching only once the feet were already over the edge
     * let a fast move carry you off before the crouch could hold you.
     */
    public static boolean edgeAhead(LocalPlayer p, double margin, double depth) {
        AABB b = p.getBoundingBox();
        net.minecraft.world.phys.Vec2 in = p.input.getMoveVector();
        // The keys are relative to the camera, which a silent rotation does not turn.
        double yaw = Math.toRadians(dev.inky.client.core.RotationManager.INSTANCE.cameraYaw(p));
        double ix = in.x * Math.cos(yaw) - in.y * Math.sin(yaw), iz = in.y * Math.cos(yaw) + in.x * Math.sin(yaw);
        var v = p.getDeltaMovement();
        b = b.move(v.x + ix * 0.3, 0, v.z + iz * 0.3);
        AABB probe = new AABB(b.minX + margin, b.minY - depth, b.minZ + margin, b.maxX - margin, b.minY, b.maxZ - margin);
        return p.level().noCollision(p, probe);
    }
}
