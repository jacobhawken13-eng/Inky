package dev.inky.client;

import dev.inky.client.core.CommandManager;
import dev.inky.client.core.Config;
import dev.inky.client.core.EventBus;
import dev.inky.client.core.FriendManager;
import dev.inky.client.core.GuiLayout;
import dev.inky.client.core.KeybindManager;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.NotificationManager;
import dev.inky.client.core.RotationManager;
import dev.inky.client.core.SessionTracker;
import dev.inky.client.ui.HudLayer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class InkyClient implements ClientModInitializer {

    public static final String MOD_ID   = "inky-client";
    public static final String MOD_NAME = "Inky Client";
    public static final Logger LOG      = LoggerFactory.getLogger(MOD_NAME);

    /** Resolved from fabric.mod.json so it never goes stale. */
    public static final String VERSION = FabricLoader.getInstance()
            .getModContainer(MOD_ID)
            .map(c -> c.getMetadata().getVersion().getFriendlyString())
            .orElse("?");

    public static final EventBus            EVENT_BUS        = new EventBus();
    public static final ModuleManager       MODULE_MANAGER   = new ModuleManager();
    public static final Config              CONFIG           = new Config();
    public static final KeybindManager      KEYBIND_MANAGER  = new KeybindManager();
    public static final RotationManager     ROTATION_MANAGER = new RotationManager();
    public static final CommandManager      COMMAND_MANAGER  = new CommandManager();
    public static final FriendManager       FRIEND_MANAGER   = new FriendManager();
    public static final GuiLayout           GUI_LAYOUT       = new GuiLayout();
    public static final NotificationManager NOTIFICATIONS    = new NotificationManager();
    public static final SessionTracker      SESSION          = new SessionTracker();

    @Override
    public void onInitializeClient() {
        LOG.info("{} {} initialising", MOD_NAME, VERSION);
        // Chromium keeps the game from exiting until it is shut down.
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STOPPING.register(
            client -> dev.inky.client.browser.WebBrowser.shutdown());

        dev.inky.client.module.Module.bindClient();
        MODULE_MANAGER.init();
        EVENT_BUS.subscribe(SESSION);
        KEYBIND_MANAGER.init();
        COMMAND_MANAGER.init();
        HudLayer.init();
        dev.inky.client.ui.DisconnectScreenHook.init();
        dev.inky.client.ui.ChestSorterHook.init();
        dev.inky.client.ui.AuctionPanel.init();

        FRIEND_MANAGER.load();
        GUI_LAYOUT.load();
        CONFIG.load();

        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.JOIN.register(
            (handler, sender, client) -> client.execute(dev.inky.client.schematic.CommandPacer::noticeIfAny));

        // Answers to the paste's commands: "not loaded", and the forceload list.
        net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.register(
            (message, overlay) -> dev.inky.client.schematic.FarPaster.onMessage(message));

        // End of the tick: hotkeys, the test harnesses, then any pending config write. Modules run
        // at the start of the tick instead (below).
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            KEYBIND_MANAGER.tick(client);
            dev.inky.client.schematic.WorldSaver.tick(client);
            dev.inky.client.schematic.ContainerMemory.tick(client);
            dev.inky.client.schematic.CommandPacer.tick(client);
            dev.inky.client.module.modules.misc.PacketControl.tick();
            dev.inky.client.core.GammaOverride.tick();
            dev.inky.client.core.PhaseSelfTest.tick(client);
            dev.inky.client.core.FlySelfTest.tick(client);
            dev.inky.client.core.VelocitySelfTest.tick(client);
            dev.inky.client.core.ServerPhaseTest.tick(client);
            dev.inky.client.core.VoidClipTest.tick(client);
            dev.inky.client.core.ServerGhostTest.tick(client);
            dev.inky.client.core.ServerMobFarmTest.tick(client);
            dev.inky.client.core.ServerBaritoneTest.tick(client);
            dev.inky.client.core.ServerBaritoneRealTest.tick(client);
            dev.inky.client.core.ServerWaterTest.tick(client);
            dev.inky.client.core.ServerHungerDiag.tick(client);
            dev.inky.client.core.ServerFishingTest.tick(client);
            dev.inky.client.core.ServerRewindTest.tick(client);
            dev.inky.client.core.ServerPortalTest.tick(client);
            dev.inky.client.core.ServerMapTest.tick(client);
            dev.inky.client.core.ServerAntiXrayTest.tick(client);
            dev.inky.client.core.ServerGrimTest.tick(client);
            dev.inky.client.core.StreamProofSelfTest.tick(client);
            dev.inky.client.core.WaypointSelfTest.tick(client);
            dev.inky.client.core.VisualSelfTest.tick(client);
            dev.inky.client.core.FeatureSelfTest.tick(client);
            dev.inky.client.core.ClickTPSelfTest.tick(client);
            dev.inky.client.core.ServerScannerSelfTest.tick(client);
            dev.inky.client.core.RevealSelfTest.tick(client);
            dev.inky.client.core.ChestEspSelfTest.tick(client);
            dev.inky.client.core.EnchantOracleSelfTest.tick(client);
            dev.inky.client.core.LightLeakSelfTest.tick(client);
            dev.inky.client.core.BaseFinderSelfTest.tick(client);
            dev.inky.client.core.AuctionLookerSelfTest.tick(client);
            dev.inky.client.core.ProbeSelfTest.tick(client);
            dev.inky.client.core.LeakWatch.tick(client);
            dev.inky.client.core.LeakWatchSelfTest.tick(client);
            dev.inky.client.core.DigRadarSelfTest.tick(client);
            dev.inky.client.core.EnchantForgeSelfTest.tick(client);
            dev.inky.client.core.ItemPeekSelfTest.tick(client);
            dev.inky.client.core.EndPortalFinderSelfTest.tick(client);
            dev.inky.client.core.HologramSelfTest.tick(client);
            dev.inky.client.core.BrowserSelfTest.tick(client);
            dev.inky.client.core.UndoSelfTest.tick(client);
            dev.inky.client.core.BuildToolsSelfTest.tick(client);
            dev.inky.client.core.CornerToolSelfTest.tick(client);
            dev.inky.client.core.FarPasteSelfTest.tick(client);
            dev.inky.client.core.BarrierSelfTest.tick(client);
            dev.inky.client.core.StopSelfTest.tick(client);
            dev.inky.client.core.RescanSelfTest.tick(client);
            dev.inky.client.core.PacerSelfTest.tick(client);
            dev.inky.client.core.ClearSelfTest.tick(client);
            dev.inky.client.core.BrandSpoofSelfTest.tick(client);
            dev.inky.client.core.PacketControlSelfTest.tick(client);
            dev.inky.client.core.MovementSelfTest.tick(client);
            CONFIG.flushIfDirty();
            dev.inky.client.core.DebugCapture.tick(client);
        });

        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            dev.inky.client.module.Module.bindClient();
            // Detect world transitions so modules can drop stale entity references.
            boolean inWorld = client.level != null;
            if (inWorld != wasInWorld) {
                wasInWorld = inWorld;
                if (!inWorld) {
                    MODULE_MANAGER.onWorldChanged();
                    ROTATION_MANAGER.onDisconnect();
                }
            }

            // Modules act here, where the game handles your own clicks: after the server's packets
            // (and the replies to its pings) and before this tick's movement packet. At the end of
            // the tick their attacks and placements came after the movement packet, which
            // anti-cheats that replay the client flag ("Post"). Rotations they request go out in
            // this tick's movement packet (RotationManager).
            long perfStart = dev.inky.client.core.Perf.start();
            dev.inky.client.core.FishingTracker.tick(client);
            dev.inky.client.core.predict.MotionTracker.INSTANCE.tick(client); // before the modules predict from it
            MODULE_MANAGER.tick();
            dev.inky.client.core.Perf.end(dev.inky.client.core.Perf.TICK, perfStart);
        });

        // Launch with -Dinky.mixinAudit=true to force every mixin to apply at startup,
        // so a target that no longer matches fails immediately instead of mid-game.
        if (Boolean.getBoolean("inky.mixinAudit")) {
            org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment().audit();
            LOG.info("Mixin audit passed.");
        }

        LOG.info("{} ready, {} modules loaded.", MOD_NAME, MODULE_MANAGER.getModules().size());
    }

    private static boolean wasInWorld;
}
