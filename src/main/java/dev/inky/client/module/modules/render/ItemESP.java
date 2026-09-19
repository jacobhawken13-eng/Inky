package dev.inky.client.module.modules.render;

import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.util.RenderUtil;
import dev.inky.client.util.WorldToScreen;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ItemESP extends Module {

    public static ItemESP INSTANCE;

    public final NumberSetting<Float> range = register(new NumberSetting<>("Range", "Render range", 64f, 8f, 256f));
    public final ColorSetting color = register(new ColorSetting("Colour", "Box colour", 0xFFFFD859));
    public final BooleanSetting names = register(new BooleanSetting("Names",
        "Name and count above each dropped item; items lying together share one tag", true));

    public ItemESP() {
        super("ItemESP", "Highlights dropped items through walls", Category.RENDER);
        INSTANCE = this;
    }

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;
        float pt = event.getTickDelta();
        Vec3 cam = ModuleManager.cameraPos();
        double rangeSq = range.asDouble() * range.asDouble();

        List<AABB> boxes = new ArrayList<>();
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof ItemEntity item)) continue;
            if (mc.player.distanceToSqr(entity) > rangeSq) continue;
            Vec3 lerp = item.getPosition(pt);
            boxes.add(item.getBoundingBox().inflate(0.08).move(
                lerp.x - item.getX() - cam.x, lerp.y - item.getY() - cam.y, lerp.z - item.getZ() - cam.z));
        }
        float[] c = RenderUtil.rgba(color.argb(), 1f);
        RenderUtil.boxes(event.getCollector(), event.getPoseStack(), boxes, c[0], c[1], c[2], c[3]);
    }

    // -- Name tags --------------------------------------------------------------------------------

    /** Items this close together get one tag, so a pile of drops does not stack tags on top of each other. */
    private static final double GROUP = 1.25;
    private static final int MAX_ROWS = 4, ROW_H = 12, PAD = 3, ICON = 10, GAP = 4;

    private static final class Pile {
        double x, z, top, n;
        /** Each kind of item by name, in first-seen order. */
        final Map<String, Kind> items = new LinkedHashMap<>();
    }

    /** One kind of item in a pile: a stack for the icon and colour, and the total count. */
    private static final class Kind {
        final ItemStack stack;
        int count;
        Kind(ItemStack stack) { this.stack = stack; }
    }

    private record Row(ItemStack stack, String name, String count, int colour) {}

    /** Draws the name tags; called from the HUD layer. */
    public void renderLabels(GuiGraphicsExtractor g) {
        if (!isEnabled() || !names.get() || mc.player == null || mc.level == null || !WorldToScreen.begin()) return;
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        double rangeSq = range.asDouble() * range.asDouble();

        List<Pile> piles = new ArrayList<>();
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof ItemEntity item) || mc.player.distanceToSqr(entity) > rangeSq) continue;
            ItemStack stack = item.getItem();
            if (stack.isEmpty()) continue;
            Vec3 pos = item.getPosition(partial);
            Pile pile = null;
            for (Pile p : piles) {
                if (Math.abs(p.x / p.n - pos.x) < GROUP && Math.abs(p.z / p.n - pos.z) < GROUP
                        && Math.abs(p.top - pos.y) < GROUP + 0.5) { pile = p; break; }
            }
            if (pile == null) { pile = new Pile(); pile.top = pos.y; piles.add(pile); }
            pile.x += pos.x;
            pile.z += pos.z;
            pile.n++;
            pile.top = Math.max(pile.top, pos.y + item.getBbHeight());
            String name = stack.getHoverName().getString();
            pile.items.computeIfAbsent(name, k -> new Kind(stack)).count += stack.getCount();
        }
        if (piles.isEmpty()) return;

        Vec3 cam = WorldToScreen.cameraPos();
        record Tag(Pile pile, WorldToScreen.Point point, double dist) {}
        List<Tag> tags = new ArrayList<>();
        for (Pile p : piles) {
            double x = p.x / p.n, z = p.z / p.n, y = p.top + 0.3;
            WorldToScreen.Point pt = WorldToScreen.project(x, y, z);
            if (pt != null) tags.add(new Tag(p, pt, Math.sqrt(cam.distanceToSqr(x, y, z))));
        }
        tags.sort(Comparator.comparingDouble(Tag::dist).reversed()); // far first, so near tags sit on top

        Font font = mc.font;
        float prevScale = Draw.currentPixelScale() / Draw.guiScale();
        try {
            for (Tag t : tags) drawTag(g, font, t.pile(), t.point(), t.dist());
        } finally {
            Draw.setUiScale(prevScale);
            Draw.setOpacity(1f);
        }
    }

    private void drawTag(GuiGraphicsExtractor g, Font font, Pile pile, WorldToScreen.Point pt, double dist) {
        List<Row> rows = new ArrayList<>();
        int kinds = pile.items.size();
        for (Kind k : pile.items.values()) {
            if (rows.size() == MAX_ROWS - 1 && kinds > MAX_ROWS) break;
            rows.add(new Row(k.stack, k.stack.getHoverName().getString(), k.count > 1 ? "×" + k.count : null, nameColour(k.stack)));
        }
        String more = kinds > rows.size() ? "+" + (kinds - rows.size()) + " more" : null;
        String distText = Math.round(dist) + "m";

        int w = 0;
        for (Row r : rows) {
            int rw = ICON + GAP + Draw.width(font, r.name()) + (r.count() != null ? GAP + Draw.width(font, r.count()) : 0);
            w = Math.max(w, rw);
        }
        if (more != null) w = Math.max(w, Draw.width(font, more));
        int distW = Draw.width(font, distText);
        w += GAP + distW + PAD * 2;
        int h = rows.size() * ROW_H + (more != null ? ROW_H - 2 : 0) + 4;

        float t = (float) Math.max(0, Math.min(1, (dist - 8) / 56));
        float scale = 1f - 0.2f * t;
        Draw.setOpacity(1f - 0.4f * t);

        g.pose().pushMatrix();
        g.pose().translate(pt.x(), pt.y());
        g.pose().scale(scale, scale);
        Draw.setUiScale(scale);
        int x = -w / 2, y = -h;
        int accent = color.argb() & 0xFFFFFF;
        Draw.shadow(g, x, y, w, h, 4, 3, 0x60000000);
        Draw.round(g, x, y, w, h, 4, 0x80000000 | accent);
        Draw.round(g, x + 1, y + 1, w - 2, h - 2, 3, 0xF0121218);

        int ry = y + 2;
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            int tx = x + PAD;
            g.pose().pushMatrix();
            g.pose().translate(tx, ry + 1);
            g.pose().scale(ICON / 16f, ICON / 16f);
            g.item(r.stack(), 0, 0);
            g.pose().popMatrix();
            tx += ICON + GAP;
            Draw.str(g, font, r.name(), tx, ry + 2, r.colour());
            tx += Draw.width(font, r.name()) + GAP;
            if (r.count() != null) Draw.str(g, font, r.count(), tx, ry + 2, Palette.TEXT_MID);
            if (i == 0) Draw.str(g, font, distText, x + w - PAD - distW, ry + 2, Palette.TEXT_LO);
            ry += ROW_H;
        }
        if (more != null) Draw.str(g, font, more, x + PAD + ICON + GAP, ry + 1, Palette.TEXT_LO);
        g.pose().popMatrix();
    }

    /** The colour the game gives the item's name: its rarity, white for common items. */
    private static int nameColour(ItemStack stack) {
        var colour = net.minecraft.network.chat.TextColor.fromLegacyFormat(stack.getRarity().color());
        return colour == null || colour.equals(net.minecraft.network.chat.TextColor.WHITE)
            ? Palette.TEXT_HI : 0xFF000000 | colour.getValue();
    }
}
