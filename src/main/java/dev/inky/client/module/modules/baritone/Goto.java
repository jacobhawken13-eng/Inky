package dev.inky.client.module.modules.baritone;

import dev.inky.client.core.WaypointManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;

/**
 * Walks to coordinates, your last death, or the nearest waypoint. Coordinates are set with
 * {@code .b goto x y z} (or {@code .b goto x z}) or by switching on Use My Position where you stand.
 */
public class Goto extends BaritoneTask {

    public enum Target { COORDINATES, LAST_DEATH, NEAREST_WAYPOINT }

    public final EnumSetting<Target> target = register(new EnumSetting<>("Target",
        "Coordinates (set with .b goto x y z or Use My Position), your last death, or the nearest waypoint", Target.COORDINATES));
    public final BooleanSetting ignoreHeight = register(new BooleanSetting("Ignore Height",
        "Only aim for the X and Z, at whatever height the ground is", false));
    public final BooleanSetting useMyPosition = register(new BooleanSetting("Use My Position",
        "Switch on to save where you are standing as the coordinates", false));
    // Kept for the config file; a slider across the whole world would be unusable, so they are hidden.
    public final NumberSetting<Integer> x = register(new NumberSetting<>("X", "Target X", 0, -30_000_000, 30_000_000));
    public final NumberSetting<Integer> y = register(new NumberSetting<>("Y", "Target Y", 64, -64, 320));
    public final NumberSetting<Integer> z = register(new NumberSetting<>("Z", "Target Z", 0, -30_000_000, 30_000_000));

    public Goto() {
        super("Goto", "Walks to coordinates, your last death or the nearest waypoint");
        ignoreHeight.visibleWhen(() -> target.getValue() == Target.COORDINATES);
        useMyPosition.visibleWhen(() -> target.getValue() == Target.COORDINATES);
        x.visibleWhen(() -> false);
        y.visibleWhen(() -> false);
        z.visibleWhen(() -> false);
        useMyPosition.onChanged(() -> {
            if (!useMyPosition.get()) return;
            if (mc.player != null) {
                var pos = mc.player.blockPosition();
                setCoordinates(pos.getX(), pos.getY(), pos.getZ());
                note("Goto: target set to " + pos.getX() + " " + pos.getY() + " " + pos.getZ());
            }
            useMyPosition.setValue(false);
        });
    }

    public void setCoordinates(int tx, int ty, int tz) {
        x.setValueRaw(tx);
        y.setValueRaw(ty);
        z.setValueRaw(tz);
        target.setValue(Target.COORDINATES);
    }

    @Override
    protected String command() {
        return switch (target.getValue()) {
            case COORDINATES -> ignoreHeight.get()
                ? "goto " + x.asInt() + " " + z.asInt()
                : "goto " + x.asInt() + " " + y.asInt() + " " + z.asInt();
            case LAST_DEATH -> {
                WaypointManager.Waypoint last = null;
                for (WaypointManager.Waypoint w : WaypointManager.INSTANCE.inDimension()) if (w.death()) last = w;
                if (last == null) {
                    note("Goto: no death point saved in this dimension");
                    yield null;
                }
                yield "goto " + last.x() + " " + last.y() + " " + last.z();
            }
            case NEAREST_WAYPOINT -> {
                WaypointManager.Waypoint best = null;
                double bestDistance = Double.MAX_VALUE;
                for (WaypointManager.Waypoint w : WaypointManager.INSTANCE.inDimension()) {
                    if (w.hidden()) continue;
                    double d = mc.player.distanceToSqr(w.x() + 0.5, w.y(), w.z() + 0.5);
                    if (d < bestDistance) { bestDistance = d; best = w; }
                }
                if (best == null) {
                    note("Goto: no waypoints in this dimension (press N to add one)");
                    yield null;
                }
                note("Goto: heading to " + best.name());
                yield "goto " + best.x() + " " + best.y() + " " + best.z();
            }
        };
    }

    @Override
    protected String processGetter() {
        return "getCustomGoalProcess";
    }

    @Override
    public String getInfo() {
        return switch (target.getValue()) {
            case COORDINATES -> x.asInt() + " " + (ignoreHeight.get() ? "" : y.asInt() + " ") + z.asInt();
            case LAST_DEATH -> "Death";
            case NEAREST_WAYPOINT -> "Waypoint";
        };
    }
}
