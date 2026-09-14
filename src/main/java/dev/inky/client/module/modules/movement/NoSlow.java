package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

/**
 * Removes slowdowns. Each switch maps to one vanilla hook: the item-use and sneaking multipliers on
 * the local player, the block speed factor (soul sand, honey), and getting stuck in a block
 * (cobwebs, sweet berry bushes, powder snow).
 */
public class NoSlow extends Module {

    public static NoSlow INSTANCE;

    public final BooleanSetting items = register(new BooleanSetting("Using Items",
        "Eating, drinking, blocking with a shield and drawing a bow", true));
    public final BooleanSetting sneaking = register(new BooleanSetting("Sneaking",
        "Walk at full speed while sneaking", false));
    public final BooleanSetting soulSand = register(new BooleanSetting("Soul Sand And Honey",
        "Full speed on soul sand and honey blocks", true));
    public final BooleanSetting webs = register(new BooleanSetting("Cobwebs And Bushes",
        "Cobwebs, sweet berry bushes and powder snow do not slow you", true));

    public NoSlow() {
        super("NoSlow", "Removes slowdowns from items, sneaking and slowing blocks", Category.MOVEMENT);
        INSTANCE = this;
    }

    public boolean noItemSlow()  { return isEnabled() && items.get(); }
    public boolean noSneakSlow() { return isEnabled() && sneaking.get(); }
    public boolean noBlockSlow() { return isEnabled() && soulSand.get(); }
    public boolean noStuck()     { return isEnabled() && webs.get(); }
}
