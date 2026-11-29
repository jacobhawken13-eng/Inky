package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.module.modules.combat.*;
import dev.inky.client.module.modules.hud.*;
import dev.inky.client.module.modules.misc.*;
import dev.inky.client.module.modules.movement.*;
import dev.inky.client.module.modules.player.*;
import dev.inky.client.module.modules.render.*;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

public class ModuleManager {

    private final List<Module> modules = new ArrayList<>();

    /** Camera position for the current frame, captured before render modules are dispatched. */
    private static Vec3 cameraPos = Vec3.ZERO;

    public static Vec3 cameraPos() { return cameraPos; }

    private static float cameraYaw, cameraPitch;

    /** Camera rotation for the current frame, in degrees. */
    public static float cameraYaw()   { return cameraYaw; }
    public static float cameraPitch() { return cameraPitch; }

    public void init() {
        registerAll();

        // World render. 26.2 submits geometry rather than drawing it, so modules receive the
        // frame collector and pose stack and hand their geometry over.
        LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            long perfStart = Perf.start();
            var camState = ctx.levelState().cameraRenderState;
            cameraPos   = camState.pos;
            cameraYaw   = camState.yRot;
            cameraPitch = camState.xRot;
            InkyClient.EVENT_BUS.post(new RenderWorldEvent(
                ctx.poseStack(),
                null,
                net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false),
                ctx.submitNodeCollector()
            ));
            Perf.end(Perf.WORLD, perfStart);
        });
    }

    /** Dispatches the per-tick event; called from the client tick hook. */
    public void tick() {
        InkyClient.EVENT_BUS.post(new TickEvent(net.minecraft.client.Minecraft.getInstance()));
    }

    private void registerAll() {
        // --- Combat ---
        register(new AimBot());
        register(new AutoAnchor());
        register(new AutoArmor());
        register(new AutoBow());
        register(new AutoClicker());
        register(new AutoCrystal());
        register(new AutoTotem());
        register(new BowAimbot());
        register(new Burrow());
        register(new Criticals());
        register(new Hitbox());
        register(new KillAura());
        register(new Reach());
        register(new Surround());
        register(new TriggerBot());
        register(new Velocity());

        // --- Movement ---
        register(new ElytraFly());
        register(new BoatFly());
        register(new EntityFly());
        register(new Fly());
        register(new Freecam());
        register(new Jesus());
        register(new NoFall());
        register(new NoSlow());
        register(new Phase());
        register(new ClickTP());
        register(new SafeWalk());
        register(new Scaffold());
        register(new Speed());
        register(new AutoWalk());
        register(new Parkour());
        register(new CeilingSprint());
        register(new GhostBridge());
        register(new Rewind());
        register(new AntiVoid());
        register(new Spider());
        register(new Sprint());
        register(new Step());

        // --- Render ---
        register(new BlockESP());
        register(new Chams());
        register(new ChestESP());
        register(new ESP());
        register(new Fullbright());
        register(new HoleESP());
        register(new ItemESP());
        register(new LogoutSpots());
        register(new dev.inky.client.module.modules.render.Reveal());
        register(new MobInfo());
        register(new LightLeak());
        register(new ItemPeek());
        register(new EndPortalFinder());
        register(new Hologram());
        register(new dev.inky.client.module.modules.render.CornerTool());
        register(new dev.inky.client.module.modules.render.BarrierView());
        register(new Prediction());
        register(new Nametags());
        register(new NoRender());
        register(new PortalFinder());
        register(new StashFinder());
        register(new BaseFinder());
        register(new DigRadar());
        register(new Tracers());
        register(new Trajectories());
        register(new XRay());
        register(new Search());
        register(new Waypoints());
        register(new PortalPreview());
        register(new WorldMap());
        register(new Zoom());

        // --- Player ---
        register(new AntiHunger());
        register(new AutoEat());
        register(new AutoFish());
        register(new AutoLog());
        register(new AutoTool());
        register(new ChestSorter());
        register(new EnchantOracle());
        register(new EnchantForge());
        register(new GhostHand());
        register(new dev.inky.client.module.modules.player.MobFarm());
        register(new dev.inky.client.module.modules.player.WaterBreathing());
        register(new dev.inky.client.module.modules.player.TreasureFishing());
        register(new ChestStealer());
        register(new FastBreak());

        // --- Hud ---
        register(new ArmorHud());
        register(new CoordinatesHud());
        register(new CpsHud());
        register(new FishingHud());
        register(new FpsHud());
        register(new KeystrokesHud());
        register(new dev.inky.client.module.modules.hud.Minimap());
        register(new PingHud());
        register(new PotionsHud());
        register(new dev.inky.client.module.modules.hud.HiddenPlayersHud());
        register(new SessionHud());
        register(new SpeedHud());
        register(new TargetHud());
        register(new TotemHud());

        // --- Misc ---
        register(new AntiAFK());
        register(new AntiCheat());
        register(new AutoReconnect());
        register(new Interface());
        register(new StreamProof());
        register(new PlayerAlert());
        register(new AntiCheatAware());
        register(new ServerScanner());
        register(new BrandSpoof());
        register(new PacketControl());
        register(new AuctionLooker());

        // --- Baritone (only when a Baritone jar is in the mods folder) ---
        if (dev.inky.client.baritone.BaritoneBridge.available()) {
            register(new dev.inky.client.module.modules.baritone.Mine());
            register(new dev.inky.client.module.modules.baritone.Goto());
            register(new dev.inky.client.module.modules.baritone.Follow());
            register(new dev.inky.client.module.modules.baritone.Explore());
            register(new dev.inky.client.module.modules.baritone.Farm());
            register(new dev.inky.client.module.modules.baritone.BaritoneSettings());
        }
    }

    void register(Module module) {
        // The name is the key in the config file and for commands, so two modules sharing one
        // silently overwrite each other's saved settings (the Speed HUD once did this to Speed).
        if (getByName(module.getName()) != null) {
            InkyClient.LOG.error("Two modules are named {}; their settings would overwrite each other", module.getName());
        }
        modules.add(module);
        InkyClient.EVENT_BUS.subscribe(module);
    }

    public List<Module> getModules() {
        return Collections.unmodifiableList(modules);
    }

    public List<Module> getModulesByCategory(Category category) {
        return modules.stream().filter(m -> m.getCategory() == category).collect(Collectors.toList());
    }

    /** Case-insensitive lookup by display name, or null if no module matches. */
    public Module getByName(String name) {
        for (Module m : modules) {
            if (m.getName().equalsIgnoreCase(name)) return m;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    public <T extends Module> T get(Class<T> cls) {
        return (T) modules.stream().filter(m -> m.getClass() == cls).findFirst().orElseThrow();
    }

    /** Notifies every module that the world went away, so they can drop stale references. */
    public void onWorldChanged() {
        TargetTracker.clear();
        for (Module m : modules) {
            try { m.onWorldChanged(); }
            catch (Exception e) { InkyClient.LOG.error("onWorldChanged failed in {}", m.getName(), e); }
        }
    }
}
