package dev.inky.client.module.modules.misc;

import dev.inky.client.InkyClient;
import dev.inky.client.core.FriendManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Tells you when another player comes near, so an AFK farm session is not a surprise when you
 * come back. Friends are ignored by default, and each player only alerts again after the repeat
 * delay, so somebody standing next to you does not make noise forever.
 */
public class PlayerAlert extends Module {

    public static PlayerAlert INSTANCE;

    public final NumberSetting<Integer> radius = register(new NumberSetting<>("Radius",
        "Alert when a player is this close, in blocks", 64, 8, 256));
    public final BooleanSetting ignoreFriends = register(new BooleanSetting("Ignore Friends",
        "Say nothing about people on your friends list", true));
    public final BooleanSetting sound = register(new BooleanSetting("Sound",
        "Play a note so you hear it while tabbed out", true));
    public final BooleanSetting notification = register(new BooleanSetting("Notification",
        "Show the client notification", true));
    public final BooleanSetting chat = register(new BooleanSetting("Chat Message",
        "Also print it in your chat (only you see it)", false));
    public final NumberSetting<Integer> repeat = register(new NumberSetting<>("Repeat After",
        "Seconds before the same player can alert again", 30, 5, 600));

    /** Player name to when it last alerted. */
    private final Map<String, Long> alerted = new HashMap<>();
    private int nearby;

    public PlayerAlert() {
        super("PlayerAlert", "Warns you when another player comes within range", Category.MISC);
        INSTANCE = this;
    }

    @Override
    protected void onEnable() {
        alerted.clear();
        nearby = 0;
    }

    @Override
    public void onWorldChanged() {
        alerted.clear();
        nearby = 0;
    }

    @Override
    public String getInfo() {
        return nearby == 0 ? null : String.valueOf(nearby);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        long now = System.currentTimeMillis();
        int count = 0;

        for (Player other : mc.level.players()) {
            if (other == mc.player || !other.isAlive()) continue;
            if (ignoreFriends.get() && FriendManager.INSTANCE.isFriend(other)) continue;
            double distance = mc.player.distanceTo(other);
            if (distance > radius.asInt()) continue;
            count++;

            String name = other.getName().getString();
            Long last = alerted.get(name.toLowerCase(Locale.ROOT));
            if (last != null && now - last < repeat.asInt() * 1000L) continue;
            alerted.put(name.toLowerCase(Locale.ROOT), now);
            alert(name, (int) Math.round(distance));
        }
        nearby = count;

        // Forget people who have been gone longer than the repeat delay, so a return alerts again.
        alerted.values().removeIf(time -> now - time > repeat.asInt() * 1000L * 2);
    }

    private void alert(String name, int distance) {
        String message = name + " is " + distance + "m away";
        if (notification.get()) InkyClient.NOTIFICATIONS.push(message, false);
        if (chat.get() && mc.player != null) {
            mc.player.sendSystemMessage(Component.literal("§3[Inky] §r§c" + message));
        }
        if (sound.get() && mc.player != null && mc.level != null) {
            mc.level.playLocalSound(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 1.0F, 1.6F, false);
        }
        InkyClient.LOG.info("[PlayerAlert] {}", message);
    }
}
