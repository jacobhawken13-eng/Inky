package dev.inky.client.module.modules.player;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.event.events.AttackEntityEvent;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;

/**
 * Movement costs no hunger.
 *
 * <p>Measured on a 26.2 server, movement exhaustion comes from exactly two things the server
 * believes about you ({@code ServerPlayer.checkMovementStatistics} and {@code jumpFromGround}):
 * <ul>
 *   <li><b>Sprinting.</b> 0.1 per block, charged only while the server thinks you are sprinting.
 *       Walking costs nothing. Hide Sprinting never tells it, so every block you sprint is
 *       charged as a walked block: zero. Two exceptions keep things working: in water the server
 *       is told (swimming needs its short hitbox to fit 1-high tunnels, and swimming costs the
 *       same either way), and Keep Sprint Hits tells it for the instant you attack, so sprint
 *       hits still knock back.</li>
 *   <li><b>Jumps.</b> 0.05, or 0.2 while sprinting, charged when a movement packet going up says
 *       you left the ground after one that said you were on it. Hide Jumps marks packets going up
 *       as on the ground, so that change never happens. Packets going down keep their real flag,
 *       so fall damage, elytra takeoff and mining all behave as normal.</li>
 * </ul>
 *
 * <p>The popular alternative, telling the server you are always in the air, was measured too: it
 * stops the movement cost but makes the server store up fall distance, and the fall damage it
 * eventually deals is healed straight out of your saturation, which burnt more hunger than it
 * saved. What is left is out of any client's reach: attacking, mining and taking damage.
 */
public class AntiHunger extends Module {

    public static AntiHunger INSTANCE;

    public final BooleanSetting hideSprint = register(new BooleanSetting("Hide Sprinting",
        "The server thinks you are walking, so sprinting costs no hunger (it is still told in water)", true));
    public final BooleanSetting sprintHits = register(new BooleanSetting("Keep Sprint Hits",
        "Tell the server you are sprinting for the moment you attack, so sprint hits still knock back", true));
    public final BooleanSetting hideJumps = register(new BooleanSetting("Hide Jumps",
        "Mark the rise of every jump as on the ground, so the server never charges the jump", true));

    private double lastSentY = Double.NaN;
    /** The sprint state the server was last told. */
    private boolean serverSprinting;
    /** True while sending our own sprint packets, which the filter lets through. */
    private boolean sending;
    private boolean restoreAfterAttack;

    public AntiHunger() {
        super("AntiHunger", "Sprinting and jumping cost no hunger", Category.PLAYER);
        INSTANCE = this;
        sprintHits.visibleWhen(hideSprint::get);
    }

    @Override
    protected void onEnable() {
        syncSprint();
    }

    @Override
    protected void onDisable() {
        restoreAfterAttack = false;
        if (mc.player != null) setServerSprint(mc.player.isSprinting());
    }

    @Override
    protected void onSettingChanged() {
        if (isEnabled()) syncSprint();
    }

    @Override
    public void onWorldChanged() {
        lastSentY = Double.NaN;
        serverSprinting = false;
        restoreAfterAttack = false;
    }

    @Override
    public String getInfo() {
        return null;
    }

    public void onEvent(TickEvent event) {
        if (isEnabled()) syncSprint();
    }

    // -- Sprinting ------------------------------------------------------------------------

    /** What the server should believe about your sprinting right now. */
    private boolean wantedServerSprint(LocalPlayer p) {
        if (!p.isSprinting()) return false;
        return !hideSprint.get() || p.isInWater() || p.isSwimming();
    }

    private void syncSprint() {
        LocalPlayer p = mc.player;
        if (p != null && !restoreAfterAttack) setServerSprint(wantedServerSprint(p));
    }

    private void setServerSprint(boolean sprint) {
        LocalPlayer p = mc.player;
        if (p == null || p.connection == null || sprint == serverSprinting) return;
        sending = true;
        try {
            p.connection.send(new ServerboundPlayerCommandPacket(p, sprint
                ? ServerboundPlayerCommandPacket.Action.START_SPRINTING
                : ServerboundPlayerCommandPacket.Action.STOP_SPRINTING));
        } finally {
            sending = false;
        }
        serverSprinting = sprint;
    }

    /**
     * Called for every outgoing player command. Returns true to drop it: while Hide Sprinting is
     * on, this module alone decides what the server hears about sprinting.
     */
    public boolean filterSprintPacket(ServerboundPlayerCommandPacket packet) {
        var action = packet.getAction();
        boolean start = action == ServerboundPlayerCommandPacket.Action.START_SPRINTING;
        if (!start && action != ServerboundPlayerCommandPacket.Action.STOP_SPRINTING) return false;
        if (sending) return false;
        if (!isEnabled() || !hideSprint.get()) {
            serverSprinting = start;
            return false;
        }
        return true;
    }

    /** Sent just before the attack packet. */
    public void onEvent(AttackEntityEvent event) {
        LocalPlayer p = mc.player;
        if (!isEnabled() || !hideSprint.get() || !sprintHits.get() || p == null || !p.isSprinting()) return;
        setServerSprint(true);
        restoreAfterAttack = true;
    }

    /** Called right after the attack packet has gone. */
    public void afterAttack() {
        if (!restoreAfterAttack) return;
        restoreAfterAttack = false;
        syncSprint();
    }

    // -- Jumps ----------------------------------------------------------------------------

    /**
     * Called for every outgoing movement packet. Returns the onGround flag to send, or null to
     * leave it. The server charges a jump when a packet going up says "not on the ground" right
     * after one that said "on the ground", so packets going up are marked on the ground.
     */
    public Boolean groundFlag(ServerboundMovePlayerPacket move) {
        boolean rising = false;
        if (move.hasPosition()) {
            double y = move.getY(0);
            rising = !Double.isNaN(lastSentY) && y > lastSentY;
            lastSentY = y;
        }
        LocalPlayer p = mc.player;
        if (!isEnabled() || !hideJumps.get() || p == null || !rising || move.isOnGround()) return null;
        if (p.isFallFlying() || p.getAbilities().flying || p.isPassenger()) return null;
        return true;
    }
}
