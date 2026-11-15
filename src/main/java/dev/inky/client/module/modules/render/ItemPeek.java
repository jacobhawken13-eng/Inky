package dev.inky.client.module.modules.render;

import dev.inky.client.InkyClient;
import dev.inky.client.core.WaypointManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shows what other players carry, from the item data the server sends with them.
 *
 * <p>Held items and armour reach every client nearby as whole copies of the item
 * ({@code ServerEntity} pairing and {@code LivingEntity.handleEquipmentChanges} both send
 * {@code itemStack.copy()}), with every component the client needs to draw or describe them. So:
 * <ul>
 *   <li><b>Lodestone compasses.</b> The compass carries the exact place it points to
 *       ({@code lodestone_tracker}): dimension and coordinates. A compass linked to a lodestone
 *       at home is a player's base, in their hand. Each one seen is noted, and can become a
 *       waypoint.</li>
 *   <li><b>Shulker boxes and bundles.</b> Their whole contents ({@code container},
 *       {@code bundle_contents}).</li>
 *   <li><b>Books.</b> Title, author and pages of a written book, or the pages of one being
 *       written.</li>
 * </ul>
 * Look at a player to see a panel of what they hold. A server running Paper can be set to strip
 * item data sent to others; vanilla, and servers that leave that off, send all of it.
 */
public class ItemPeek extends Module {

    public static ItemPeek INSTANCE;

    public final BooleanSetting compasses = register(new BooleanSetting("Lodestone Compasses",
        "Note where other players' lodestone compasses point: often their base", true));
    public final BooleanSetting waypoints = register(new BooleanSetting("Compass Waypoints",
        "Add a waypoint where each compass points", true));
    public final BooleanSetting containers = register(new BooleanSetting("Shulkers And Bundles", "Show what is inside", true));
    public final BooleanSetting books = register(new BooleanSetting("Books", "Show the title and pages of books they hold", true));
    public final BooleanSetting mobs = register(new BooleanSetting("Armour Stands And Mobs",
        "Also look at what armour stands and mobs hold", false));
    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range", "Blocks to look for players in", 48, 8, 128));

    private static final EquipmentSlot[] SLOTS = {
        EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };
    private static final int PAD = 6, LINE = 10, ICON = 12;

    /** A compass target seen in someone's hand. */
    public record Sighting(String who, GlobalPos target, long time) {}

    /** Compass targets seen, keyed by who and where, oldest first. */
    private final Map<String, Sighting> sightings = new LinkedHashMap<>();

    public ItemPeek() {
        super("ItemPeek", "See inside other players' shulkers and books, and where their compasses point", Category.RENDER);
        INSTANCE = this;
        waypoints.visibleWhen(compasses::get);
    }

    @Override public void onWorldChanged() { sightings.clear(); }

    /** Compass targets seen so far, for the self-test. */
    public List<Sighting> sightings() {
        return List.copyOf(sightings.values());
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null || !compasses.get()) return;
        double rangeSq = (double) range.asInt() * range.asInt();
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || entity == mc.player || !watched(living)) continue;
            if (living.distanceToSqr(mc.player) > rangeSq) continue;
            for (EquipmentSlot slot : SLOTS) {
                var tracker = living.getItemBySlot(slot).get(DataComponents.LODESTONE_TRACKER);
                if (tracker == null || tracker.target().isEmpty()) continue;
                note(living.getName().getString(), tracker.target().get());
            }
        }
    }

    private boolean watched(LivingEntity entity) {
        return entity instanceof Player || (mobs.get() && (entity instanceof ArmorStand || entity instanceof net.minecraft.world.entity.Mob));
    }

    private void note(String who, GlobalPos target) {
        String key = who + "@" + target;
        if (sightings.containsKey(key)) return;
        sightings.put(key, new Sighting(who, target, System.currentTimeMillis()));
        var p = target.pos();
        String dim = target.dimension().identifier().getPath().replace('_', ' ');
        InkyClient.NOTIFICATIONS.push("ItemPeek: " + who + "'s compass points to " + p.getX() + ", " + p.getY() + ", " + p.getZ() + " (" + dim + ")", true);
        InkyClient.LOG.info("[ItemPeek] {}'s lodestone compass points to {} in {}", who, p.toShortString(), target.dimension().identifier());
        if (waypoints.get()) {
            WaypointManager.INSTANCE.add(who + "'s lodestone", p.getX(), p.getY(), p.getZ(), target.dimension().identifier().toString());
        }
    }

    // -- The panel for whoever you look at ----------------------------------------------------------

    /** The watched entity nearest the middle of the screen, within a few degrees and in range. */
    private LivingEntity lookedAt() {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getViewVector(1f);
        LivingEntity best = null;
        double bestCos = Math.cos(Math.toRadians(6));
        double rangeSq = (double) range.asInt() * range.asInt();
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || entity == mc.player || !watched(living)) continue;
            Vec3 to = living.getBoundingBox().getCenter().subtract(eye);
            if (to.lengthSqr() > rangeSq) continue;
            double cos = to.normalize().dot(look);
            if (cos > bestCos) { bestCos = cos; best = living; }
        }
        return best;
    }

    /** One line of the panel: text, colour, and item icons drawn after it. */
    private record Line(String text, int colour, List<ItemStack> icons) {
        Line(String text, int colour) { this(text, colour, List.of()); }
    }

    /** Drawn with the HUD (HudLayer). */
    public void renderPanel(GuiGraphicsExtractor g) {
        if (!isEnabled() || mc.player == null || mc.level == null || mc.gui.screen() != null) return;
        LivingEntity target = lookedAt();
        if (target == null) return;
        List<Line> lines = new ArrayList<>();
        for (EquipmentSlot slot : SLOTS) describe(lines, target.getItemBySlot(slot));
        if (lines.isEmpty()) return;
        lines.addFirst(new Line(target.getName().getString() + " is holding", Palette.TEXT_HI));
        draw(g, mc.font, lines);
    }

    private void describe(List<Line> lines, ItemStack stack) {
        if (stack.isEmpty()) return;
        var tracker = stack.get(DataComponents.LODESTONE_TRACKER);
        if (compasses.get() && tracker != null && tracker.target().isPresent()) {
            var t = tracker.target().get();
            lines.add(new Line("Compass → " + t.pos().getX() + ", " + t.pos().getY() + ", " + t.pos().getZ()
                + " (" + t.dimension().identifier().getPath().replace('_', ' ') + ")", Palette.WARN));
        }
        if (containers.get()) {
            var contents = stack.get(DataComponents.CONTAINER);
            if (contents != null) {
                List<ItemStack> items = contents.nonEmptyItemCopyStream().toList();
                lines.add(new Line(stack.getHoverName().getString() + (items.isEmpty() ? ": empty" : ":"), Palette.TEXT_MID));
                for (int i = 0; i < items.size(); i += 9) lines.add(new Line("", 0, items.subList(i, Math.min(items.size(), i + 9))));
            }
            var bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
            if (bundle != null) {
                List<ItemStack> items = bundle.itemCopyStream().toList();
                lines.add(new Line(stack.getHoverName().getString() + (items.isEmpty() ? ": empty" : ":"), Palette.TEXT_MID));
                for (int i = 0; i < items.size(); i += 9) lines.add(new Line("", 0, items.subList(i, Math.min(items.size(), i + 9))));
            }
        }
        if (books.get()) {
            var written = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
            if (written != null) {
                lines.add(new Line("\"" + written.title().raw() + "\" by " + written.author(), Palette.TEXT_MID));
                addPages(lines, written.pages().stream().map(p -> p.raw().getString()).toList());
            }
            var writable = stack.get(DataComponents.WRITABLE_BOOK_CONTENT);
            if (writable != null) {
                lines.add(new Line("Book being written:", Palette.TEXT_MID));
                addPages(lines, writable.pages().stream().map(p -> p.raw()).toList());
            }
        }
    }

    /** The first lines of a book, trimmed so the panel stays a panel. */
    private void addPages(List<Line> lines, List<String> pages) {
        int shown = 0;
        for (int page = 0; page < pages.size() && shown < 6; page++) {
            for (String line : pages.get(page).split("\n")) {
                if (line.isBlank()) continue;
                if (shown++ >= 6) break;
                lines.add(new Line("  " + (line.length() > 60 ? line.substring(0, 57) + "..." : line), Palette.TEXT_LO));
            }
        }
        if (pages.size() > 1) lines.add(new Line("  (" + pages.size() + " pages)", Palette.TEXT_LO));
    }

    private void draw(GuiGraphicsExtractor g, Font font, List<Line> lines) {
        int w = 0, h = PAD * 2;
        for (Line l : lines) {
            w = Math.max(w, l.icons().isEmpty() ? Draw.width(font, l.text()) : l.icons().size() * (ICON + 2));
            h += l.icons().isEmpty() ? LINE : ICON + 3;
        }
        w += PAD * 2;
        int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();
        int x = sw / 2 + 24, y = Math.max(4, sh / 2 - h / 2);
        Draw.shadow(g, x, y, w, h, 6, 5, 0x70000000);
        Draw.round(g, x, y, w, h, 6, 0x50FFFFFF);
        Draw.round(g, x + 1, y + 1, w - 2, h - 2, 5, 0xF0121218);
        int ly = y + PAD;
        for (Line l : lines) {
            if (l.icons().isEmpty()) {
                Draw.str(g, font, l.text(), x + PAD, ly, l.colour());
                ly += LINE;
                continue;
            }
            int ix = x + PAD;
            for (ItemStack stack : l.icons()) {
                g.pose().pushMatrix();
                g.pose().translate(ix, ly);
                g.pose().scale(ICON / 16f, ICON / 16f);
                g.item(stack, 0, 0);
                g.pose().popMatrix();
                if (stack.getCount() > 1) {
                    g.pose().pushMatrix();
                    g.pose().translate(ix + ICON, ly + ICON - 4);
                    g.pose().scale(0.5f, 0.5f);
                    String n = String.valueOf(stack.getCount());
                    Draw.str(g, font, n, -Draw.width(font, n), 0, Palette.TEXT_HI);
                    g.pose().popMatrix();
                }
                ix += ICON + 2;
            }
            ly += ICON + 3;
        }
    }

    @Override
    public String getInfo() {
        return sightings.isEmpty() ? null : sightings.size() + " compass" + (sightings.size() == 1 ? "" : "es");
    }
}
