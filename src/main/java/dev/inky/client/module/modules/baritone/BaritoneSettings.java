package dev.inky.client.module.modules.baritone;

import dev.inky.client.baritone.BaritoneBridge;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.core.setting.Setting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

import java.util.ArrayList;
import java.util.List;

/**
 * How Baritone moves, for every job and for Baritone's own # commands. The settings apply whether
 * or not this module is on; each one is written into the Baritone setting of the same meaning
 * when you change it and whenever a job starts.
 */
public class BaritoneSettings extends Module {

    public static BaritoneSettings INSTANCE;

    private record Link(String baritoneName, Setting<?> setting) {}

    private final List<Link> links = new ArrayList<>();

    public final BooleanSetting breakBlocks = link("allowBreak", new BooleanSetting("Break Blocks",
        "Break blocks that are in the way", true));
    public final BooleanSetting placeBlocks = link("allowPlace", new BooleanSetting("Place Blocks",
        "Place blocks to bridge gaps and pillar up", true));
    public final BooleanSetting sprint = link("allowSprint", new BooleanSetting("Sprint",
        "Sprint while walking", true));
    public final BooleanSetting parkour = link("allowParkour", new BooleanSetting("Parkour",
        "Jump across gaps instead of going around or bridging", false));
    public final NumberSetting<Integer> maxFall = link("maxFallHeightNoWater", new NumberSetting<>("Max Fall Height",
        "Highest drop it will take without water, in blocks", 3, 1, 40));
    public final BooleanSetting waterBucket = link("allowWaterBucketFall", new BooleanSetting("Water Bucket Falls",
        "Take long drops by placing water at the bottom", true));
    public final BooleanSetting avoidMobs = link("avoidance", new BooleanSetting("Avoid Mobs",
        "Route around hostile mobs and spawners", false));
    public final BooleanSetting autoTool = link("autoTool", new BooleanSetting("Auto Tool",
        "Switch to the best tool for each block", true));
    public final BooleanSetting useInventory = link("allowInventory", new BooleanSetting("Use Inventory",
        "Move tools and blocks from your inventory to the hotbar when needed", false));
    public final BooleanSetting pickUpDrops = link("mineScanDroppedItems", new BooleanSetting("Pick Up Drops",
        "Collect what it mines before moving on", true));
    public final NumberSetting<Float> reach = link("blockReachDistance", new NumberSetting<>("Reach",
        "How far away it breaks and places blocks", 4.5f, 1f, 6f));
    public final BooleanSetting freeLook = link("freeLook", new BooleanSetting("Free Look",
        "Leave your camera alone while it walks", true));
    public final BooleanSetting renderPath = link("renderPath", new BooleanSetting("Show Path",
        "Draw the planned path in the world", true));
    public final BooleanSetting renderGoal = link("renderGoal", new BooleanSetting("Show Goal",
        "Draw the goal it is heading for", true));
    public final BooleanSetting antiCheat = link("antiCheatCompatibility", new BooleanSetting("Anti-Cheat Friendly",
        "Rotate and act more like a player, for servers with anti-cheat", true));

    public BaritoneSettings() {
        super("BaritoneSettings", "How Baritone moves: breaking, placing, parkour, falls, mobs and path display", Category.BARITONE);
        INSTANCE = this;
    }

    private <T extends Setting<?>> T link(String baritoneName, T setting) {
        register(setting);
        links.add(new Link(baritoneName, setting));
        return setting;
    }

    @Override
    protected void onSettingChanged() {
        if (mc.player != null) push();
    }

    public void push() {
        for (Link link : links) {
            Object value = link.setting() instanceof BooleanSetting b ? b.get() : link.setting().getValue();
            BaritoneBridge.set(link.baritoneName(), value);
        }
    }

    public static void pushAll() {
        if (INSTANCE != null) INSTANCE.push();
    }

    @Override
    public String getInfo() {
        return null;
    }
}
