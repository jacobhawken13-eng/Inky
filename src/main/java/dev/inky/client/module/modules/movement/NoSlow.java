package dev.inky.client.module.modules.movement;

import com.mojang.blaze3d.platform.InputConstants;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.mixin.KeyMappingAccessor;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;

/**
 * Removes slowdowns. Each switch maps to one place in the game's movement code:
 * <ul>
 *   <li>Using items: the item's use speed multiplier, and the rule that you cannot sprint while
 *       using an item.</li>
 *   <li>Sneaking: the sneaking speed multiplier.</li>
 *   <li>Soul sand and honey: the block speed factor and honey's halved jump.</li>
 *   <li>Cobwebs, berry bushes and powder snow: getting stuck in a block.</li>
 *   <li>Slime blocks: the slowdown when walking on them.</li>
 *   <li>Hunger: the rule that you cannot sprint with 3 hunger bars or less.</li>
 * </ul>
 * Move In Menus (Meteor's GUIMove, Wurst's InvWalk) keeps the movement keys working while an
 * inventory is open. The game releases every key when a menu opens and ignores presses while it is
 * open, so the keys are read straight from the keyboard each tick instead. Menus you type in are
 * always skipped.
 */
public class NoSlow extends Module {

    public static NoSlow INSTANCE;

    public enum Menus { INVENTORIES, ALL }

    public final BooleanSetting items = register(new BooleanSetting("Using Items",
        "Eating, drinking, blocking with a shield and drawing a bow, and you can sprint while doing it", true));
    public final BooleanSetting sneaking = register(new BooleanSetting("Sneaking",
        "Walk at full speed while sneaking", false));
    public final BooleanSetting soulSand = register(new BooleanSetting("Soul Sand And Honey",
        "Full speed and full jumps on soul sand and honey blocks", true));
    public final BooleanSetting webs = register(new BooleanSetting("Cobwebs And Bushes",
        "Cobwebs, sweet berry bushes and powder snow do not slow you", true));
    public final BooleanSetting slime = register(new BooleanSetting("Slime Blocks",
        "Walking on slime blocks does not slow you", true));
    public final BooleanSetting hunger = register(new BooleanSetting("Sprint When Hungry",
        "Sprint even with 3 hunger bars or less", false));
    public final BooleanSetting menuMove = register(new BooleanSetting("Move In Menus",
        "Walk, jump and sprint while an inventory is open", false));
    public final EnumSetting<Menus> menus = register(new EnumSetting<>("Menus",
        "Only inventories and containers, or every menu (never ones you type in)", Menus.INVENTORIES));
    public final BooleanSetting menuSneak = register(new BooleanSetting("Sneak In Menus",
        "Also pass the sneak key through (it is also used for shift-clicking)", false));

    public NoSlow() {
        super("NoSlow", "Removes slowdowns from items, sneaking and slowing blocks", Category.MOVEMENT);
        INSTANCE = this;
        menus.visibleWhen(menuMove::get);
        menuSneak.visibleWhen(menuMove::get);
    }

    public boolean noItemSlow()   { return isEnabled() && items.get(); }
    public boolean noSneakSlow()  { return isEnabled() && sneaking.get(); }
    public boolean noBlockSlow()  { return isEnabled() && soulSand.get(); }
    public boolean noStuck()      { return isEnabled() && webs.get(); }
    public boolean noSlimeSlow()  { return isEnabled() && slime.get(); }
    public boolean sprintHungry() { return isEnabled() && hunger.get(); }

    public void onEvent(TickEvent event) {
        if (!menuMove.get() || mc.player == null) return;
        Screen screen = mc.gui.screen();
        if (screen == null || !allowed(screen)) return;
        var o = mc.options;
        poll(o.keyUp);
        poll(o.keyDown);
        poll(o.keyLeft);
        poll(o.keyRight);
        poll(o.keyJump);
        poll(o.keySprint);
        if (menuSneak.get()) poll(o.keyShift);
    }

    private boolean allowed(Screen screen) {
        if (screen instanceof ChatScreen || screen instanceof AbstractSignEditScreen || screen instanceof BookEditScreen) return false;
        if (screen.getFocused() instanceof EditBox) return false; // anvil names, creative search, text fields
        return menus.getValue() == Menus.ALL || screen instanceof AbstractContainerScreen<?>;
    }

    private void poll(KeyMapping mapping) {
        InputConstants.Key key = ((KeyMappingAccessor) mapping).inky$getKey();
        if (key.getType() != InputConstants.Type.KEYSYM || key.getValue() < 0) return;
        mapping.setDown(InputConstants.isKeyDown(mc.getWindow(), key.getValue()));
    }
}
