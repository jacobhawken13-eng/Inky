package dev.inky.client.ui;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.Hologram;
import dev.inky.client.schematic.Placement;
import dev.inky.client.schematic.SchematicLibrary;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.minecraft.world.item.ItemStack;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * The Schematics menu: every file in the schematics folder, and the controls for the one placed.
 *
 * <p>One window over the world. Left, the files, newest first, with their format; hover one to see
 * it turn, click it to place it where you stand. Right, the placed build in cards: where it is
 * (move, turn, mirror, nudge), building it (paste, undo, printer, layers), and what it takes (the
 * materials, and the rescan with its Fix). The Browse button opens the schematic sites in the game.
 */
public class SchematicScreen extends Screen {

    private static final int MARGIN = 10, PAD = 8, GAP = 6, ROW_H = 22, BTN_H = 16, LINE = 11;
    private static final int GREEN = 0xFF7FE08A;

    private List<Path> files = List.of();
    private int scroll, materialsScroll;
    /** On a small screen the build's side has tabs: 0 the controls, 1 the materials. */
    private int tab, controlsScroll;
    /** Where the controls tab is, for the scroll wheel. */
    private int ctlX0, ctlY0, ctlX1, ctlY1;
    private String status;
    private final List<Button> buttons = new ArrayList<>();
    /** The file under the mouse, and since when: its preview shows after a moment. */
    private Path hovered;
    private long hoveredSince;
    private Path debugHover;
    /** Where the lists are, for the scroll wheel. */
    private int listX0, listY0, listX1, listY1, matX0, matY0, matX1, matY1;

    private record Button(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private enum Style { NORMAL, PRIMARY, DANGER, ON }

    public SchematicScreen() {
        super(Component.literal("Schematics"));
    }

    @Override
    protected void init() {
        files = SchematicLibrary.list();
    }

    private Hologram hologram() {
        return Hologram.INSTANCE;
    }

    // -- Drawing ------------------------------------------------------------------------------------

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float a) {
        super.extractRenderState(g, mx, my, a);
        Font font = Minecraft.getInstance().font;
        buttons.clear();

        // The window.
        int wx = MARGIN, wy = MARGIN, ww = width - MARGIN * 2, wh = height - MARGIN * 2;
        Draw.shadow(g, wx, wy, ww, wh, Palette.R_LG, 10, Palette.WINDOW_SHADOW);
        Draw.round(g, wx, wy, ww, wh, Palette.R_LG, Palette.WINDOW_BLUR);

        // Title bar.
        int ty = wy + PAD;
        Draw.dot(g, wx + PAD, ty + 2, 7, Palette.accent);
        Draw.str(g, font, "Schematics", wx + PAD + 12, ty, Palette.TEXT_HI, Draw.Face.BOLD);
        String count = files.size() + (files.size() == 1 ? " file" : " files");
        int cx = wx + PAD + 12 + Draw.width(font, "Schematics", Draw.Face.BOLD) + 8;
        Draw.str(g, font, count, cx, ty, Palette.TEXT_MID);
        String folder = shorten(font, SchematicLibrary.folder().toString(), ww / 3);
        Draw.strRight(g, font, folder, wx + ww - PAD, ty, Palette.TEXT_LO);
        int top = ty + 16;
        Draw.divider(g, wx, top - 4, ww, PAD);

        int listW = Math.max(140, Math.min(250, ww * 2 / 5));
        int bottom = wy + wh - PAD;
        drawFiles(g, font, wx + PAD, top, listW, bottom - top, mx, my);
        int px = wx + PAD + listW + GAP, pw = wx + ww - PAD - px;
        drawBuild(g, font, px, top, pw, bottom - top, mx, my);

        if (status != null) {
            int sw = Draw.width(font, status) + 16;
            Draw.round(g, wx + (ww - sw) / 2, bottom - 18, sw, 16, 4, 0xE0402020);
            Draw.str(g, font, status, wx + (ww - sw) / 2 + 8, bottom - 14, Palette.WARN);
        }
        drawPreview(g, font, wx + PAD + listW + GAP, top);
    }

    // -- Files --------------------------------------------------------------------------------------

    private void drawFiles(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, int mx, int my) {
        int footer = BTN_H * 2 + 10;
        int listH = h - footer;
        Draw.round(g, x, y, w, listH, Palette.R_MD, Palette.SURFACE);
        listX0 = x; listY0 = y; listX1 = x + w; listY1 = y + listH;
        int rows = Math.max(1, (listH - 6) / ROW_H);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, files.size() - rows)));
        Path current = hologram() == null ? null : hologram().file();
        Path hoverNow = null;
        for (int i = 0; i < rows && i + scroll < files.size(); i++) {
            Path f = files.get(i + scroll);
            int ry = y + 3 + i * ROW_H;
            boolean hover = mx >= x && mx < x + w && my >= ry && my < ry + ROW_H;
            boolean chosen = f.equals(current);
            if (chosen) {
                Draw.round(g, x + 3, ry, w - 6, ROW_H - 2, Palette.R_SM, (Palette.accent & 0x00FFFFFF) | 0x40000000);
                Draw.round(g, x + 3, ry + 4, 2, ROW_H - 10, 1, Palette.accent);
            } else if (hover) {
                Draw.round(g, x + 3, ry, w - 6, ROW_H - 2, Palette.R_SM, Palette.HOVER);
            }
            if (hover) {
                hoverNow = f;
                previewY = ry;
            }
            String file = f.getFileName().toString();
            String ext = file.contains(".") ? file.substring(file.lastIndexOf('.') + 1).toUpperCase(Locale.ROOT) : "";
            String name = file.contains(".") ? file.substring(0, file.lastIndexOf('.')) : file;
            Path parent = SchematicLibrary.folder().relativize(f).getParent();
            int tagW = Draw.width(font, ext, Draw.Face.SM) + 8;
            Draw.str(g, font, shorten(font, name, w - tagW - 20), x + 10, ry + 3, chosen || hover ? Palette.TEXT_HI : Palette.TEXT_MID);
            Draw.str(g, font, parent == null ? "schematics" : parent.toString(), x + 10, ry + 12, Palette.TEXT_LO, Draw.Face.SM);
            Draw.pill(g, x + w - tagW - 8, ry + 5, tagW, 10, tagColour(ext));
            Draw.str(g, font, ext, x + w - tagW - 4, ry + 7, Palette.TEXT_HI, Draw.Face.SM);
            final Path target = f;
            buttons.add(new Button(x, ry, w, ROW_H, () -> place(target)));
        }
        if (files.size() > rows) {
            // Scroll bar.
            int trackH = listH - 8, thumbH = Math.max(12, trackH * rows / files.size());
            int thumbY = y + 4 + (trackH - thumbH) * scroll / Math.max(1, files.size() - rows);
            Draw.round(g, x + w - 4, thumbY, 2, thumbH, 1, Palette.SCROLL);
        }
        if (files.isEmpty()) {
            Draw.strCentered(g, font, "No schematics yet", x + w / 2, y + listH / 2 - 14, Palette.TEXT_HI);
            Draw.strCentered(g, font, "Browse sites to find some,", x + w / 2, y + listH / 2, Palette.TEXT_LO);
            Draw.strCentered(g, font, "or drop files in the folder", x + w / 2, y + listH / 2 + 11, Palette.TEXT_LO);
        }

        if (debugHover != null) { hoverNow = debugHover; previewY = y + 20; }
        if (hoverNow == null || !hoverNow.equals(hovered)) {
            hovered = hoverNow;
            hoveredSince = System.currentTimeMillis();
        }

        // Buttons under the list, two to a row.
        int by = y + listH + 6, half = (w - 4) / 2;
        wide(g, font, x, by, half, "Browse sites", Style.PRIMARY, this::browse, mx, my);
        wide(g, font, x + half + 4, by, w - half - 4, "Save from world", Style.NORMAL,
            () -> Minecraft.getInstance().gui.setScreen(new SchematicSaveScreen(this)), mx, my);
        wide(g, font, x, by + BTN_H + 4, half, "Open folder", Style.NORMAL, () -> Util.getPlatform().openPath(SchematicLibrary.folder()), mx, my);
        wide(g, font, x + half + 4, by + BTN_H + 4, w - half - 4, "Refresh", Style.NORMAL, () -> files = SchematicLibrary.list(), mx, my);
    }

    private static int tagColour(String ext) {
        return switch (ext) {
            case "LITEMATIC" -> 0xFF2F6B4F;
            case "NBT" -> 0xFF6B5A2F;
            case "SCHEMATIC" -> 0xFF6B2F4F;
            case "ZIP" -> 0xFF4A4A55;
            default -> 0xFF2F4F7B;
        };
    }

    private int previewY;

    /** The hovered file, turning, beside the list. */
    private void drawPreview(GuiGraphicsExtractor g, Font font, int x, int top) {
        if (hovered == null || System.currentTimeMillis() - hoveredSince < 250) return;
        var entry = SchematicPreviews.get(hovered);
        int cw = 140, ch = cw + 30;
        int cy = Math.max(top, Math.min(previewY - 20, height - MARGIN - PAD - ch));
        Draw.shadow(g, x, cy, cw, ch, Palette.R_MD, 6, 0xA0000000);
        Draw.round(g, x, cy, cw, ch, Palette.R_MD, Palette.SURFACE_2);
        Draw.str(g, font, shorten(font, hovered.getFileName().toString(), cw - 12), x + 6, cy + 5, Palette.TEXT_HI);
        if (entry.error()[0] != null) {
            Draw.str(g, font, "Cannot read it", x + 6, cy + 22, Palette.WARN);
        } else if (entry.preview()[0] == null) {
            Draw.str(g, font, "Drawing...", x + 6, cy + 22, Palette.TEXT_LO);
        } else {
            SchematicPreviews.draw(g, entry, x + 6, cy + 16, cw - 12);
        }
        if (entry.info()[0] != null) Draw.str(g, font, entry.info()[0], x + 6, cy + ch - 12, Palette.TEXT_LO, Draw.Face.SM);
    }

    // -- The placed build ---------------------------------------------------------------------------

    private void drawBuild(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, int mx, int my) {
        matX0 = matX1 = ctlX0 = ctlX1 = 0; // set again by whichever is drawn this frame
        Hologram hl = hologram();
        Placement p = hl == null ? null : hl.placement();
        if (p == null) {
            Draw.round(g, x, y, w, h, Palette.R_MD, Palette.SURFACE);
            int c = x + w / 2, m = y + h / 2;
            Draw.strCentered(g, font, "No build placed", c, m - 20, Palette.TEXT_HI);
            Draw.strCentered(g, font, "Pick a schematic on the left:", c, m - 6, Palette.TEXT_MID);
            Draw.strCentered(g, font, "it goes where you stand.", c, m + 5, Palette.TEXT_MID);
            Draw.strCentered(g, font, "Ctrl+Z undo · Ctrl+Y redo · G corner tool", c, m + 24, Palette.TEXT_LO);
            return;
        }
        var s = p.schematic();

        // Header: name, facts, and how far it is built.
        int hh = 40 + (s.unknownBlocks().isEmpty() ? 0 : 11);
        Draw.round(g, x, y, w, hh, Palette.R_MD, Palette.SURFACE);
        Draw.str(g, font, shorten(font, s.name(), w - 170), x + PAD, y + 6, Palette.TEXT_HI, Draw.Face.BOLD);
        BlockPos o = p.origin();
        String facts = s.format() + "  ·  " + s.sizeX() + "×" + s.sizeY() + "×" + s.sizeZ() + "  ·  " + s.solidCount() + " blocks  ·  at "
            + o.getX() + " " + o.getY() + " " + o.getZ() + "  ·  " + turnName(p) + (p.mirrored() ? ", mirrored" : "");
        Draw.str(g, font, shorten(font, facts, w - PAD * 2), x + PAD, y + 18, Palette.TEXT_LO, Draw.Face.SM);
        double built = hl.progress();
        String state = hl.fixing() ? "Fixing " + pct(hl.pasteProgress())
            : hl.pasting() ? "Pasting " + pct(hl.pasteProgress())
            : hl.undoing() ? (hl.redoing() ? "Redoing " : "Undoing ") + pct(hl.undoProgress())
            : hl.rescanning() ? "Rescanning " + pct(hl.rescanProgress())
            : pct(built) + " built";
        int removeX = rightButton(g, font, x + w - PAD, y + 4, "Remove", Style.DANGER, hl::clear, mx, my);
        Draw.strRight(g, font, state, removeX - 4, y + 6, hl.pasting() || hl.undoing() || hl.rescanning() ? Palette.WARN : Palette.SUCCESS, Draw.Face.BOLD);
        double bar = hl.pasting() ? hl.pasteProgress() : hl.undoing() ? hl.undoProgress() : hl.rescanning() ? hl.rescanProgress() : built;
        int barW = w - PAD * 2;
        Draw.round(g, x + PAD, y + 29, barW, 4, 2, Palette.TRACK);
        if (bar > 0) Draw.gradientRound(g, x + PAD, y + 29, Math.max(4, (int) (barW * Math.min(1, bar))), 4, 2, Palette.accent, Palette.accent2);
        if (!s.unknownBlocks().isEmpty()) {
            Draw.str(g, font, shorten(font, "Left out, not in this version: " + String.join(", ", s.unknownBlocks()), w - PAD * 2),
                x + PAD, y + 38, Palette.WARN, Draw.Face.SM);
        }
        int cy = y + hh + GAP;

        CardBody position = (f, draw) -> {
            f.button("Move here", Style.NORMAL, () -> hl.setPlacement(hl.placement().movedTo(Minecraft.getInstance().player.blockPosition())));
            f.button("Turn 90°", Style.NORMAL, () -> hl.setPlacement(hl.placement().turned()));
            f.button("Mirror", Style.NORMAL, () -> hl.setPlacement(hl.placement().flipped()));
            f.gap(6);
            f.label("Nudge");
            f.segmented(new String[] {"X−", "X+", "Y−", "Y+", "Z−", "Z+"}, -1, i -> {
                int[][] d = {{-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}};
                hl.setPlacement(hl.placement().movedTo(hl.placement().origin().offset(d[i][0], d[i][1], d[i][2])));
            });
        };

        CardBody build = (f, draw) -> {
            if (hl.pasting()) {
                f.label((hl.fixing() ? "Fixing " : "Pasting ") + pct(hl.pasteProgress()) + (hl.farRegionsLeft() > 0 ? ", " + hl.farRegionsLeft() + " far" : ""));
                f.button("Stop", Style.DANGER, hl::stopPaste);
            } else {
                f.button("Paste (OP)", Style.PRIMARY, hl::paste);
            }
            if (hl.undoing()) {
                f.label((hl.redoing() ? "Redoing " : "Undoing ") + pct(hl.undoProgress()));
                f.button("Stop", Style.DANGER, hl::stopUndo);
            } else {
                if (hl.undoable() > 0) f.button("Undo " + hl.undoable(), Style.NORMAL, hl::undo);
                if (hl.redoable() > 0) f.button("Redo " + hl.redoable(), Style.NORMAL, hl::redo);
            }
            f.gap(6);
            int lpt = hl.pasteLayers.asInt();
            f.label("Layers/tick");
            f.stepper(lpt == 0 ? "auto" : String.valueOf(lpt), () -> hl.pasteLayers.setValue(stepLayers(lpt, -1)), () -> hl.pasteLayers.setValue(stepLayers(lpt, 1)));
            f.toggle("Out of render", hl.pasteFar.get(), () -> hl.pasteFar.setValue(!hl.pasteFar.get()));
            f.newline();
            f.label("Clear first");
            f.segmented(new String[] {"Nothing", "Plants & trees", "Everything"}, hl.clearFirst.getValue().ordinal(),
                i -> hl.clearFirst.setValue(Hologram.ClearFirst.values()[i]));
            // How fast commands go: automatic from the server, or a set number a second.
            int cps = hl.maxCommandsPerSecond.asInt();
            f.label("Speed");
            f.stepper(cps == 0 ? "auto " + dev.inky.client.schematic.CommandPacer.rate() + "/s" : cps + "/s",
                () -> hl.maxCommandsPerSecond.setValue(stepRate(cps, -1)), () -> hl.maxCommandsPerSecond.setValue(stepRate(cps, 1)));
            f.newline();
            f.label("Printer");
            int mode = !hl.printer.get() ? 0 : hl.printerMode.getValue().ordinal() + 1;
            f.segmented(new String[] {"Off", "Normal", "Legit", "OP"}, mode, i -> {
                if (i == 0) hl.printer.setValue(false);
                else {
                    hl.printer.setValue(true);
                    hl.printerMode.setValue(Hologram.PrintMode.values()[i - 1]);
                }
            });
            f.toggle("Easy Place", hl.easyPlace.get(), () -> hl.easyPlace.setValue(!hl.easyPlace.get()));
            f.newline();
            f.label("Show");
            f.segmented(new String[] {"All", "Up to layer", "One layer"}, hl.layers.getValue().ordinal(),
                i -> hl.layers.setValue(Hologram.Layers.values()[i]));
            if (hl.layers.getValue() != Hologram.Layers.ALL) {
                f.stepper("layer " + hl.layer.asInt(), () -> hl.layer.setValue(Math.max(0, hl.layer.asInt() - 1)),
                    () -> hl.layer.setValue(Math.min(s.sizeY() - 1, hl.layer.asInt() + 1)));
            }
        };

        // Everything stacked when it fits with room for the materials; else tabs.
        int controls = measureCard(font, w, position) + GAP + measureCard(font, w, build) + GAP;
        int left = y + h - cy;
        if (controls + 110 <= left) {
            cy = card(g, font, x, cy, w, "Position", position, mx, my);
            cy = card(g, font, x, cy, w, "Build", build, mx, my);
            drawMaterials(g, font, hl, x, cy, w, y + h - cy, mx, my);
            return;
        }
        int shortCount = 0;
        for (Hologram.Material m : hl.materials()) if (m.toFind() > 0) shortCount++;
        String matLabel = "Materials" + (hl.missingMarks() > 0 ? "  · " + hl.missingMarks() + " to fix" : shortCount > 0 ? "  · " + shortCount + " short" : "");
        String[] labels = {"Controls", matLabel};
        int tabW = (w - 4) / 2;
        for (int i = 0; i < 2; i++) {
            int tx = x + i * (tabW + 4);
            boolean on = tab == i, hover = mx >= tx && mx < tx + tabW && my >= cy && my < cy + BTN_H + 2;
            Draw.round(g, tx, cy, tabW, BTN_H + 2, Palette.R_SM, on ? Palette.SURFACE_3 : hover ? Palette.HOVER : Palette.SURFACE);
            if (on) Draw.round(g, tx + tabW / 2 - 12, cy + BTN_H - 1, 24, 2, 1, Palette.accent);
            Draw.strCentered(g, font, labels[i], tx + tabW / 2, cy + 5, on ? Palette.TEXT_HI : Palette.TEXT_MID);
            final int which = i;
            buttons.add(new Button(tx, cy, tabW, BTN_H + 2, () -> tab = which));
        }
        cy += BTN_H + 2 + GAP;
        if (tab == 0) {
            int bottomY = y + h, shown = bottomY - cy;
            controlsScroll = Math.max(0, Math.min(controlsScroll, Math.max(0, controls - GAP - shown)));
            ctlX0 = x; ctlY0 = cy; ctlX1 = x + w; ctlY1 = bottomY;
            int clipTop = cy;
            g.enableScissor(x, clipTop, x + w, bottomY);
            int before = buttons.size();
            int ry = cy - controlsScroll;
            // The mouse only counts inside the clip, so hidden buttons do not light up or click.
            int cmy = my >= clipTop && my < bottomY ? my : -1000;
            ry = card(g, font, x, ry, w, "Position", position, mx, cmy);
            card(g, font, x, ry, w, "Build", build, mx, cmy);
            g.disableScissor();
            // Buttons scrolled out of view cannot be clicked.
            for (int i = buttons.size() - 1; i >= before; i--) {
                Button b = buttons.get(i);
                if (b.y() + b.h() <= clipTop || b.y() >= bottomY) buttons.remove(i);
            }
            if (controls - GAP > shown) {
                int trackH = shown - 8, thumbH = Math.max(12, trackH * shown / (controls - GAP));
                int thumbY = clipTop + 4 + (trackH - thumbH) * controlsScroll / Math.max(1, controls - GAP - shown);
                Draw.round(g, x + w - 3, thumbY, 2, thumbH, 1, Palette.SCROLL);
            }
        } else {
            drawMaterials(g, font, hl, x, cy, w, y + h - cy, mx, my);
        }
    }

    /** How tall a card comes out, without drawing it. */
    private int measureCard(Font font, int w, CardBody body) {
        Flow measure = new Flow(null, font, PAD, 20, w - PAD, 0, 0, false);
        body.fill(measure, false);
        return measure.bottom() + 7;
    }

    private static int stepRate(int now, int dir) {
        int[] steps = {0, 50, 100, 200, 300, 400, 600, 800, 1000, 1500, 2000, 4000};
        int i = 0;
        while (i < steps.length && steps[i] < now) i++;
        if (i < steps.length && steps[i] != now && dir < 0) i++; // between two: step to the lower one
        return steps[Math.max(0, Math.min(steps.length - 1, i + dir))];
    }

    private static int stepLayers(int now, int dir) {
        int[] steps = {0, 1, 2, 4, 8, 16, 32, 64};
        int i = 0;
        while (i < steps.length && steps[i] != now) i++;
        return steps[Math.max(0, Math.min(steps.length - 1, i + dir))];
    }

    private void drawMaterials(GuiGraphicsExtractor g, Font font, Hologram hl, int x, int y, int w, int h, int mx, int my) {
        if (h < 40) return;
        Draw.round(g, x, y, w, h, Palette.R_MD, Palette.SURFACE);
        int iy = y + 7;
        Draw.str(g, font, "MATERIALS", x + PAD, iy + 4, Palette.TEXT_LO, Draw.Face.SM);
        // Rescan, and Fix for what it found.
        int bx = x + w - PAD;
        if (!hl.rescanning()) {
            if (hl.missingMarks() > 0) {
                bx = rightButton(g, font, bx, iy, "Hide marks", Style.NORMAL, hl::hideMissing, mx, my);
                bx = rightButton(g, font, bx, iy, hl.fixing() ? "Fixing..." : "Fix " + hl.missingMarks(), Style.PRIMARY, hl::fixMarked, mx, my);
            }
            rightButton(g, font, bx, iy, "Rescan", Style.NORMAL, hl::rescan, mx, my);
        } else {
            Draw.strRight(g, font, "Rescanning " + pct(hl.rescanProgress()), bx, iy + 4, Palette.WARN);
        }
        iy += BTN_H + 6;

        // What the last rescan found.
        var found = hl.rescanResult();
        if (found != null && !hl.rescanning()) {
            boolean clean = found.missing() + found.wrong() == 0;
            int lines = clean ? 0 : Math.max(0, Math.min(Math.min(3, found.reasons().size()), (y + h - iy - 16 - 60) / LINE));
            int bh = 16 + lines * LINE;
            Draw.round(g, x + PAD, iy, w - PAD * 2, bh, Palette.R_SM, clean ? 0x3032D07A : 0x30FFB020);
            String head = clean ? "Everything loaded is right"
                : found.missing() + " missing, " + found.wrong() + " wrong" + (hl.missingMarks() > 0 ? " · outlined orange in the world" : "");
            if (found.notLoaded() > 0) head += " · " + found.notLoaded() + " not loaded";
            Draw.str(g, font, shorten(font, head, w - PAD * 4), x + PAD + 6, iy + 4, clean ? Palette.SUCCESS : Palette.WARN);
            for (int i = 0; i < lines; i++) {
                Draw.str(g, font, shorten(font, found.reasons().get(i), w - PAD * 4), x + PAD + 12, iy + 15 + i * LINE, Palette.TEXT_MID, Draw.Face.SM);
            }
            iy += bh + 4;
        }
        var hints = hl.chestHints();
        if (!hints.isEmpty()) {
            Draw.str(g, font, shorten(font, hints.size() + " chest" + (hints.size() == 1 ? "" : "s") + " you opened hold what is needed (outlined green), nearest at "
                + hints.get(0).pos().toShortString(), w - PAD * 2), x + PAD, iy, GREEN, Draw.Face.SM);
            iy += LINE;
        }

        // The table.
        int col = Math.max(36, Math.min(56, (w - PAD * 2 - 110) / 4));
        int cShort = x + w - PAD, cChest = cShort - col, cCarry = cChest - col, cNeed = cCarry - col;
        boolean narrow = col < 48;
        Draw.strRight(g, font, narrow ? "Need" : "To place", cNeed, iy, Palette.TEXT_LO, Draw.Face.SM);
        Draw.strRight(g, font, narrow ? "Have" : "Carried", cCarry, iy, Palette.TEXT_LO, Draw.Face.SM);
        Draw.strRight(g, font, narrow ? "Chests" : "In chests", cChest, iy, Palette.TEXT_LO, Draw.Face.SM);
        Draw.strRight(g, font, "Short", cShort, iy, Palette.TEXT_LO, Draw.Face.SM);
        iy += 10;
        Draw.divider(g, x, iy, w, PAD);
        iy += 3;
        var list = hl.materials();
        int rowH = 13, rows = Math.max(1, (y + h - 4 - iy) / rowH);
        if (list.size() > rows) rows = Math.max(1, (y + h - 14 - iy) / rowH);
        materialsScroll = Math.max(0, Math.min(materialsScroll, Math.max(0, list.size() - rows)));
        matX0 = x; matY0 = iy; matX1 = x + w; matY1 = y + h;
        for (int i = 0; i < rows && i + materialsScroll < list.size(); i++) {
            Hologram.Material m = list.get(i + materialsScroll);
            int ry = iy + i * rowH;
            if (i % 2 == 1) Draw.round(g, x + 4, ry - 1, w - 8, rowH, 2, 0x0AFFFFFF);
            g.pose().pushMatrix();
            g.pose().translate(x + PAD, ry);
            g.pose().scale(10 / 16f, 10 / 16f);
            g.item(new ItemStack(m.item()), 0, 0);
            g.pose().popMatrix();
            boolean done = m.stillToPlace() == 0;
            Draw.str(g, font, shorten(font, new ItemStack(m.item()).getHoverName().getString(), cNeed - col + 8 - x - PAD - 14), x + PAD + 14, ry + 1,
                done ? Palette.TEXT_LO : Palette.TEXT_HI);
            Draw.strRight(g, font, done ? "done" : String.valueOf(m.stillToPlace()), cNeed, ry + 1, done ? Palette.SUCCESS : Palette.TEXT_HI);
            Draw.strRight(g, font, m.carried() == 0 ? "–" : String.valueOf(m.carried()), cCarry, ry + 1, m.carried() == 0 ? Palette.TEXT_LO : Palette.TEXT_MID);
            Draw.strRight(g, font, m.inChests() == 0 ? "–" : String.valueOf(m.inChests()), cChest, ry + 1, m.inChests() == 0 ? Palette.TEXT_LO : GREEN);
            Draw.strRight(g, font, m.toFind() == 0 ? "–" : String.valueOf(m.toFind()), cShort, ry + 1, m.toFind() == 0 ? Palette.TEXT_LO : Palette.WARN);
        }
        if (list.size() > rows) {
            String more = (materialsScroll + rows < list.size() ? "scroll for " + (list.size() - rows - materialsScroll) + " more" : "");
            if (!more.isEmpty()) Draw.strRight(g, font, more, x + w - PAD, y + h - 10, Palette.TEXT_LO, Draw.Face.SM);
        }
    }

    // -- Cards and a flowing row of controls ----------------------------------------------------------

    private interface CardBody {
        void fill(Flow f, boolean draw);
    }

    /** A card with a small title and controls that wrap onto new rows as needed. Returns the y after it. */
    private int card(GuiGraphicsExtractor g, Font font, int x, int y, int w, String title, CardBody body, int mx, int my) {
        // Measured first, so the card behind can be drawn at its height.
        Flow measure = new Flow(g, font, x + PAD, y + 20, x + w - PAD, mx, my, false);
        body.fill(measure, false);
        int h = measure.bottom() - y + 7;
        Draw.round(g, x, y, w, h, Palette.R_MD, Palette.SURFACE);
        Draw.str(g, font, title.toUpperCase(Locale.ROOT), x + PAD, y + 7, Palette.TEXT_LO, Draw.Face.SM);
        Flow f = new Flow(g, font, x + PAD, y + 20, x + w - PAD, mx, my, true);
        body.fill(f, true);
        f.bottom(); // a last label with nothing after it
        return y + h + GAP;
    }

    /** Lays controls out left to right, wrapping at the right edge; draws them only on the second pass. */
    private final class Flow {
        private final GuiGraphicsExtractor g;
        private final Font font;
        private final int left, right, mx, my;
        private final boolean draw;
        private int x, y;
        private int rightEdge;

        Flow(GuiGraphicsExtractor g, Font font, int left, int y, int right, int mx, int my, boolean draw) {
            this.g = g;
            this.font = font;
            this.left = left;
            this.right = right;
            this.rightEdge = right;
            this.x = left;
            this.y = y;
            this.mx = mx;
            this.my = my;
            this.draw = draw;
        }

        /** A label waiting for the control it names, so the two stay on one row. */
        private String pending;

        /** Where a control this wide goes, wrapping first if it (and its label) do not fit. */
        private int place(int w) {
            int lw = pending == null ? 0 : Draw.width(font, pending) + 6;
            if (x > left && x + lw + w > rightEdge) newline();
            if (pending != null) {
                if (draw) Draw.str(g, font, pending, x, y + 4, Palette.TEXT_MID);
                x += lw;
                pending = null;
            }
            int at = x;
            x += w + 4;
            return at;
        }

        void newline() {
            if (x == left) return;
            x = left;
            y += BTN_H + 4;
            rightEdge = right;
        }

        void gap(int w) { if (x > left) x += w; }

        int bottom() {
            if (pending != null) flushLabel();
            return y + BTN_H;
        }

        /** Names the next control; on its own (nothing after it) it is plain text. */
        void label(String text) {
            if (pending != null) flushLabel();
            pending = text;
        }

        private void flushLabel() {
            String t = pending;
            pending = null;
            int w = Draw.width(font, t);
            int at = place(w);
            if (draw) Draw.str(g, font, t, at, y + 4, Palette.TEXT_MID);
        }

        void button(String label, Style style, Runnable action) {
            int w = Draw.width(font, label) + 14;
            int at = place(w);
            if (draw) drawButton(g, font, at, y, w, label, style, action, mx, my);
        }

        /** A button at the right end of the row; later controls stop short of it. */
        void right(String label, Style style, Runnable action) {
            int w = Draw.width(font, label) + 14;
            if (x + w > rightEdge) newline();
            rightEdge -= w + 4;
            if (draw) drawButton(g, font, right - w, y, w, label, style, action, mx, my);
        }

        void toggle(String label, boolean on, Runnable flip) {
            int w = Draw.width(font, label) + 26;
            int at = place(w);
            if (!draw) return;
            drawButton(g, font, at, y, w, "", on ? Style.ON : Style.NORMAL, () -> { flip.run(); InkyClient.CONFIG.markDirty(); }, mx, my);
            Draw.round(g, at + 6, y + 5, 10, 6, 3, on ? Palette.SUCCESS : Palette.TRACK);
            Draw.dot(g, on ? at + 11 : at + 6, y + 5, 6, Palette.TEXT_HI);
            Draw.str(g, font, label, at + 20, y + 4, Palette.TEXT_HI);
        }

        /** Buttons joined into one control; the chosen one lit. {@code chosen} -1 for plain buttons. */
        void segmented(String[] labels, int chosen, IntConsumer pick) {
            int[] ws = new int[labels.length];
            int total = 0;
            for (int i = 0; i < labels.length; i++) { ws[i] = Draw.width(font, labels[i]) + 12; total += ws[i]; }
            int at = place(total);
            if (!draw) return;
            Draw.round(g, at, y, total, BTN_H, Palette.R_SM, Palette.SURFACE_3);
            int sx = at;
            for (int i = 0; i < labels.length; i++) {
                boolean hover = mx >= sx && mx < sx + ws[i] && my >= y && my < y + BTN_H;
                if (i == chosen) Draw.round(g, sx + 1, y + 1, ws[i] - 2, BTN_H - 2, Palette.R_SM - 1, Palette.accent);
                else if (hover) Draw.round(g, sx + 1, y + 1, ws[i] - 2, BTN_H - 2, Palette.R_SM - 1, Palette.HOVER);
                if (i > 0 && i != chosen && i - 1 != chosen) Draw.fill(g, sx, y + 4, sx + 1, y + BTN_H - 4, Palette.BORDER_HI);
                Draw.strCentered(g, font, labels[i], sx + ws[i] / 2, y + 4, i == chosen || hover ? Palette.TEXT_HI : Palette.TEXT_MID);
                final int index = i;
                buttons.add(new Button(sx, y, ws[i], BTN_H, () -> { pick.accept(index); InkyClient.CONFIG.markDirty(); }));
                sx += ws[i];
            }
        }

        /** − value + */
        void stepper(String value, Runnable down, Runnable up) {
            int vw = Math.max(Draw.width(font, value) + 10, 34);
            int total = 16 + vw + 16;
            int at = place(total);
            if (!draw) return;
            Draw.round(g, at, y, total, BTN_H, Palette.R_SM, Palette.SURFACE_3);
            boolean hd = mx >= at && mx < at + 16 && my >= y && my < y + BTN_H;
            boolean hu = mx >= at + 16 + vw && mx < at + total && my >= y && my < y + BTN_H;
            if (hd) Draw.round(g, at + 1, y + 1, 14, BTN_H - 2, Palette.R_SM - 1, Palette.HOVER);
            if (hu) Draw.round(g, at + 16 + vw + 1, y + 1, 14, BTN_H - 2, Palette.R_SM - 1, Palette.HOVER);
            Draw.strCentered(g, font, "−", at + 8, y + 4, Palette.TEXT_HI);
            Draw.strCentered(g, font, value, at + 16 + vw / 2, y + 4, Palette.TEXT_HI);
            Draw.strCentered(g, font, "+", at + 16 + vw + 8, y + 4, Palette.TEXT_HI);
            buttons.add(new Button(at, y, 16, BTN_H, () -> { down.run(); InkyClient.CONFIG.markDirty(); }));
            buttons.add(new Button(at + 16 + vw, y, 16, BTN_H, () -> { up.run(); InkyClient.CONFIG.markDirty(); }));
        }
    }

    private void drawButton(GuiGraphicsExtractor g, Font font, int x, int y, int w, String label, Style style, Runnable action, int mx, int my) {
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + BTN_H;
        int fill = switch (style) {
            case PRIMARY -> hover ? lighten(Palette.accent) : Palette.accent;
            case DANGER -> hover ? 0xFFB84444 : 0xFF6E2A2E;
            case ON -> hover ? 0xFF2F5A45 : 0xFF244536;
            default -> hover ? Palette.HOVER : Palette.SURFACE_3;
        };
        Draw.round(g, x, y, w, BTN_H, Palette.R_SM, fill);
        if (!label.isEmpty()) Draw.strCentered(g, font, label, x + w / 2, y + 4, Palette.TEXT_HI);
        buttons.add(new Button(x, y, w, BTN_H, action));
    }

    private void wide(GuiGraphicsExtractor g, Font font, int x, int y, int w, String label, Style style, Runnable action, int mx, int my) {
        drawButton(g, font, x, y, w, label, style, action, mx, my);
    }

    /** A button ending at {@code rightX}; returns where the next one to its left ends. */
    private int rightButton(GuiGraphicsExtractor g, Font font, int rightX, int y, String label, Style style, Runnable action, int mx, int my) {
        int w = Draw.width(font, label) + 14;
        drawButton(g, font, rightX - w, y, w, label, style, action, mx, my);
        return rightX - w - 4;
    }

    private static int lighten(int argb) {
        int r = Math.min(255, ((argb >> 16) & 0xFF) + 28), gr = Math.min(255, ((argb >> 8) & 0xFF) + 28), b = Math.min(255, (argb & 0xFF) + 28);
        return (argb & 0xFF000000) | (r << 16) | (gr << 8) | b;
    }

    private static String pct(double v) {
        return Math.round(Math.max(0, Math.min(1, v)) * 100) + "%";
    }

    /** Cut to fit, with an ellipsis. */
    private static String shorten(Font font, String s, int w) {
        if (Draw.width(font, s) <= w) return s;
        while (s.length() > 1 && Draw.width(font, s + "…") > w) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    private static String turnName(Placement p) {
        return switch (p.rotation()) {
            case CLOCKWISE_90 -> "turned 90°";
            case CLOCKWISE_180 -> "turned 180°";
            case COUNTERCLOCKWISE_90 -> "turned 270°";
            default -> "not turned";
        };
    }

    /** For the self-test: which tab is open when the screen is small. */
    public void debugTab(int t) { tab = t; }

    /** For the self-test: show the preview of a file as if the mouse were on it. */
    public void debugHover(Path file) {
        debugHover = file;
    }

    // -- Actions ------------------------------------------------------------------------------------

    private void place(Path file) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || hologram() == null) return;
        String error = hologram().load(file, mc.player.blockPosition());
        status = error == null ? null : "Could not read " + file.getFileName() + ": " + error;
        materialsScroll = 0;
    }

    private void browse() {
        Minecraft.getInstance().gui.setScreen(new SchematicBrowserScreen(this));
    }

    // -- Input --------------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) {
            for (Button b : List.copyOf(buttons)) {
                if (b.contains(event.x(), event.y())) {
                    b.action().run();
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        int step = (int) Math.signum(scrollY);
        if (x >= matX0 && x < matX1 && y >= matY0 && y < matY1) materialsScroll -= step * 2;
        else if (tab == 0 && x >= ctlX0 && x < ctlX1 && y >= ctlY0 && y < ctlY1) controlsScroll -= step * 16;
        else scroll -= step * 2;
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        // Ctrl+Z undoes the last paste and Ctrl+Y (or Ctrl+Shift+Z) redoes it, as in an editor.
        boolean ctrl = (event.modifiers() & org.lwjgl.glfw.GLFW.GLFW_MOD_CONTROL) != 0;
        boolean shift = (event.modifiers() & org.lwjgl.glfw.GLFW.GLFW_MOD_SHIFT) != 0;
        if (ctrl && hologram() != null && (event.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_Y || event.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_Z && shift)) {
            hologram().redo();
            return true;
        }
        if (ctrl && hologram() != null && event.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_Z) {
            hologram().undo();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
