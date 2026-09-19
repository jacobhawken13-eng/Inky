package dev.inky.client.ui;

import dev.inky.client.module.modules.render.Search;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Icons;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The block list on Search's page in the ClickGUI: a search bar that suggests any block in the
 * game as you type (by its name or its id), and the blocks you have added, each with its colour
 * and a button to take it off.
 *
 * <p>Keys: Up and Down pick a suggestion, Enter adds it, Tab completes the text to it, Escape
 * clears the bar and then leaves it.
 */
final class SearchBlocksPanel {

    private record Rect(int x, int y, int w, int h) {
        boolean has(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    /** A block the bar can suggest: its name as shown in game and its id, both lower case for matching. */
    private record Entry(Block block, String name, String nameLower, String id) {}

    private static final int MAX_SUGGESTIONS = 7, FIELD_H = 22, ROW_H = 20, MAX_TEXT = 48;

    private static List<Entry> allBlocks;

    private String text = "";
    private boolean focused;
    private int highlight;
    private List<Entry> suggestions = List.of();

    private Rect field;
    private final List<Rect> suggestionRects = new ArrayList<>();
    private final List<Block> removeBlocks = new ArrayList<>();
    private final List<Rect> removeRects = new ArrayList<>();

    boolean focused() { return focused; }

    void unfocus() { focused = false; }

    // -- Drawing ----------------------------------------------------------------------------------

    /** Draws the panel at {@code y} and returns the y below it. */
    int draw(GuiGraphicsExtractor g, Font font, Search search, int x, int y, int w, double mx, double my) {
        suggestionRects.clear();
        removeRects.clear();
        removeBlocks.clear();

        // The bar.
        field = new Rect(x, y, w, FIELD_H);
        boolean hover = field.has(mx, my);
        if (focused) Draw.round(g, x - 1, y - 1, w + 2, FIELD_H + 2, Palette.R_MD + 1, Palette.alpha(Palette.accent, 0.55f));
        Draw.round(g, x, y, w, FIELD_H, Palette.R_MD, focused || hover ? Palette.SURFACE_3 : Palette.SURFACE_2);
        Icons.search(g, x + 10, y + 7, focused ? Palette.accent : Palette.TEXT_LO);
        boolean empty = text.isEmpty();
        String shown = empty && !focused ? "Add a block: type its name" : text;
        Draw.str(g, font, shown, x + 24, y + 7, empty && !focused ? Palette.TEXT_LO : Palette.TEXT_HI);
        if (focused && (System.currentTimeMillis() / 530) % 2 == 0) {
            int cx = x + 24 + Draw.width(font, text);
            Draw.fill(g, cx, y + 5, cx + 1, y + FIELD_H - 5, Palette.accent);
        }
        // Tab hint: the rest of the highlighted name, faint, after what you typed.
        if (focused && !suggestions.isEmpty()) {
            String name = suggestions.get(Math.min(highlight, suggestions.size() - 1)).name();
            if (name.toLowerCase(Locale.ROOT).startsWith(text.toLowerCase(Locale.ROOT)) && name.length() > text.length()) {
                Draw.str(g, font, name.substring(text.length()), x + 24 + Draw.width(font, text), y + 7, Palette.TEXT_LO);
            }
            Draw.strRight(g, font, "Tab", x + w - 10, y + 8, Palette.TEXT_LO, Draw.Face.SM);
        }
        y += FIELD_H + 4;

        // Suggestions, right under the bar while typing.
        if (focused && !text.isBlank()) {
            if (suggestions.isEmpty()) {
                Draw.str(g, font, "No block matches \"" + text + "\"", x + 4, y + 4, Palette.TEXT_LO);
                y += ROW_H;
            } else {
                int listH = suggestions.size() * ROW_H + 4;
                Draw.round(g, x, y, w, listH, Palette.R_MD, Palette.SURFACE);
                Map<Block, Integer> added = search.customBlocks();
                int ry = y + 2;
                for (int i = 0; i < suggestions.size(); i++) {
                    Entry e = suggestions.get(i);
                    Rect row = new Rect(x + 2, ry, w - 4, ROW_H);
                    suggestionRects.add(row);
                    boolean on = i == highlight || row.has(mx, my);
                    if (on) Draw.round(g, row.x(), row.y(), row.w(), row.h(), Palette.R_SM, Palette.HOVER);
                    icon(g, e.block(), row.x() + 4, ry + 3);
                    Draw.str(g, font, e.name(), row.x() + 24, ry + 6, Palette.TEXT_HI);
                    boolean has = added.containsKey(e.block());
                    String tail = has ? "added" : e.id().replace("minecraft:", "");
                    Draw.strRight(g, font, tail, row.x() + row.w() - 8, ry + 7, has ? Palette.SUCCESS : Palette.TEXT_LO, Draw.Face.SM);
                    ry += ROW_H;
                }
                y += listH + 4;
            }
        }

        // What you have added.
        Map<Block, Integer> blocks = search.customBlocks();
        if (blocks.isEmpty()) {
            Draw.str(g, font, "No blocks added yet.", x + 4, y + 4, Palette.TEXT_LO);
            return y + ROW_H + 4;
        }
        for (Map.Entry<Block, Integer> e : blocks.entrySet()) {
            Rect row = new Rect(x, y, w, ROW_H + 2);
            if (row.has(mx, my)) Draw.round(g, row.x(), row.y(), row.w(), row.h(), Palette.R_SM, Palette.SURFACE_2);
            Draw.dot(g, x + 5, y + 8, 6, e.getValue());
            icon(g, e.getKey(), x + 16, y + 3);
            Draw.str(g, font, e.getKey().getName().getString(), x + 36, y + 7, Palette.TEXT_HI);
            Rect remove = new Rect(x + w - 20, y + 3, 16, 16);
            boolean overRemove = remove.has(mx, my);
            if (overRemove) Draw.round(g, remove.x(), remove.y(), remove.w(), remove.h(), Palette.R_SM, Palette.alpha(Palette.DANGER, 0.25f));
            Draw.str(g, font, "×", remove.x() + 5, remove.y() + 3, overRemove ? Palette.DANGER : Palette.TEXT_LO);
            removeRects.add(remove);
            removeBlocks.add(e.getKey());
            y += ROW_H + 2;
        }
        return y + 6;
    }

    /** The block's item, small; blocks with no item (portals, fire) get a plain square. */
    private static void icon(GuiGraphicsExtractor g, Block block, int x, int y) {
        ItemStack stack = new ItemStack(block.asItem());
        if (stack.isEmpty() || stack.is(Items.AIR)) {
            Draw.round(g, x + 2, y + 2, 10, 10, 2, 0xFF000000 | block.defaultMapColor().col);
            return;
        }
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(14f / 16f, 14f / 16f);
        g.item(stack, 0, 0);
        g.pose().popMatrix();
    }

    // -- Input ------------------------------------------------------------------------------------

    /** Handles a click; true when the panel used it. */
    boolean mouseClicked(Search search, double mx, double my) {
        if (field != null && field.has(mx, my)) {
            focused = true;
            return true;
        }
        for (int i = 0; i < suggestionRects.size() && i < suggestions.size(); i++) {
            if (suggestionRects.get(i).has(mx, my)) {
                add(search, suggestions.get(i).block());
                return true;
            }
        }
        for (int i = 0; i < removeRects.size(); i++) {
            if (removeRects.get(i).has(mx, my)) {
                search.removeCustom(removeBlocks.get(i));
                return true;
            }
        }
        focused = false;
        return false;
    }

    /** Handles a key while the bar is focused; true when used. */
    boolean keyPressed(Search search, int key) {
        if (!focused) return false;
        switch (key) {
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (!text.isEmpty()) setText(text.substring(0, text.length() - 1));
            }
            case GLFW.GLFW_KEY_ESCAPE -> {
                if (!text.isEmpty()) setText("");
                else focused = false;
            }
            case GLFW.GLFW_KEY_DOWN -> { if (!suggestions.isEmpty()) highlight = (highlight + 1) % suggestions.size(); }
            case GLFW.GLFW_KEY_UP -> { if (!suggestions.isEmpty()) highlight = (highlight - 1 + suggestions.size()) % suggestions.size(); }
            case GLFW.GLFW_KEY_TAB -> {
                if (!suggestions.isEmpty()) setText(suggestions.get(highlight).name());
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                if (!suggestions.isEmpty()) add(search, suggestions.get(highlight).block());
            }
            default -> { }
        }
        return true; // a focused text field keeps every key, so typing never toggles modules
    }

    boolean charTyped(char c) {
        if (!focused || c < ' ' || text.length() >= MAX_TEXT) return false;
        setText(text + c);
        return true;
    }

    private void add(Search search, Block block) {
        search.addCustom(block);
        setText("");
    }

    private void setText(String value) {
        text = value;
        highlight = 0;
        suggestions = match(value);
    }

    // -- Matching ---------------------------------------------------------------------------------

    /**
     * Blocks whose name or id matches, best first: the name starting with the text, then a word of
     * the name starting with it, then the name or id containing it; shorter names first within each.
     */
    static List<Entry> match(String raw) {
        String q = raw.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return List.of();
        String qId = q.replace(' ', '_');
        List<Entry> best = new ArrayList<>();
        List<Integer> ranks = new ArrayList<>();
        for (Entry e : blocks()) {
            int rank;
            if (e.nameLower().equals(q) || e.id().endsWith(":" + qId)) rank = 0;
            else if (e.nameLower().startsWith(q)) rank = 1;
            else if (e.nameLower().contains(" " + q)) rank = 2;
            else if (e.nameLower().contains(q) || e.id().contains(qId)) rank = 3;
            else continue;
            best.add(e);
            ranks.add(rank * 1000 + e.name().length());
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < best.size(); i++) order.add(i);
        order.sort((a, b) -> Integer.compare(ranks.get(a), ranks.get(b)));
        List<Entry> out = new ArrayList<>();
        for (int i = 0; i < order.size() && out.size() < MAX_SUGGESTIONS; i++) out.add(best.get(order.get(i)));
        return out;
    }

    /** Every block in the game, including ones from other mods, read once. */
    private static List<Entry> blocks() {
        if (allBlocks != null) return allBlocks;
        List<Entry> list = new ArrayList<>();
        for (Block b : BuiltInRegistries.BLOCK) {
            if (b == Blocks.AIR || b == Blocks.CAVE_AIR || b == Blocks.VOID_AIR) continue;
            String name = b.getName().getString();
            list.add(new Entry(b, name, name.toLowerCase(Locale.ROOT), BuiltInRegistries.BLOCK.getKey(b).toString()));
        }
        return allBlocks = list;
    }
}
