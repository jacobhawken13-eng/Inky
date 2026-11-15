package dev.inky.client.ui;

import dev.inky.client.module.modules.misc.PacketControl;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Icons;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.protocol.PacketType;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The packet list on PacketControl's page in the ClickGUI.
 *
 * <ul>
 *   <li>A search bar that suggests any packet as you type (by its name, "move player pos" or
 *       "set_health"), each marked as going out or coming in.</li>
 *   <li>The packets you have added, each with a button to take it off.</li>
 *   <li>Two lists to browse, Outgoing (C2S) and Incoming (S2C), of every packet the game has in any
 *       phase of a connection, by its id. Click a row to add it or take it off. What is typed in the
 *       bar narrows them.</li>
 * </ul>
 * Holding the mouse over any packet shows a note on what it is for and what happens when it is
 * stopped (PacketNotes).
 *
 * <p>Keys: Up and Down pick a suggestion, Enter adds it, Tab completes the text to it, Escape clears
 * the bar and then leaves it.
 */
final class PacketListPanel {

    private record Rect(int x, int y, int w, int h) {
        boolean has(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    /** A packet: its name as shown in suggestions, its id as shown in the lists, and what it is stored by. */
    private record Entry(PacketType<?> type, String name, String nameLower, String path, String key) {}

    private static final int MAX_SUGGESTIONS = 10, FIELD_H = 22, ROW_H = 20, BROWSE_H = 15, MAX_TEXT = 48;
    private static final int OUT = 0xFFFF9F43, IN = 0xFF5CC8FF;

    private static List<Entry> allPackets;

    private String text = "";
    private boolean focused;
    private int highlight;
    private List<Entry> suggestions = List.of();
    private boolean browseOut, browseIn;

    private Rect field, outHeader, inHeader;
    /** The packet under the mouse this frame, for its note. */
    private Entry hovered;
    private final List<Rect> suggestionRects = new ArrayList<>();
    private final List<PacketType<?>> removeTypes = new ArrayList<>();
    private final List<Rect> removeRects = new ArrayList<>();
    private final List<PacketType<?>> browseTypes = new ArrayList<>();
    private final List<Rect> browseRects = new ArrayList<>();

    boolean focused() { return focused; }

    /** For the capture: a packet shown as if the mouse were on it. */
    private Entry debugHover;

    /** For the capture: the outgoing list open, and how many packets there are in the log. */
    void debugOpen() {
        browseOut = true;
        debugHover = packets().stream().filter(e -> e.key().equals("out:container_close")).findFirst().orElse(null);
        dev.inky.client.InkyClient.LOG.info("[packets] without a note: {}", packets().stream().map(Entry::key).filter(k -> !PacketNotes.has(k)).toList());
        long out = packets().stream().filter(e -> PacketControl.outgoing(e.type())).count();
        dev.inky.client.InkyClient.LOG.info("[packets] {} packets to pick from: {} outgoing, {} incoming", packets().size(), out, packets().size() - out);
    }

    void unfocus() { focused = false; }

    // -- Drawing ----------------------------------------------------------------------------------

    /**
     * Draws the panel at {@code y} and returns the y below it. Rows of the long lists outside
     * {@code top} to {@code bottom}, the part of the page on screen, are measured but not drawn.
     */
    int draw(GuiGraphicsExtractor g, Font font, PacketControl control, int x, int y, int w, double mx, double my, int top, int bottom) {
        suggestionRects.clear();
        removeRects.clear();
        removeTypes.clear();
        browseRects.clear();
        browseTypes.clear();
        hovered = null;
        boolean browsing = browseOut || browseIn;

        // The bar.
        field = new Rect(x, y, w, FIELD_H);
        boolean hover = field.has(mx, my);
        if (focused) Draw.round(g, x - 1, y - 1, w + 2, FIELD_H + 2, Palette.R_MD + 1, Palette.alpha(Palette.accent, 0.55f));
        Draw.round(g, x, y, w, FIELD_H, Palette.R_MD, focused || hover ? Palette.SURFACE_3 : Palette.SURFACE_2);
        Icons.search(g, x + 10, y + 7, focused ? Palette.accent : Palette.TEXT_LO);
        boolean empty = text.isEmpty();
        String shown = empty && !focused ? (browsing ? "Narrow the lists: type part of a name" : "Add a packet: type its name") : text;
        Draw.str(g, font, shown, x + 24, y + 7, empty && !focused ? Palette.TEXT_LO : Palette.TEXT_HI);
        if (focused && (System.currentTimeMillis() / 530) % 2 == 0) {
            int cx = x + 24 + Draw.width(font, text);
            Draw.fill(g, cx, y + 5, cx + 1, y + FIELD_H - 5, Palette.accent);
        }
        if (focused && !browsing && !suggestions.isEmpty()) Draw.strRight(g, font, "Tab", x + w - 10, y + 8, Palette.TEXT_LO, Draw.Face.SM);
        y += FIELD_H + 4;

        // Suggestions, right under the bar while typing; the lists below show the same when open.
        if (focused && !browsing && !text.isBlank()) {
            if (suggestions.isEmpty()) {
                Draw.str(g, font, "No packet matches \"" + text + "\"", x + 4, y + 4, Palette.TEXT_LO);
                y += ROW_H;
            } else {
                int listH = suggestions.size() * ROW_H + 4;
                Draw.round(g, x, y, w, listH, Palette.R_MD, Palette.SURFACE);
                int ry = y + 2;
                for (int i = 0; i < suggestions.size(); i++) {
                    Entry e = suggestions.get(i);
                    Rect row = new Rect(x + 2, ry, w - 4, ROW_H);
                    suggestionRects.add(row);
                    boolean on = i == highlight || row.has(mx, my);
                    if (row.has(mx, my)) hovered = e;
                    if (on) Draw.round(g, row.x(), row.y(), row.w(), row.h(), Palette.R_SM, Palette.HOVER);
                    direction(g, font, e.type(), row.x() + 6, ry + 6);
                    Draw.str(g, font, e.name(), row.x() + 30, ry + 6, Palette.TEXT_HI);
                    if (control.listed().contains(e.key())) {
                        Draw.strRight(g, font, "added", row.x() + row.w() - 8, ry + 7, Palette.SUCCESS, Draw.Face.SM);
                    }
                    ry += ROW_H;
                }
                y += listH + 4;
            }
        }

        // What you have added.
        if (control.listed().isEmpty()) {
            Draw.str(g, font, "No packets added yet: the groups below decide.", x + 4, y + 4, Palette.TEXT_LO);
            y += ROW_H + 4;
        } else {
            for (Entry e : packets()) {
                if (!control.listed().contains(e.key())) continue;
                Rect row = new Rect(x, y, w, ROW_H + 2);
                if (row.has(mx, my)) {
                    Draw.round(g, row.x(), row.y(), row.w(), row.h(), Palette.R_SM, Palette.SURFACE_2);
                    if (my >= top && my < bottom) hovered = e;
                }
                direction(g, font, e.type(), x + 6, y + 7);
                Draw.str(g, font, e.name(), x + 30, y + 7, Palette.TEXT_HI);
                Rect remove = new Rect(x + w - 20, y + 3, 16, 16);
                boolean overRemove = remove.has(mx, my);
                if (overRemove) Draw.round(g, remove.x(), remove.y(), remove.w(), remove.h(), Palette.R_SM, Palette.alpha(Palette.DANGER, 0.25f));
                Draw.str(g, font, "×", remove.x() + 5, remove.y() + 3, overRemove ? Palette.DANGER : Palette.TEXT_LO);
                removeRects.add(remove);
                removeTypes.add(e.type());
                y += ROW_H + 2;
            }
            y += 6;
        }

        // Every packet there is, to browse.
        outHeader = new Rect(x, y, w, ROW_H);
        y = browse(g, font, control, true, browseOut, outHeader, x, y, w, mx, my, top, bottom);
        inHeader = new Rect(x, y, w, ROW_H);
        y = browse(g, font, control, false, browseIn, inHeader, x, y, w, mx, my, top, bottom);
        return y + 4;
    }

    /** One direction's header, and under it, when open, every packet that way that fits the bar's text. */
    private int browse(GuiGraphicsExtractor g, Font font, PacketControl control, boolean out, boolean open, Rect header,
                       int x, int y, int w, double mx, double my, int top, int bottom) {
        int total = 0, listed = 0;
        for (Entry e : packets()) {
            if (PacketControl.outgoing(e.type()) != out) continue;
            total++;
            if (control.listed().contains(e.key())) listed++;
        }
        Draw.round(g, x, y, w, ROW_H, Palette.R_SM, header.has(mx, my) ? Palette.SURFACE_3 : Palette.SURFACE_2);
        Draw.str(g, font, open ? "-" : "+", x + 7, y + 6, Palette.TEXT_LO);
        Draw.str(g, font, out ? "Outgoing (C2S)" : "Incoming (S2C)", x + 20, y + 6, out ? OUT : IN);
        Draw.strRight(g, font, listed + " of " + total + " added", x + w - 8, y + 7, listed > 0 ? Palette.SUCCESS : Palette.TEXT_LO, Draw.Face.SM);
        y += ROW_H + 2;
        if (!open) return y;

        String q = text.trim().toLowerCase(Locale.ROOT);
        String qId = q.replace(' ', '_');
        int shown = 0;
        for (Entry e : packets()) {
            if (PacketControl.outgoing(e.type()) != out) continue;
            if (!q.isEmpty() && !e.path().contains(qId) && !e.nameLower().contains(q)) continue;
            shown++;
            if (y + BROWSE_H > top && y < bottom) {
                Rect row = new Rect(x, y, w, BROWSE_H);
                boolean has = control.listed().contains(e.key());
                boolean over = row.has(mx, my);
                if (over) {
                    Draw.round(g, row.x(), row.y(), row.w(), row.h(), Palette.R_SM, Palette.HOVER);
                    if (my >= top && my < bottom) hovered = e;
                }
                Draw.str(g, font, e.path(), x + 8, y + 4, has ? Palette.TEXT_HI : Palette.TEXT_LO, Draw.Face.SM);
                Draw.strRight(g, font, has ? (over ? "remove" : "added") : "+", x + w - 8, y + 4,
                    has ? (over ? Palette.DANGER : Palette.SUCCESS) : (over ? Palette.accent : Palette.TEXT_LO), Draw.Face.SM);
                browseRects.add(row);
                browseTypes.add(e.type());
            }
            y += BROWSE_H;
        }
        if (shown == 0) {
            Draw.str(g, font, "None with \"" + text + "\" in the name", x + 8, y + 4, Palette.TEXT_LO, Draw.Face.SM);
            y += BROWSE_H;
        }
        return y + 4;
    }

    /**
     * The note for the packet under the mouse, in a box beside it: its id and direction, then what
     * it is for and what stopping it does. Drawn last, over the page, and kept inside {@code x} to
     * {@code x + w} and {@code top} to {@code bottom}.
     */
    void drawTip(GuiGraphicsExtractor g, Font font, double mx, double my, int x, int w, int top, int bottom) {
        Entry e = hovered != null ? hovered : debugHover;
        if (e == null) return;
        int pad = 7, lineH = 10, boxW = Math.min(250, w - 12);
        List<String> lines = wrap(font, PacketNotes.of(e.key()), boxW - pad * 2);
        int boxH = pad * 2 + 12 + lines.size() * lineH;
        int bx = Math.max(x + 6, Math.min((int) mx + 10, x + w - 6 - boxW));
        int by = (int) my + 14;
        if (by + boxH > bottom - 4) by = (int) my - boxH - 6; // no room below: above the mouse
        by = Math.max(top + 4, by);
        Draw.round(g, bx - 1, by - 1, boxW + 2, boxH + 2, Palette.R_MD + 1, Palette.LINE);
        Draw.round(g, bx, by, boxW, boxH, Palette.R_MD, Palette.SURFACE_3);
        boolean out = PacketControl.outgoing(e.type());
        Draw.str(g, font, e.path(), bx + pad, by + pad, Palette.TEXT_HI, Draw.Face.SM);
        Draw.strRight(g, font, out ? "you send" : "server sends", bx + boxW - pad, by + pad, out ? OUT : IN, Draw.Face.SM);
        int ty = by + pad + 13;
        for (String line : lines) {
            Draw.str(g, font, line, bx + pad, ty, Palette.TEXT_MID, Draw.Face.SM);
            ty += lineH;
        }
    }

    private static List<String> wrap(Font font, String text, int width) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = line.isEmpty() ? word : line + " " + word;
            if (Draw.width(font, candidate, Draw.Face.SM) > width && !line.isEmpty()) {
                out.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(candidate);
            }
        }
        if (!line.isEmpty()) out.add(line.toString());
        return out;
    }

    /** "out" or "in", in its colour. */
    private static void direction(GuiGraphicsExtractor g, Font font, PacketType<?> type, int x, int y) {
        boolean out = PacketControl.outgoing(type);
        Draw.str(g, font, out ? "out" : "in", x, y + 1, out ? OUT : IN, Draw.Face.SM);
    }

    // -- Input ------------------------------------------------------------------------------------

    /** Handles a click; true when the panel used it. */
    boolean mouseClicked(PacketControl control, double mx, double my) {
        if (field != null && field.has(mx, my)) {
            focused = true;
            return true;
        }
        for (int i = 0; i < suggestionRects.size() && i < suggestions.size(); i++) {
            if (suggestionRects.get(i).has(mx, my)) {
                add(control, suggestions.get(i).type());
                return true;
            }
        }
        for (int i = 0; i < removeRects.size(); i++) {
            if (removeRects.get(i).has(mx, my)) {
                control.removeListed(removeTypes.get(i));
                return true;
            }
        }
        // The lists keep the bar as it is: its text is what narrows them.
        if (outHeader != null && outHeader.has(mx, my)) { browseOut = !browseOut; return true; }
        if (inHeader != null && inHeader.has(mx, my)) { browseIn = !browseIn; return true; }
        for (int i = 0; i < browseRects.size(); i++) {
            if (browseRects.get(i).has(mx, my)) {
                PacketType<?> type = browseTypes.get(i);
                if (control.listed().contains(PacketControl.key(type))) control.removeListed(type);
                else control.addListed(type);
                return true;
            }
        }
        focused = false;
        return false;
    }

    /** Handles a key while the bar is focused; true when used. */
    boolean keyPressed(PacketControl control, int key) {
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
                // With a list open, Enter adds nothing unseen: rows are added by clicking them.
                if (!browseOut && !browseIn && !suggestions.isEmpty()) add(control, suggestions.get(highlight).type());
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

    private void add(PacketControl control, PacketType<?> type) {
        control.addListed(type);
        setText("");
    }

    private void setText(String value) {
        text = value;
        highlight = 0;
        suggestions = match(value);
    }

    // -- Matching ---------------------------------------------------------------------------------

    /**
     * Packets whose name matches, best first: the whole name, then the name starting with the text,
     * then a word of it starting with the text, then the name containing it; shorter names first
     * within each. "in" or "out" as the first word keeps to that direction.
     */
    private static List<Entry> match(String raw) {
        String q = raw.trim().toLowerCase(Locale.ROOT).replace('_', ' ').replace(':', ' ');
        Boolean out = null;
        if (q.startsWith("out ")) { out = true; q = q.substring(4).trim(); }
        else if (q.startsWith("in ")) { out = false; q = q.substring(3).trim(); }
        if (q.isEmpty()) return List.of();
        List<Entry> best = new ArrayList<>();
        List<Integer> ranks = new ArrayList<>();
        for (Entry e : packets()) {
            if (out != null && out != PacketControl.outgoing(e.type())) continue;
            int rank;
            if (e.nameLower().equals(q)) rank = 0;
            else if (e.nameLower().startsWith(q)) rank = 1;
            else if (e.nameLower().contains(" " + q)) rank = 2;
            else if (e.nameLower().contains(q)) rank = 3;
            else continue;
            best.add(e);
            ranks.add(rank * 1000 + e.name().length());
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < best.size(); i++) order.add(i);
        order.sort((a, b) -> Integer.compare(ranks.get(a), ranks.get(b)));
        List<Entry> result = new ArrayList<>();
        for (int i = 0; i < order.size() && result.size() < MAX_SUGGESTIONS; i++) result.add(best.get(order.get(i)));
        return result;
    }

    /** Every packet of every phase, by name, read once. */
    private static List<Entry> packets() {
        if (allPackets != null) return allPackets;
        List<Entry> list = new ArrayList<>();
        for (PacketType<?> type : PacketControl.allPackets()) {
            String path = type.id().getPath();
            StringBuilder name = new StringBuilder();
            for (String word : path.split("[_/]")) {
                if (word.isEmpty()) continue;
                if (name.length() > 0) name.append(' ');
                name.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
            list.add(new Entry(type, name.toString(), name.toString().toLowerCase(Locale.ROOT), path, PacketControl.key(type)));
        }
        list.sort(java.util.Comparator.comparing(Entry::path));
        return allPackets = list;
    }
}
