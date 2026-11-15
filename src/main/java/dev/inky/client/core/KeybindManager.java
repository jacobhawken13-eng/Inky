package dev.inky.client.core;

import com.mojang.blaze3d.platform.InputConstants;
import dev.inky.client.InkyClient;
import dev.inky.client.module.Module;
import dev.inky.client.ui.ClickGuiScreen;
import dev.inky.client.ui.HudEditorScreen;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.Set;

/**
 * Drives module hotkeys. Each module carries its own GLFW key, bindable in the ClickGUI; raw key
 * state is polled each tick with edge detection so a press toggles the module. The only
 * Fabric-registered mappings are the two screen openers, so they appear in vanilla Controls.
 */
public class KeybindManager {

    private final Set<Integer> heldLastTick = new HashSet<>();
    private KeyMapping guiKey;
    private KeyMapping hudKey;
    private KeyMapping waypointKey;
    private KeyMapping clipUpKey;
    private KeyMapping clipDownKey;
    private KeyMapping rewindKey;
    private KeyMapping mapKey;
    private KeyMapping schematicKey;
    private KeyMapping cornerToolKey;

    public void init() {
        guiKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.inky-client.clickgui", GLFW.GLFW_KEY_RIGHT_SHIFT, KeyMapping.Category.MISC));
        hudKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.inky-client.hudeditor", GLFW.GLFW_KEY_RIGHT_BRACKET, KeyMapping.Category.MISC));
        waypointKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.inky-client.addwaypoint", GLFW.GLFW_KEY_N, KeyMapping.Category.MISC));
        clipUpKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.inky-client.clipup", GLFW.GLFW_KEY_PAGE_UP, KeyMapping.Category.MISC));
        clipDownKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.inky-client.clipdown", GLFW.GLFW_KEY_PAGE_DOWN, KeyMapping.Category.MISC));
        rewindKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.inky-client.rewind", GLFW.GLFW_KEY_UNKNOWN, KeyMapping.Category.MISC));
        mapKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.inky-client.worldmap", GLFW.GLFW_KEY_M, KeyMapping.Category.MISC));
        schematicKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.inky-client.schematics", GLFW.GLFW_KEY_B, KeyMapping.Category.MISC));
        cornerToolKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.inky-client.cornertool", GLFW.GLFW_KEY_G, KeyMapping.Category.MISC));
    }

    /** Called once per client tick. */
    public void tick(Minecraft client) {
        while (cornerToolKey.consumeClick()) {
            var tool = dev.inky.client.module.modules.render.CornerTool.INSTANCE;
            if (client.gui.screen() != null || tool == null) continue;
            tool.toggle();
            InkyClient.NOTIFICATIONS.push(tool.isEnabled() ? "Corner Tool on: right click places a ghost block, left click sets a corner" : "Corner Tool off", tool.isEnabled());
        }
        while (guiKey.consumeClick()) {
            if (client.gui.screen() == null) client.gui.setScreen(ClickGuiScreen.create());
        }
        while (clipUpKey.consumeClick()) {
            if (client.gui.screen() == null) dev.inky.client.module.modules.movement.Phase.INSTANCE.clipUp();
        }
        while (clipDownKey.consumeClick()) {
            if (client.gui.screen() == null) dev.inky.client.module.modules.movement.Phase.INSTANCE.clipDown();
        }
        while (rewindKey.consumeClick()) {
            var rewind = dev.inky.client.module.modules.movement.Rewind.INSTANCE;
            if (client.gui.screen() != null || rewind == null) continue;
            if (!rewind.isEnabled()) InkyClient.NOTIFICATIONS.push("Turn on Rewind first, so it can record your path", false);
            else rewind.rewind();
        }
        while (waypointKey.consumeClick()) {
            if (client.gui.screen() != null) continue;
            var wp = dev.inky.client.core.WaypointManager.INSTANCE.addHere();
            if (wp != null) InkyClient.NOTIFICATIONS.push(wp.name() + " saved", true);
        }
        while (mapKey.consumeClick()) {
            if (client.gui.screen() == null && client.player != null) client.gui.setScreen(new dev.inky.client.ui.MapScreen());
        }
        while (schematicKey.consumeClick()) {
            if (client.gui.screen() == null && client.player != null) client.gui.setScreen(new dev.inky.client.ui.SchematicScreen());
        }
        while (hudKey.consumeClick()) {
            if (client.gui.screen() == null) client.gui.setScreen(new HudEditorScreen());
        }

        boolean canToggle = client.gui.screen() == null; // do not fire while a screen has focus

        // Snapshot every bound key once, so modules sharing a key agree on its state.
        Set<Integer> nowHeld = new HashSet<>();
        for (Module module : InkyClient.MODULE_MANAGER.getModules()) {
            int key = module.getKey();
            if (key != GLFW.GLFW_KEY_UNKNOWN
                    && InputConstants.isKeyDown(client.getWindow(), key)) nowHeld.add(key);
        }

        for (Module module : InkyClient.MODULE_MANAGER.getModules()) {
            int key = module.getKey();
            if (key == GLFW.GLFW_KEY_UNKNOWN) continue;

            boolean down    = nowHeld.contains(key);
            boolean wasDown = heldLastTick.contains(key);

            if (module.isHoldMode()) {
                // Momentary: the module mirrors the key. Releasing always disables, even with a
                // screen open, so it can never get stuck on by opening the GUI mid-hold.
                if (down && !module.isEnabled() && canToggle) {
                    module.enable();
                    InkyClient.NOTIFICATIONS.push(module.getName() + " enabled", true);
                } else if (!down && module.isEnabled()) {
                    module.disable();
                    InkyClient.NOTIFICATIONS.push(module.getName() + " disabled", false);
                }
            } else if (down && !wasDown && canToggle) {
                module.toggle();
                InkyClient.CONFIG.markDirty();
                InkyClient.NOTIFICATIONS.push(
                        module.getName() + (module.isEnabled() ? " enabled" : " disabled"),
                        module.isEnabled());
            }
        }
        heldLastTick.clear();
        heldLastTick.addAll(nowHeld);
    }
}
