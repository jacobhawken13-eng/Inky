package dev.inky.client.module.modules.hud;

import dev.inky.client.module.HudModule;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;

public class PingHud extends HudModule {

    private double tps = 20.0;
    private long   lastSample;
    private long   lastWorldTime;

    public PingHud() {
        super("Ping and TPS", "Latency and an estimated server TPS", Anchor.TOP_LEFT, 4, 132);
    }

    @Override public int height() { return 22; }

    @Override
    public void renderHud(GuiGraphicsExtractor g, Font font) {
        if (mc.player == null) return;

        int ping = 0;
        if (mc.getConnection() != null) {
            PlayerInfo e = mc.getConnection().getPlayerInfo(mc.player.getUUID());
            if (e != null) ping = e.getLatency();
        }

        updateTps();
        int yy = line(g, font, y(), "Ping &f" + ping + "ms", Palette.accent);
        line(g, font, yy, "TPS &f" + String.format("%.1f", tps), Palette.accent);
    }

    /** Rough TPS estimate: how many server ticks elapse per real second. */
    private void updateTps() {
        if (mc.level == null) return;
        long now = System.currentTimeMillis();
        long worldTime = mc.level.getGameTime();
        if (lastSample == 0) { lastSample = now; lastWorldTime = worldTime; return; }
        long elapsed = now - lastSample;
        if (elapsed >= 1000) {
            double measured = (worldTime - lastWorldTime) * 1000.0 / elapsed;
            tps = Math.max(0, Math.min(20.0, measured));
            lastSample = now;
            lastWorldTime = worldTime;
        }
    }

    @Override
    public void onWorldChanged() { lastSample = 0; tps = 20.0; }
}
