package dev.inky.client.module.modules.render;

import dev.inky.client.core.FriendManager;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.RenderUtil;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Boxes around entities, through walls, in configurable colours. */
public class ESP extends Module {

    public enum BoxMode { OUTLINE, FILLED, BOTH, CORNERS }

    public final EnumSetting<BoxMode> boxMode = register(new EnumSetting<>("Box Mode", "How to draw the box", BoxMode.OUTLINE));
    public final BooleanSetting players = register(new BooleanSetting("Players", "Show players", true));
    public final BooleanSetting mobs    = register(new BooleanSetting("Mobs", "Show hostile and neutral mobs", true));
    public final BooleanSetting animals = register(new BooleanSetting("Animals", "Show passive animals", false));
    public final BooleanSetting throughWalls = register(new BooleanSetting("Through Walls", "Draw over terrain", true));
    public final NumberSetting<Float> fillAlpha = register(new NumberSetting<>("Fill Opacity", "Filled-face opacity", 0.22f, 0.05f, 0.8f));
    public final NumberSetting<Float> range = register(new NumberSetting<>("Range", "Render range", 64f, 10f, 256f));

    public final ColorSetting playerColor  = register(new ColorSetting("Player Colour", "Box colour for players", 0xFFFF6B6B));
    public final ColorSetting friendColor  = register(new ColorSetting("Friend Colour", "Box colour for friends", 0xFF5CE68C));
    public final ColorSetting hostileColor = register(new ColorSetting("Mob Colour", "Box colour for mobs", 0xFFFFB857));
    public final ColorSetting passiveColor = register(new ColorSetting("Animal Colour", "Box colour for animals", 0xFFA6C8FF));

    public ESP() {
        super("ESP", "Draws boxes around entities through walls", Category.RENDER);
        friendColor.visibleWhen(players::get);
        playerColor.visibleWhen(players::get);
        hostileColor.visibleWhen(mobs::get);
        passiveColor.visibleWhen(animals::get);
    }

    private record Target(AABB box, int argb) {}

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;

        float pt = event.getTickDelta();
        Vec3 cam = ModuleManager.cameraPos();
        double rangeSq = range.asDouble() * range.asDouble();

        List<Target> targets = new ArrayList<>();
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || entity == mc.player || !living.isAlive()) continue;
            if (mc.player.distanceToSqr(entity) > rangeSq) continue;
            if (!typeAllowed(living)) continue;
            Vec3 lerp = living.getPosition(pt);
            AABB box = living.getBoundingBox().move(
                lerp.x - living.getX() - cam.x, lerp.y - living.getY() - cam.y, lerp.z - living.getZ() - cam.z);
            targets.add(new Target(box, colorFor(living)));
        }
        if (targets.isEmpty()) return;

        List<Target> snapshot = List.copyOf(targets);
        boolean through = throughWalls.get();
        BoxMode mode = boxMode.getValue();
        float fill = fillAlpha.asFloat();

        if (mode == BoxMode.FILLED || mode == BoxMode.BOTH) {
            RenderUtil.submitFilled(event.getCollector(), event.getPoseStack(), through, (pose, buf) -> {
                for (Target t : snapshot) {
                    float[] c = RenderUtil.rgba(t.argb(), fill);
                    RenderUtil.faces(pose, buf, t.box(), c[0], c[1], c[2], c[3]);
                }
            });
        }
        if (mode != BoxMode.FILLED) {
            boolean corners = mode == BoxMode.CORNERS;
            RenderUtil.submitLines(event.getCollector(), event.getPoseStack(), through, (pose, buf) -> {
                for (Target t : snapshot) {
                    float[] c = RenderUtil.rgba(t.argb(), 1f);
                    if (corners) RenderUtil.corners(pose, buf, t.box(), c[0], c[1], c[2], c[3]);
                    else         RenderUtil.edges(pose, buf, t.box(), c[0], c[1], c[2], c[3]);
                }
            });
        }
    }

    private boolean typeAllowed(LivingEntity e) {
        if (e instanceof Player) return players.get();
        if (e instanceof Animal) return animals.get();
        return mobs.get();
    }

    private int colorFor(LivingEntity e) {
        if (e instanceof Player) return FriendManager.INSTANCE.isFriend(e) ? friendColor.argb() : playerColor.argb();
        if (e instanceof Animal) return passiveColor.argb();
        return hostileColor.argb();
    }
}
