package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.mixin.KeyMappingAccessor;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.module.modules.misc.AntiCheatAware;
import dev.inky.client.module.modules.movement.Phase;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.core.setting.Setting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * Runs every module against a server anti-cheat (built for GrimAC on Paper), one at a time, with
 * the input each one needs: keys held, a target mob, items, a wall, a pool, a drop. Launch with
 * -Dinky.testGrim=true and quick-play into the server as an operator. Each run is bracketed by
 * "/say [grimtest] begin|end name" so the server log ties every anti-cheat flag to the module that
 * caused it; the client logs what each module did ({@code [grimtest]}). Render and HUD modules
 * each get a short run while walking. AutoCrystal and AutoAnchor need a second player named Bystander.
 */
public final class ServerGrimTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testGrim");
    /** Comma-separated scenario names to run instead of all of them, with _ for spaces. */
    private static final String ONLY = System.getProperty("inky.testGrimOnly", "");

    private static final int SETUP_AT = 15, BEGIN_AT = 45, END_GAP = 25, NEXT_GAP = 30;

    private record Scenario(String name, int duration, String[] setup, Runnable prep, Runnable start, IntConsumer tick, Supplier<String> result) {}

    private static final List<Scenario> SCENARIOS = new ArrayList<>();
    private static int index = -1, t, ticks;
    private static boolean stopped, built;
    private static Vec3 startPos;
    private static float startHealth;
    private static int startFood, deaths;
    private static final List<Module> used = new ArrayList<>();

    private ServerGrimTest() {}

    // -- Driver -----------------------------------------------------------------------------------

    public static void tick(Minecraft mc) {
        if (!ENABLED || stopped) return;
        if (mc.player == null || mc.level == null || mc.getConnection() == null) return;
        if (mc.player.isDeadOrDying()) {
            deaths++;
            mc.player.respawn();
            return;
        }
        ticks++;
        if (ticks == 40) {
            if (SCENARIOS.isEmpty()) define();
            cmd("gamemode survival");
            cmd("gamerule send_command_feedback false");
            cmd("gamerule sendCommandFeedback false");
            cmd("gamerule spawn_mobs false");
            cmd("gamerule doMobSpawning false");
            cmd("difficulty easy");
            cmd("time set day");
            AntiCheatAware.INSTANCE.enable();
        }
        if (ticks == 140) {
            log("AntiCheatAware detected: " + AntiCheatAware.INSTANCE.detectedName() + " (expected Grim)");
            // It pauses risky modules once it spots an anti-cheat, which would spoil every run below.
            AntiCheatAware.INSTANCE.disable();
            index = 0;
            t = 0;
        }
        if (index < 0) return;
        while (index < SCENARIOS.size() && !ONLY.isEmpty() && !List.of(ONLY.split(",")).contains(SCENARIOS.get(index).name().replace(' ', '_'))) index++;
        if (index >= SCENARIOS.size()) {
            log("done: " + SCENARIOS.size() + " scenarios, " + deaths + " deaths");
            stopped = true;
            mc.stop();
            return;
        }
        Scenario s = SCENARIOS.get(index);
        int end = BEGIN_AT + s.duration();
        if (t == 0) reset(mc);
        else if (t == SETUP_AT) {
            if (s.prep() != null) s.prep().run();
            for (String c : s.setup()) cmd(c);
        }
        else if (t == BEGIN_AT) {
            say("begin " + s.name());
            startPos = mc.player.position();
            startHealth = mc.player.getHealth();
            startFood = mc.player.getFoodData().getFoodLevel();
            deathsAtStart = deaths;
            minY = maxY = mc.player.getY();
            try { s.start().run(); } catch (RuntimeException e) { log(s.name() + " start failed: " + e); }
        } else if (t > BEGIN_AT && t < end) {
            minY = Math.min(minY, mc.player.getY());
            maxY = Math.max(maxY, mc.player.getY());
            try { s.tick().accept(t - BEGIN_AT); } catch (RuntimeException e) { log(s.name() + " tick failed: " + e); }
        } else if (t == end) {
            String r;
            try { r = s.result().get(); } catch (RuntimeException e) { r = "result failed: " + e; }
            Vec3 d = mc.player.position().subtract(startPos);
            log(String.format(Locale.ROOT, "%s: %s | moved %.1f %.1f %.1f, y range %.1f..%.1f, health %.0f -> %.0f, food %d -> %d%s",
                s.name(), r, d.x, d.y, d.z, minY, maxY, startHealth, mc.player.getHealth(), startFood,
                mc.player.getFoodData().getFoodLevel(), deaths > deathsAtStart ? ", DIED" : ""));
            releaseKeys(mc);
            disableUsed();
        } else if (t == end + END_GAP) {
            say("end " + s.name());
        } else if (t >= end + NEXT_GAP) {
            index++;
            t = -1;
        }
        t++;
    }

    private static int deathsAtStart;
    private static double minY, maxY;

    private static void reset(Minecraft mc) {
        releaseKeys(mc);
        disableUsed();
        if (mc.gui.screen() != null) mc.player.closeContainer();
        cmd("ride @s dismount");
        cmd("tp Bystander 25.5 150 -25.5");
        cmd("gamemode survival Bystander");
        cmd("effect give Bystander minecraft:instant_health 1 10 true");
        cmd("tp @s 0.5 150 -28.5 0 0");
        cmd("kill @e[type=!player]");
        cmd("clear @s");
        cmd("effect clear @s");
        cmd("effect give @s minecraft:instant_health 1 10 true");
        cmd("effect give @s minecraft:saturation 1 10 true");
        buildArena();
    }

    /** A stone floor high in the sky with a wall, a pool, a tunnel, a ledge, a pillar and a chest. */
    private static void buildArena() {
        cmd("fill -30 150 -30 0 166 30 minecraft:air");
        cmd("fill 1 150 -30 30 166 30 minecraft:air");
        cmd("fill -3 149 31 3 149 42 minecraft:air");
        cmd("fill 5 140 31 30 160 45 minecraft:air");                   // what Scaffold built past the edge
        cmd("fill -30 149 -30 30 149 30 minecraft:stone");
        cmd("fill -3 149 33 3 149 40 minecraft:stone");                 // landing for Parkour
        cmd("fill 10 145 -8 20 145 8 minecraft:stone");
        cmd("fill 10 146 -8 20 149 8 minecraft:water");                 // pool
        cmd("fill -10 150 20 10 160 20 minecraft:stone");               // wall
        cmd("fill -26 152 -12 -20 152 12 minecraft:stone");             // tunnel ceiling
        cmd("fill 3 150 -10 7 150 18 minecraft:stone");                 // one-block ledge
        cmd("fill -18 150 5 -13 153 8 minecraft:stone");                // block to mine
        cmd("fill -10 150 9 -10 151 9 minecraft:stone");                // wall in front of the hidden chest
        cmd("fill -15 150 -25 -15 173 -25 minecraft:stone");            // pillar
        cmd("setblock -10 150 10 minecraft:chest");                     // hidden chest
        cmd("setblock -10 150 -5 minecraft:chest");                     // open chest
        String[] loot = {"diamond 12", "iron_ingot 30", "gold_ingot 20", "emerald 9", "oak_log 64", "bread 16"};
        for (int i = 0; i < loot.length; i++) {
            cmd("item replace block -10 150 -5 container." + i + " with minecraft:" + loot[i]);
            cmd("item replace block -10 150 10 container." + i + " with minecraft:" + loot[i]);
        }
        built = true;
    }

    // -- Scenarios --------------------------------------------------------------------------------

    private static final String HUSK = "{NoAI:1b,PersistenceRequired:1b,Health:1000f,attributes:[{id:\"minecraft:max_health\",base:1000d}]}";
    private static final String COMBAT_TP = "tp @s 0.5 150 -14.5 0 0";

    private static void define() {
        Minecraft mc = Minecraft.getInstance();
        var o = mc.options;

        // Baselines: plain play, so any flags the harness itself causes are known.
        add("Baseline walk", 100, cmds("tp @s -5.5 150 -25.5 0 0"), () -> hold(o.keyUp), i -> {}, ServerGrimTest::nothing);
        add("Baseline attack", 100, cmds(COMBAT_TP, husk(0.5, -11.5), sword()), () -> {}, i -> { if (i % 12 == 0) click(o.keyAttack); }, ServerGrimTest::nothing);
        add("Baseline mining", 100, cmds("tp @s -15.5 150 3.3 0 0", "item replace entity @s hotbar.0 with minecraft:iron_pickaxe"),
            () -> hold(o.keyAttack), i -> {}, () -> "blocks broken " + mined());

        // -- Combat --
        add("KillAura", 100, cmds(COMBAT_TP, husk(0.5, -11.5), sword()), () -> on("KillAura"), i -> {}, ServerGrimTest::huskHealth);
        add("TriggerBot", 100, cmds(COMBAT_TP, husk(0.5, -11.5), sword(), "tp @s 0.5 150 -14.5 0 10"), () -> on("TriggerBot"), i -> {}, ServerGrimTest::huskHealth);
        add("AimBot", 100, cmds("tp @s 0.5 150 -14.5 90 0", husk(0.5, -11.5), sword()),
            () -> { set("AimBot", "Mobs", true); on("AimBot"); }, i -> {}, () -> "yaw " + Math.round(mc.player.getYRot()));
        add("AutoClicker", 100, cmds(COMBAT_TP, husk(0.5, -11.5), sword()), () -> { on("AutoClicker"); hold(o.keyAttack); }, i -> {}, ServerGrimTest::huskHealth);
        add("Criticals", 100, cmds(COMBAT_TP, husk(0.5, -11.5), sword()), () -> { on("Criticals"); on("KillAura"); }, i -> {}, ServerGrimTest::huskHealth);
        add("KillAura walking", 100, cmds("tp @s -1.5 150 -22.5 0 0", husk(0.5, -12.5), sword()),
            () -> { set("KillAura", "Range", 3.0); on("KillAura"); hold(o.keyUp); }, i -> {},
            () -> ServerGrimTest.huskHealth() + String.format(Locale.ROOT, ", walked to z %.1f", mc.player.getZ()));
        add("Hitbox", 100, cmds(husk(0.5, -11.5), sword(), "tp @s 0.5 150 -14.5 9 0"), () -> on("Hitbox"), i -> { if (i % 12 == 0) click(o.keyAttack); }, ServerGrimTest::huskHealth);
        add("Reach", 100, cmds(COMBAT_TP, husk(0.5, -10.8), sword()), () -> on("Reach"), i -> { if (i % 12 == 0) click(o.keyAttack); }, ServerGrimTest::huskHealth);
        add("Velocity Scale", 100, cmds(COMBAT_TP, husk(0.5, -12.5)), () -> on("Velocity"), i -> { if (i % 20 == 5) hit(); }, ServerGrimTest::nothing);
        add("Velocity Jump Reset", 100, cmds(COMBAT_TP, husk(0.5, -12.5)), () -> { set("Velocity", "Mode", "JUMP_RESET"); on("Velocity"); },
            i -> { if (i % 20 == 5) hit(); }, ServerGrimTest::nothing);
        add("AutoTotem", 60, cmds(COMBAT_TP, "item replace entity @s inventory.5 with minecraft:totem_of_undying"), () -> on("AutoTotem"), i -> {},
            () -> "offhand " + mc.player.getOffhandItem().getHoverName().getString());
        add("AutoArmor", 60, cmds(COMBAT_TP, "item replace entity @s inventory.1 with minecraft:diamond_helmet",
                "item replace entity @s inventory.2 with minecraft:diamond_chestplate", "item replace entity @s inventory.3 with minecraft:diamond_leggings",
                "item replace entity @s inventory.4 with minecraft:diamond_boots"),
            () -> on("AutoArmor"), i -> {}, () -> "armour pieces worn " + armour());
        add("AutoBow", 100, cmds(COMBAT_TP, husk(0.5, -9.5), "item replace entity @s hotbar.0 with minecraft:bow", "item replace entity @s inventory.0 with minecraft:arrow 64"),
            () -> { on("AutoBow"); hold(o.keyUse); }, i -> {}, () -> "arrows left " + count("arrow"));
        add("BowAimbot", 100, cmds("tp @s 0.5 150 -14.5 30 0", husk(0.5, -9.5), "item replace entity @s hotbar.0 with minecraft:bow", "item replace entity @s inventory.0 with minecraft:arrow 64"),
            () -> on("BowAimbot"), i -> { if (i % 30 == 1) o.keyUse.setDown(true); if (i % 30 == 25) o.keyUse.setDown(false); }, () -> "arrows left " + count("arrow"));
        add("AutoCrystal", 100, cmds(COMBAT_TP, "fill -2 149 -13 3 149 -10 minecraft:obsidian", "tp Bystander 0.5 150 -11.5", "item replace entity @s armor.head with minecraft:diamond_helmet", "item replace entity @s armor.chest with minecraft:diamond_chestplate", "item replace entity @s armor.legs with minecraft:diamond_leggings", "item replace entity @s armor.feet with minecraft:diamond_boots",
                "effect give Bystander minecraft:resistance 30 4 true", "effect give @s minecraft:resistance 30 4 true",
                "item replace entity @s hotbar.0 with minecraft:end_crystal 64", "item replace entity @s hotbar.1 with minecraft:obsidian 64",
                "effect give @s minecraft:resistance 30 3 true"),
            () -> { set("AutoCrystal", "Max Self Dmg", 30); set("AutoCrystal", "Anti Suicide", false); on("AutoCrystal"); }, i -> {},
            ServerGrimTest::bystander);
        add("AutoAnchor", 100, cmds(COMBAT_TP, "tp Bystander 0.5 150 -10.5", "setblock 2 150 -12 minecraft:respawn_anchor",
                "effect give Bystander minecraft:resistance 30 4 true",
                "effect give @s minecraft:resistance 30 4 true",
                "item replace entity @s hotbar.0 with minecraft:respawn_anchor 16",
                "item replace entity @s hotbar.1 with minecraft:glowstone 64", "effect give @s minecraft:resistance 30 3 true"),
            () -> { set("AutoAnchor", "Self Distance", 0); on("AutoAnchor"); }, i -> {}, ServerGrimTest::bystander);
        add("Surround", 60, cmds(COMBAT_TP, "item replace entity @s hotbar.0 with minecraft:obsidian 64"), () -> on("Surround"), i -> {},
            () -> "obsidian left " + count("obsidian"));
        add("Burrow", 60, cmds(COMBAT_TP, "item replace entity @s hotbar.0 with minecraft:obsidian 64"), () -> on("Burrow"), i -> {},
            () -> "obsidian left " + count("obsidian"));

        // -- Movement --
        String track = "tp @s -5.5 150 -25.5 0 0";
        add("Sprint", 100, cmds(track), () -> { on("Sprint"); hold(o.keyUp); }, i -> {}, ServerGrimTest::nothing);
        for (String mode : new String[]{"STRAFE", "BUNNYHOP", "BOOST"}) {
            add("Speed " + mode, 80, cmds(track), () -> { set("Speed", "Mode", mode); on("Speed"); hold(o.keyUp); }, i -> {}, ServerGrimTest::nothing);
        }
        for (String mode : new String[]{"MOTION", "VANILLA", "GLIDE", "JETPACK"}) {
            add("Fly " + mode, 100, cmds(track), () -> { set("Fly", "Mode", mode); on("Fly"); hold(o.keyUp); hold(o.keyJump); },
                i -> { if (i == 30) o.keyJump.setDown(false); }, ServerGrimTest::nothing);
        }
        add("Step", 80, cmds("tp @s 5.5 150 -15.5 0 0"), () -> { on("Step"); hold(o.keyUp); }, i -> {}, () -> String.format(Locale.ROOT, "y %.1f", mc.player.getY()));
        add("Spider", 80, cmds("tp @s -5.5 150 17.5 0 0"), () -> { on("Spider"); hold(o.keyUp); }, i -> {}, ServerGrimTest::nothing);
        add("Jesus", 100, cmds("tp @s 15.5 150 -11.5 0 0"), () -> { on("Jesus"); hold(o.keyUp); }, i -> {},
            () -> "in water " + mc.player.isInWater());
        add("NoSlow", 100, cmds(track, "item replace entity @s hotbar.0 with minecraft:bow", "item replace entity @s inventory.0 with minecraft:arrow 64"),
            () -> { on("NoSlow"); hold(o.keyUp); hold(o.keyUse); }, i -> {}, ServerGrimTest::nothing);
        for (String mode : new String[]{"PACKET", "CANCEL", "PLACE"}) {
            addEarly("NoFall " + mode, 80, () -> { set("NoFall", "Mode", mode); on("NoFall"); },
                cmds("item replace entity @s hotbar.0 with minecraft:water_bucket", "tp @s -5.5 166 -20.5 0 0"), i -> {}, ServerGrimTest::nothing);
        }
        add("Baseline fall", 80, cmds("tp @s -5.5 166 -20.5 0 0"), () -> {}, i -> {}, ServerGrimTest::nothing);
        add("SafeWalk", 100, cmds("tp @s -15.5 150 26.5 0 0"), () -> { set("SafeWalk", "Sneak At Edge", true); on("SafeWalk"); hold(o.keyUp); }, i -> {},
            () -> String.format(Locale.ROOT, "y %.1f z %.1f (edge at 31)", mc.player.getY(), mc.player.getZ()));
        add("Scaffold", 100, cmds("tp @s 22.5 150 26.5 0 0", "item replace entity @s hotbar.0 with minecraft:stone 64"),
            () -> { on("Scaffold"); hold(o.keyUp); },
            i -> { if (i % 10 == 0) log(String.format(Locale.ROOT, "Scaffold trace %d: pos %.2f %.2f %.2f, stone %d, ground %s, sneaking %s",
                i, mc.player.getX(), mc.player.getY(), mc.player.getZ(), count("stone"), mc.player.onGround(), mc.player.isShiftKeyDown())); },
            () -> String.format(Locale.ROOT, "y %.1f, stone left %d", mc.player.getY(), count("stone")));
        add("Parkour", 80, cmds("tp @s 0.5 150 26.5 0 0"), () -> { on("Parkour"); hold(o.keyUp); hold(o.keySprint); },
            i -> { if (i == 22) { o.keyUp.setDown(false); o.keySprint.setDown(false); } },
            () -> String.format(Locale.ROOT, "y %.1f z %.1f (landing from 33)", mc.player.getY(), mc.player.getZ()));
        add("GhostBridge", 80, cmds("tp @s 25.5 150 26.5 0 0"), () -> { on("GhostBridge"); hold(o.keyUp); }, i -> {},
            () -> String.format(Locale.ROOT, "y %.1f z %.1f", mc.player.getY(), mc.player.getZ()));
        add("CeilingSprint", 100, cmds("tp @s -23.5 150 -11.5 0 0"), () -> { on("CeilingSprint"); hold(o.keyUp); hold(o.keySprint); }, i -> {}, ServerGrimTest::nothing);
        add("AutoWalk", 80, cmds(track), () -> on("AutoWalk"), i -> {}, ServerGrimTest::nothing);
        add("Phase Vertical Clip", 60, cmds("tp @s -23.5 150 0.5 0 0"), () -> on("Phase"), i -> { if (i == 10) Phase.INSTANCE.clipUp(); },
            () -> String.format(Locale.ROOT, "y %.1f (roof top at 153)", mc.player.getY()));
        add("Phase Wall Clip", 100, cmds("tp @s -5.5 150 17.5 0 0", "item replace entity @s hotbar.1 with minecraft:wind_charge 16"),
            () -> { set("Phase", "Wall Clip", true); on("Phase"); hold(o.keyUp); }, i -> {},
            () -> String.format(Locale.ROOT, "z %.1f (wall at 20)", mc.player.getZ()));
        add("Rewind", 100, cmds("tp @s -14.5 174 -24.5 0 0"), () -> { on("Rewind"); hold(o.keyUp); }, i -> { if (i == 8) o.keyUp.setDown(false); },
            () -> String.format(Locale.ROOT, "y %.1f", mc.player.getY()));
        addEarly("AntiVoid", 100, () -> on("AntiVoid"), cmds("tp @s 0.5 -70 0.5 0 0"), i -> {},
            () -> String.format(Locale.ROOT, "y %.1f (world bottom -64)", mc.player.getY()));
        add("ElytraFly", 120, cmds("tp @s -14.5 174 -24.5 0 0", "item replace entity @s armor.chest with minecraft:elytra",
                "item replace entity @s hotbar.0 with minecraft:firework_rocket 64"),
            () -> { on("ElytraFly"); hold(o.keyUp); hold(o.keyJump); }, i -> { if (i == 4) o.keyJump.setDown(false); if (i == 8) o.keyJump.setDown(true); if (i == 12) o.keyJump.setDown(false); },
            () -> String.format(Locale.ROOT, "fall flying %s, y %.1f", mc.player.isFallFlying(), mc.player.getY()));
        add("BoatFly", 100, cmds("tp @s -5.5 150 -5.5 0 0", "summon minecraft:oak_boat -5.5 150 -5.5", "ride @s mount @e[type=minecraft:oak_boat,limit=1,sort=nearest]"),
            () -> { on("BoatFly"); hold(o.keyJump); hold(o.keyUp); }, i -> { if (i == 40) o.keyJump.setDown(false); trackRide(mc, i); },
            () -> "riding " + (mc.player.getVehicle() != null) + ", dismounted at tick " + dismountedAt);
        add("EntityFly", 100, cmds("tp @s -5.5 150 -5.5 0 0",
                "summon minecraft:horse -5.5 150 -5.5 {Tame:1b,NoAI:0b,equipment:{saddle:{id:\"minecraft:saddle\",count:1}}}",
                "ride @s mount @e[type=minecraft:horse,limit=1,sort=nearest]"),
            () -> { on("EntityFly"); hold(o.keyUp); hold(o.keyJump); }, i -> { if (i == 40) o.keyJump.setDown(false); trackRide(mc, i); },
            () -> "riding " + (mc.player.getVehicle() != null) + ", dismounted at tick " + dismountedAt);
        add("Baseline boat", 100, cmds("tp @s -5.5 150 -5.5 0 0", "summon minecraft:oak_boat -5.5 150 -5.5", "ride @s mount @e[type=minecraft:oak_boat,limit=1,sort=nearest]"),
            () -> { hold(o.keyJump); hold(o.keyUp); }, i -> { if (i == 40) o.keyJump.setDown(false); trackRide(mc, i); },
            () -> "riding " + (mc.player.getVehicle() != null) + ", dismounted at tick " + dismountedAt);
        add("Freecam", 80, cmds(track), () -> { on("Freecam"); hold(o.keyUp); }, i -> {}, ServerGrimTest::nothing);

        // -- Player --
        add("AntiHunger", 100, cmds(track), () -> { on("AntiHunger"); hold(o.keyUp); hold(o.keySprint); hold(o.keyJump); }, i -> {}, ServerGrimTest::nothing);
        add("AutoEat", 220, cmds(track, "effect clear @s", "effect give @s minecraft:hunger 6 255 true", "item replace entity @s hotbar.0 with minecraft:bread 16"),
            () -> on("AutoEat"), i -> {}, () -> "bread left " + count("bread"));
        add("AutoFish", 400, cmds("tp @s 15.5 150 -10.5 0 30", "item replace entity @s hotbar.0 with minecraft:fishing_rod[minecraft:enchantments={\"minecraft:lure\":3}]"),
            () -> on("AutoFish"), i -> {}, () -> "items " + items());
        add("TreasureFishing", 400, cmds("tp @s 15.5 150 -10.5 0 30", "item replace entity @s hotbar.0 with minecraft:fishing_rod[minecraft:enchantments={\"minecraft:lure\":3}]"),
            () -> { on("AutoFish"); on("TreasureFishing"); }, i -> {}, () -> "items " + items());
        add("AutoTool", 100, cmds("tp @s -15.5 150 3.3 0 0", "item replace entity @s hotbar.0 with minecraft:iron_sword",
                "item replace entity @s hotbar.1 with minecraft:iron_pickaxe"),
            () -> { on("AutoTool"); hold(o.keyAttack); }, i -> {}, () -> "blocks broken " + mined());
        add("FastBreak", 100, cmds("tp @s -15.5 150 3.3 0 0", "item replace entity @s hotbar.0 with minecraft:iron_pickaxe"),
            () -> { on("FastBreak"); hold(o.keyAttack); }, i -> {}, () -> "blocks broken " + mined());
        add("GhostHand", 60, cmds("tp @s -9.5 150 6.8 0 25"), () -> on("GhostHand"), i -> { if (i == 10) click(o.keyUse); },
            () -> "screen " + (mc.gui.screen() == null ? "none" : mc.gui.screen().getClass().getSimpleName()));
        add("ChestStealer", 100, cmds("tp @s -9.5 150 -7.2 0 25"), () -> on("ChestStealer"), i -> { if (i == 10) click(o.keyUse); },
            () -> "items " + items());
        add("ChestSorter", 60, cmds("tp @s -9.5 150 -7.2 0 25"), () -> on("ChestSorter"), i -> { if (i == 10) click(o.keyUse); },
            () -> "screen " + (mc.gui.screen() == null ? "none" : mc.gui.screen().getClass().getSimpleName()));
        add("MobFarm", 120, cmds(COMBAT_TP, husk(0.5, -12.0), husk(1.5, -12.5), sword()), () -> on("MobFarm"), i -> {}, ServerGrimTest::huskHealth);
        add("WaterBreathing", 300, cmds("tp @s 15.5 146 0.5 0 0", "item replace entity @s hotbar.0 with minecraft:oak_door 4"),
            () -> on("WaterBreathing"), i -> {}, () -> "air " + mc.player.getAirSupply());
        add("AutoLog", 60, cmds(track), () -> on("AutoLog"), i -> {}, ServerGrimTest::nothing);

        // -- Misc --
        add("AntiAFK", 120, cmds(track), () -> on("AntiAFK"), i -> {}, ServerGrimTest::nothing);
        add("Misc passive", 60, cmds(track), () -> { on("AntiCheat Detect"); on("AutoReconnect"); on("PlayerAlert"); on("StreamProof"); on("Interface"); },
            i -> {}, ServerGrimTest::nothing);

        add("AntiCheatAware", 60, cmds(track), () -> {
            set("NoFall", "Mode", "PACKET");
            set("Criticals", "Mode", "PACKET");
            set("SafeWalk", "Sneak At Edge", false);
            set("KillAura", "Range", 4.2);
            for (String n : new String[]{"Speed", "AntiHunger", "Rewind", "Reach", "Burrow", "NoFall", "Criticals", "SafeWalk"}) on(n);
            AntiCheatAware.INSTANCE.enable();
        }, i -> {}, () -> {
            StringBuilder sb = new StringBuilder("detected " + AntiCheatAware.INSTANCE.detectedName() + "; still on:");
            for (String n : new String[]{"Speed", "AntiHunger", "Rewind", "Reach", "Burrow"}) {
                if (InkyClient.MODULE_MANAGER.getByName(n).isEnabled()) sb.append(' ').append(n);
            }
            sb.append("; NoFall ").append(setting("NoFall", "Mode")).append(", Criticals ").append(setting("Criticals", "Mode"))
              .append(", SafeWalk crouch ").append(setting("SafeWalk", "Sneak At Edge")).append(", KillAura range ").append(setting("KillAura", "Range"));
            AntiCheatAware.INSTANCE.disable();
            return sb.toString();
        });

        // -- Render and HUD: client-side only, all at once while walking --
        for (Module m : InkyClient.MODULE_MANAGER.getModules()) {
            if (m.getCategory() != Category.RENDER && m.getCategory() != Category.HUD) continue;
            String n = m.getName();
            add("Visual " + n, 50, cmds(track), () -> { on(n); hold(o.keyUp); }, i -> {}, ServerGrimTest::nothing);
        }
    }

    // -- Helpers ----------------------------------------------------------------------------------

    private static void add(String name, int duration, String[] setup, Runnable start, IntConsumer tick, Supplier<String> result) {
        SCENARIOS.add(new Scenario(name, duration, setup, null, start, tick, result));
    }

    /** A run whose module must already be on when the setup commands put the player in danger. */
    private static void addEarly(String name, int duration, Runnable prep, String[] setup, IntConsumer tick, Supplier<String> result) {
        SCENARIOS.add(new Scenario(name, duration, setup, prep, () -> {}, tick, result));
    }

    private static String[] cmds(String... c) { return c; }

    private static String husk(double x, double z) {
        return String.format(Locale.ROOT, "summon minecraft:husk %.1f 150 %.1f %s", x, z, HUSK);
    }

    private static String sword() { return "item replace entity @s hotbar.0 with minecraft:diamond_sword"; }

    private static void hit() {
        cmd("damage @s 1 minecraft:mob_attack by @e[type=minecraft:husk,limit=1,sort=nearest]");
    }

    private static Module on(String name) {
        Module m = InkyClient.MODULE_MANAGER.getByName(name);
        if (m == null) { log("no module named " + name); return null; }
        m.enable();
        used.add(m);
        return m;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void set(String module, String setting, Object value) {
        Module m = InkyClient.MODULE_MANAGER.getByName(module);
        for (Setting<?> s : m.getSettings()) {
            if (!s.getName().equalsIgnoreCase(setting)) continue;
            if (s instanceof BooleanSetting b) b.setValue((Boolean) value);
            else if (s instanceof NumberSetting n) n.setValueRaw(((Number) value).doubleValue());
            else if (s instanceof EnumSetting e) e.setValueByName((String) value);
            return;
        }
        log("no setting " + module + "." + setting);
    }

    private static String setting(String module, String name) {
        for (Setting<?> s : InkyClient.MODULE_MANAGER.getByName(module).getSettings()) {
            if (s.getName().equalsIgnoreCase(name)) return String.valueOf(s.getValue());
        }
        return "?";
    }

    private static void disableUsed() {
        for (Module m : used) m.disable();
        used.clear();
    }

    private static final List<KeyMapping> held = new ArrayList<>();

    private static void hold(KeyMapping key) {
        key.setDown(true);
        held.add(key);
    }

    private static void releaseKeys(Minecraft mc) {
        for (KeyMapping k : held) k.setDown(false);
        held.clear();
        var o = mc.options;
        for (KeyMapping k : new KeyMapping[]{o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keyShift, o.keySprint, o.keyAttack, o.keyUse}) k.setDown(false);
    }

    private static void click(KeyMapping key) {
        KeyMapping.click(((KeyMappingAccessor) key).inky$getKey());
    }

    private static String nothing() { return "-"; }

    private static int dismountedAt;

    private static void trackRide(Minecraft mc, int i) {
        if (i == 1) dismountedAt = -1;
        if (dismountedAt < 0 && mc.player.getVehicle() == null) dismountedAt = i;
    }

    private static String bystander() {
        Minecraft mc = Minecraft.getInstance();
        for (var p : mc.level.players()) {
            if (p != mc.player) return String.format(Locale.ROOT, "Bystander health %.0f", p.getHealth());
        }
        return "Bystander not seen";
    }

    private static String huskHealth() {
        Minecraft mc = Minecraft.getInstance();
        StringBuilder sb = new StringBuilder("husk health");
        for (var e : mc.level.entitiesForRendering()) {
            if (e instanceof net.minecraft.world.entity.monster.zombie.Husk h) sb.append(' ').append(Math.round(h.getHealth()));
        }
        return sb.toString();
    }

    private static int count(String item) {
        Minecraft mc = Minecraft.getInstance();
        int n = 0;
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && s.getItem().toString().endsWith(":" + item)) n += s.getCount();
        }
        return n;
    }

    private static int items() {
        Minecraft mc = Minecraft.getInstance();
        int n = 0;
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) n += inv.getItem(i).getCount();
        return n;
    }

    private static int armour() {
        Minecraft mc = Minecraft.getInstance();
        int n = 0;
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            if (!mc.player.getItemBySlot(slot).isEmpty()) n++;
        }
        return n;
    }

    /** Stone gone from the block to mine (6 x 4 x 4 = 96 when untouched). */
    private static int mined() {
        Minecraft mc = Minecraft.getInstance();
        int n = 0;
        var pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int x = -18; x <= -13; x++) for (int y = 150; y <= 153; y++) for (int z = 5; z <= 8; z++) {
            if (mc.level.getBlockState(pos.set(x, y, z)).isAir()) n++;
        }
        return n;
    }

    private static void cmd(String command) {
        Minecraft.getInstance().getConnection().sendCommand(command);
    }

    private static void say(String msg) {
        cmd("say [grimtest] " + msg);
    }

    private static void log(String msg) {
        InkyClient.LOG.info("[grimtest] {}", msg);
    }
}
