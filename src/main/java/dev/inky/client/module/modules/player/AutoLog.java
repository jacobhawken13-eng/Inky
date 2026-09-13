package dev.inky.client.module.modules.player;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

public class AutoLog extends Module {

    public final NumberSetting<Float> healthThreshold = register(
        new NumberSetting<>("Health", "Disconnect when HP drops below this", 6.0f, 1.0, 20.0)
    );
    public final BooleanSetting onlyMultiplayer = register(
        new BooleanSetting("Multiplayer Only", "Never trigger in singleplayer", true)
    );

    public AutoLog() {
        super("AutoLog", "Disconnects automatically to protect your character", Category.PLAYER);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.getConnection() == null) return;
        if (onlyMultiplayer.get() && mc.hasSingleplayerServer()) return;
        if (mc.player.getHealth() > healthThreshold.asFloat()) return;

        disconnect("AutoLog triggered at " + (int) mc.player.getHealth() + " HP");
    }

    private void disconnect(String reason) {
        // Dropping the connection is what protects the character; returning to the title screen
        // avoids constructing a disconnect screen whose signature moves between versions.
        if (mc.getConnection() != null) {
            mc.getConnection().getConnection().disconnect(Component.literal(reason));
        }
        mc.gui.setScreen(new TitleScreen());
        disable();
    }
}
