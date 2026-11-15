package dev.inky.client.ui;

import dev.inky.client.module.modules.render.Hologram;
import dev.inky.client.schematic.WorldSaver;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Save from world: pick two corners and save everything between them as a schematic. It copies the
 * blocks your game already has, so it needs no operator permission on any server.
 *
 * <p>A corner goes on the block you were looking at when you opened this, or where you stand. The
 * box shows in the world in yellow. {@code .schem pos1}, {@code pos2} and {@code save} do the same
 * from chat.
 */
public class SchematicSaveScreen extends Screen {

    private static final int PAD = 12;
    private static String lastName = "";

    private final Screen parent;
    private final BlockPos aimed;
    private EditBox nameBox;
    private String status;
    private final List<Button> buttons = new ArrayList<>();

    private record Button(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    public SchematicSaveScreen(Screen parent) {
        super(Component.literal("Save from world"));
        this.parent = parent;
        this.aimed = WorldSaver.aimedOrFeet();
    }

    @Override
    protected void init() {
        Font font = Minecraft.getInstance().font;
        nameBox = new EditBox(font, PAD + 40, PAD + 140, 200, 16, Component.literal("Name"));
        nameBox.setMaxLength(60);
        nameBox.setValue(lastName);
        nameBox.setHint(Component.literal("a name, or leave empty for the date"));
        addRenderableWidget(nameBox);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float a) {
        super.extractRenderState(g, mx, my, a);
        Font font = Minecraft.getInstance().font;
        Minecraft mc = Minecraft.getInstance();
        buttons.clear();
        int x = PAD, y = PAD;
        Draw.str(g, font, "Save from world", x, y, Palette.TEXT_HI);
        Draw.str(g, font, "Copies the blocks your game has loaded. Works on any server, no OP needed.", x, y + 12, Palette.TEXT_LO);

        y += 32;
        String here = aimed == null ? "?" : aimed.toShortString();
        corner(g, font, 1, WorldSaver.corner1(), x, y, mx, my, here);
        corner(g, font, 2, WorldSaver.corner2(), x, y + 22, mx, my, here);

        int row = y + 46;
        int bx = x;
        Hologram h = Hologram.INSTANCE;
        if (h != null && h.placement() != null) {
            bx = button(g, font, bx, row, "Use the hologram's box", () -> { WorldSaver.select(h.placement()); h.showSelection(); }, mx, my);
        }
        bx = button(g, font, bx, row, "Clear corners", () -> {
            WorldSaver.clearSelection();
            var tool = dev.inky.client.module.modules.render.CornerTool.INSTANCE;
            if (tool != null) tool.reset();
        }, mx, my);
        button(g, font, bx, row, "Corner Tool (G): ghost blocks, works in Freecam", () -> {
            var tool = dev.inky.client.module.modules.render.CornerTool.INSTANCE;
            if (tool != null && !tool.isEnabled()) tool.enable();
            Minecraft.getInstance().gui.setScreen(null);
        }, mx, my);

        int info = row + 24;
        if (WorldSaver.hasSelection()) {
            long volume = WorldSaver.volume();
            Draw.str(g, font, "Box " + WorldSaver.sizeText() + " · " + volume + " blocks · from " + WorldSaver.min().toShortString()
                + " to " + WorldSaver.max().toShortString(), x, info, Palette.TEXT_MID);
            int missing = WorldSaver.unloadedChunks();
            if (volume > WorldSaver.MAX_VOLUME) {
                Draw.str(g, font, "Too big: the most is " + WorldSaver.MAX_VOLUME + " blocks", x, info + 12, Palette.WARN);
            } else if (missing > 0) {
                Draw.str(g, font, missing + " chunk" + (missing == 1 ? " is" : "s are") + " not loaded: go closer, or they would save as air", x, info + 12, Palette.WARN);
            }
        } else {
            Draw.str(g, font, "Look at a block, open this menu, and set a corner. Then the other corner.", x, info, Palette.TEXT_LO);
        }

        Draw.str(g, font, "Name", x, PAD + 144, Palette.TEXT_MID);
        int sy = PAD + 166;
        if (WorldSaver.saving()) {
            Draw.str(g, font, "Saving... " + Math.round(WorldSaver.progress() * 100) + "%", x, sy + 4, Palette.SUCCESS);
        } else {
            bx = button(g, font, x, sy, "Save", this::save, mx, my);
            button(g, font, bx, sy, "Back", this::onClose, mx, my);
        }
        var saved = WorldSaver.lastSaved();
        if (saved != null && !WorldSaver.saving()) {
            Draw.str(g, font, "Saved: schematics/saved/" + saved.getFileName(), x, sy + 24, Palette.SUCCESS);
            button(g, font, x, sy + 36, "Place it as a hologram here", () -> {
                if (h != null && mc.player != null) status = h.load(saved, mc.player.blockPosition());
            }, mx, my);
        }
        if (status != null) Draw.str(g, font, status, x, sy + 60, Palette.WARN);
    }

    private void corner(GuiGraphicsExtractor g, Font font, int which, BlockPos at, int x, int y, int mx, int my, String here) {
        Draw.str(g, font, "Corner " + which + ": " + (at == null ? "not set" : at.toShortString()), x, y + 4, which == 1 ? 0xFFFF7070 : 0xFF70A0FF);
        int bx = x + 130;
        bx = button(g, font, bx, y, "Looked-at block (" + here + ")", () -> set(which, aimed), mx, my);
        button(g, font, bx, y, "Where I stand", () -> set(which, Minecraft.getInstance().player.blockPosition()), mx, my);
    }

    private void set(int which, BlockPos pos) {
        WorldSaver.setCorner(which, pos);
        if (Hologram.INSTANCE != null) Hologram.INSTANCE.showSelection();
    }

    private void save() {
        lastName = nameBox.getValue();
        String error = WorldSaver.save(lastName);
        status = error == null ? null : "Cannot save: " + error;
    }

    private int button(GuiGraphicsExtractor g, Font font, int x, int y, String label, Runnable action, int mx, int my) {
        int w = Draw.width(font, label) + 12, h = 16;
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + h;
        Draw.round(g, x, y, w, h, 4, hover ? 0xFF3A6FD8 : 0xFF2A2F3A);
        Draw.str(g, font, label, x + 6, y + 4, Palette.TEXT_HI);
        buttons.add(new Button(x, y, w, h, action));
        return x + w + 4;
    }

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
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER && nameBox.isFocused()) {
            save();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        lastName = nameBox.getValue();
        Minecraft.getInstance().gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
