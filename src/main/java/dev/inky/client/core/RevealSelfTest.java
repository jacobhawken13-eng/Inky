package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.Reveal;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Development aid, off unless launched with {@code -Dinky.testReveal=true}. Turns on Reveal and the
 * Hidden Players HUD, then every two seconds logs what Reveal knows, while a script on the server
 * makes another player invisible, a spectator and vanished, and changes blocks with nobody there.
 * Screenshots the first invisible player and the first ghost marker. Logs with {@code [revtest]}
 * and closes the game after {@code inky.testRevealTicks} ticks (default 4000).
 */
public final class RevealSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testReveal");
    private static final int LENGTH = Integer.getInteger("inky.testRevealTicks", 4000);
    private static int ticks;
    private static boolean shotInvisible, shotGhost;
    private static int invisibleSince = -1, ghostSince = -1;
    private static String last = "";

    private RevealSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        ticks++;
        Reveal reveal = Reveal.INSTANCE;
        if (ticks == 20) {
            reveal.enable();
            var root = mc.getConnection().getCommands().getRoot();
            List<String> have = new ArrayList<>();
            for (String c : List.of("msg", "tell", "w", "whisper", "tpa", "tpahere", "pay", "seen", "whois", "ignore")) {
                if (root.getChild(c) != null) have.add(c);
            }
            InkyClient.LOG.info("[revtest] name commands this player has: {}", have);
        }
        if (ticks < 20) return;

        List<String> others = new ArrayList<>();
        boolean anyInvisible = false;
        for (Player p : mc.level.players()) {
            if (p == mc.player) continue;
            others.add(p.getName().getString() + (p.isInvisible() ? "(invisible, see-through " + reveal.seeThrough(p) + ")" : ""));
            if (p.isInvisible()) anyInvisible = true;
        }
        List<String> suspects = new ArrayList<>();
        for (Reveal.Suspect s : reveal.suspects()) suspects.add(s.name() + " score " + s.score() + (s.score() >= Reveal.SHOW_SCORE ? " shown " : " hidden ") + s.clues());
        String state = "entities " + others + "; spectating " + reveal.spectators() + "; suspects " + suspects
            + "; hud " + InkyClient.MODULE_MANAGER.getByName("Hidden Players").isEnabled() + "; list " + reveal.listNote() + "; ghosts " + reveal.ghostCount() + "; last ping " + reveal.lastPing() + "; network " + reveal.onNetwork() + " " + reveal.networkNote();
        if (!state.equals(last) || ticks % 400 == 0) {
            InkyClient.LOG.info("[revtest] t{} {}", ticks, state);
            last = state;
        }

        if (anyInvisible && invisibleSince < 0) invisibleSince = ticks;
        if (!shotInvisible && invisibleSince >= 0 && ticks - invisibleSince == 30) {
            shotInvisible = true;
            grab(mc, "invisible player");
        }
        if (ghostSince < 0 && reveal.ghostCount() > 0) ghostSince = ticks;
        if (!shotGhost && ghostSince >= 0 && ticks - ghostSince == 110) {
            shotGhost = true;
            grab(mc, "ghost marker");
        }
        if (ticks == LENGTH) {
            InkyClient.LOG.info("[revtest] done");
            mc.stop();
        }
    }

    private static void grab(Minecraft mc, String label) {
        Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
            msg -> InkyClient.LOG.info("[revtest] {}: {}", label, msg.getString()));
    }
}
