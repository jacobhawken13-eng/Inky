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
        if (!isEnabled() || p.getAbilities().flying) return false;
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
        AABB b = p.getBoundingBox();
        double m = edgeMargin.asDouble();
        double depth = Math.max(0.6, minFall.asDouble());
        AABB probe = new AABB(b.minX + m, b.minY - depth, b.minZ + m, b.maxX - m, b.minY, b.maxZ - m);
        return p.level().noCollision(p, probe);
    }
}
