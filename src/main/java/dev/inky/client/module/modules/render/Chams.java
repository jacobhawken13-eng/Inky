package dev.inky.client.module.modules.render;

import dev.inky.client.core.FriendManager;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.module.modules.misc.StreamProof;
import dev.inky.client.util.RenderUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * See entities through walls using the vanilla glowing outline, in colours you choose.
 *
 * <p>The outline is the engine own see-through effect. Whether an entity glows comes from
 * {@code Minecraft.shouldEntityAppearGlowing}, and its colour from {@code Entity.getTeamColor},
 * so those are the two hooks.
 *
 * <p>That glow is part of the game frame, so a stream would show it. While StreamProof is active
 * the glow is switched off and each entity is outlined with a box on the hidden overlay instead,
 * in the same colours.
 */
public class Chams extends Module {

    public static Chams INSTANCE;

    /**
     * How the outline is drawn. Vanilla is the game's own thin line; the others replace the
     * shader chain that turns the outline mask into the line (see LevelRendererGlowMixin).
     */
    public enum Style { VANILLA, THICK, GLOW, GLOW_FILL }

    public final EnumSetting<Style> style = register(new EnumSetting<>("Style",
        "Vanilla: the game's thin line. Thick: a bold solid outline. Glow: a soft halo. Glow Fill: a halo and a tinted body. Also used by ChestESP's Glow",
        Style.GLOW));
    public final BooleanSetting players = register(new BooleanSetting("Players", "Outline players", true));
    public final BooleanSetting mobs    = register(new BooleanSetting("Mobs", "Outline other living entities", true));

    public final ColorSetting playerColor = register(new ColorSetting("Player Colour", "Outline colour for players", 0xFFFF6B6B));
    public final ColorSetting friendColor = register(new ColorSetting("Friend Colour", "Outline colour for friends", 0xFF5CE68C));
    public final ColorSetting mobColor    = register(new ColorSetting("Mob Colour", "Outline colour for mobs", 0xFFFFB857));

    private static final double STREAM_RANGE = 128.0;

    private record Outline(AABB box, int argb) {}

    public Chams() {
        super("Chams", "See entity outlines through walls", Category.RENDER);
        INSTANCE = this;
        playerColor.visibleWhen(players::get);
        friendColor.visibleWhen(players::get);
        mobColor.visibleWhen(mobs::get);
    }

    private boolean wanted(Entity entity) {
        if (mc == null || mc.player == null || entity == mc.player) return false;
        if (!(entity instanceof LivingEntity living) || !living.isAlive()) return false;
        return entity instanceof Player ? players.get() : mobs.get();
    }

    /**
     * The shader chain for the outline in the chosen style, or null for the game's own. Applies
     * while Chams or ChestESP's Glow is outlining something; it restyles the Glowing effect too.
     */
    public static Identifier glowChain() {
        Chams chams = INSTANCE;
        if (chams == null || StreamProof.active()) return null;
        boolean chests = ChestESP.INSTANCE != null && ChestESP.INSTANCE.glowing();
        if (!chams.isEnabled() && !chests) return null;
        return switch (chams.style.getValue()) {
            case VANILLA -> null;
            case THICK -> CHAIN_THICK;
            case GLOW -> CHAIN_GLOW;
            case GLOW_FILL -> CHAIN_GLOW_FILL;
        };
    }

    private static final Identifier CHAIN_THICK = Identifier.fromNamespaceAndPath("inky-client", "outline");
    private static final Identifier CHAIN_GLOW = Identifier.fromNamespaceAndPath("inky-client", "glow");
    private static final Identifier CHAIN_GLOW_FILL = Identifier.fromNamespaceAndPath("inky-client", "glow_fill");

    public boolean shouldGlow(Entity entity) {
        return isEnabled() && !StreamProof.active() && wanted(entity);
    }

    /** Outline RGB for an entity this module is making glow. */
    public int colourFor(Entity entity) {
        if (entity instanceof Player) {
            return (FriendManager.INSTANCE.isFriend(entity) ? friendColor : playerColor).rgb();
        }
        return mobColor.rgb();
    }

    /** Stream-safe outlines: boxes on the capture-hidden overlay, only while StreamProof is on. */
    public void onEvent(RenderWorldEvent event) {
        if (!StreamProof.active() || mc.player == null || mc.level == null) return;

        float pt = event.getTickDelta();
        Vec3 cam = ModuleManager.cameraPos();
        double rangeSq = STREAM_RANGE * STREAM_RANGE;
        List<Outline> outlines = new ArrayList<>();
        for (var entity : mc.level.entitiesForRendering()) {
            if (!wanted(entity) || mc.player.distanceToSqr(entity) > rangeSq) continue;
            Vec3 lerp = entity.getPosition(pt);
            AABB box = entity.getBoundingBox().move(
                lerp.x - entity.getX() - cam.x, lerp.y - entity.getY() - cam.y, lerp.z - entity.getZ() - cam.z);
            outlines.add(new Outline(box, 0xFF000000 | colourFor(entity)));
        }
        if (outlines.isEmpty()) return;

        List<Outline> snapshot = List.copyOf(outlines);
        RenderUtil.submitLines(event.getCollector(), event.getPoseStack(), true, (pose, buf) -> {
            for (Outline o : snapshot) {
                float[] c = RenderUtil.rgba(o.argb(), 1f);
                RenderUtil.edges(pose, buf, o.box(), c[0], c[1], c[2], c[3]);
            }
        });
    }
}
