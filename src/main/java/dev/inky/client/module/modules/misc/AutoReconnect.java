package dev.inky.client.module.modules.misc;

import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.gui.screens.ConnectScreen;

/** Rejoins the last server automatically after a disconnect, following a short countdown. */
public class AutoReconnect extends Module {

    public final NumberSetting<Integer> delay = register(
        new NumberSetting<>("Delay", "Seconds to wait before rejoining", 5, 0, 60)
    );

    private ServerData lastServer;
    private long disconnectedAt;

    public AutoReconnect() {
        super("AutoReconnect", "Rejoins the last server after a disconnect", Category.MISC);
    }

    public void setLastServer(ServerData server) {
        if (server != null) lastServer = server;
    }

    /** Seconds left until the next attempt, or -1 when not counting down. */
    public int remainingSeconds() {
        if (!isEnabled() || disconnectedAt == 0) return -1;
        long left = delay.asInt() * 1000L - (System.currentTimeMillis() - disconnectedAt);
        return (int) Math.max(0, Math.ceil(left / 1000.0));
    }

    public void onEvent(TickEvent event) {
        if (mc.getCurrentServer() != null) lastServer = mc.getCurrentServer();
        if (mc.level != null) { disconnectedAt = 0; return; }

        if (!(mc.gui.screen() instanceof DisconnectedScreen) || lastServer == null) {
            disconnectedAt = 0;
            return;
        }

        long now = System.currentTimeMillis();
        if (disconnectedAt == 0) { disconnectedAt = now; return; }
        if (now - disconnectedAt < delay.asInt() * 1000L) return;

        disconnectedAt = 0;
        ServerData info = lastServer;
        ConnectScreen.startConnecting(mc.gui.screen(), mc, ServerAddress.parseString(info.ip), info, false, null);
    }
}
