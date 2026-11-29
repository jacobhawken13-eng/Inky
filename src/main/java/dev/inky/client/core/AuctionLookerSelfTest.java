package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.misc.AuctionLooker;
import dev.inky.client.module.modules.misc.AuctionPrices;
import dev.inky.client.module.modules.render.Search;
import dev.inky.client.ui.AuctionScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/**
 * Development aid, off unless launched with {@code -Dinky.testAuction=true} into any world.
 *
 * <p>Opens a made-up auction page on the client alone (a six-row chest titled like Donut SMP's,
 * its items priced in their lore in several formats, small capitals included), checks every
 * listing is read, then shows the side panel, both views of the auction looker and Find on the
 * best easy-money item, taking a screenshot of each. Logs with {@code [ahtest]} and closes the game.
 */
public final class AuctionLookerSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testAuction");
    private static int ticks;
    private static int expected;

    private AuctionLookerSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null) return;
        switch (++ticks) {
            case 160 -> {
                InkyClient.MODULE_MANAGER.getByName("AuctionLooker").enable();
                SimpleContainer box = new SimpleContainer(54);
                List<ItemStack> items = page();
                expected = items.size();
                for (int i = 0; i < items.size(); i++) box.setItem(i, items.get(i));
                for (int i = 45; i < 54; i++) box.setItem(i, new ItemStack(Items.GLASS_PANE)); // the page's nav bar
                ChestMenu menu = ChestMenu.sixRows(9_999, mc.player.getInventory(), box);
                mc.player.containerMenu = menu;
                mc.gui.setScreen(new ContainerScreen(menu, mc.player.getInventory(), Component.literal("ᴀᴜᴄᴛɪᴏɴ (Page 1)")));
            }
            case 190 -> {
                AuctionLooker looker = AuctionLooker.INSTANCE;
                int read = looker.listings().size();
                InkyClient.LOG.info("[ahtest] {}", read == expected
                    ? "PASS read all " + read + " listings"
                    : "FAIL read " + read + " of " + expected + " listings");
                var top = AuctionPrices.mostExpensive(looker.listings(), 3);
                InkyClient.LOG.info("[ahtest] most expensive: {}", top);
                InkyClient.LOG.info("[ahtest] {}", top.get(0).itemId().equals("minecraft:elytra")
                    ? "PASS the $1T junk is left out; the top is the real elytra (" + AuctionPrices.clean(looker.listings()) .atCap() + " at the cap)"
                    : "FAIL junk tops the list: " + top.get(0));
                InkyClient.LOG.info("[ahtest] {}", AuctionScreen.describe(looker));
                grab(mc, "page with panel");
            }
            case 200 -> mc.gui.setScreen(new AuctionScreen().view(1));
            case 225 -> grab(mc, "easy money");
            case 230 -> {
                AuctionLooker looker = AuctionLooker.INSTANCE;
                var best = AuctionPrices.easyMoney(looker.listings(), 20).stream().filter(e -> !e.guide().blocks().isEmpty()).findFirst().orElseThrow();
                looker.toggleFind(best.guide());
                boolean searching = Search.INSTANCE.isEnabled() && best.guide().blocks().stream()
                    .allMatch(id -> Search.INSTANCE.customBlocks().keySet().stream()
                        .anyMatch(b -> net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(b).getPath().equals(id)));
                InkyClient.LOG.info("[ahtest] {}", searching
                    ? "PASS Find put " + best.guide().blocks() + " on Search for " + best.stats().itemId()
                    : "FAIL Find did not set up Search for " + best.guide());
            }
            case 250 -> grab(mc, "finding");
            case 255 -> mc.gui.setScreen(new AuctionScreen().view(0));
            case 280 -> grab(mc, "most expensive");
            case 285 -> {
                AuctionLooker looker = AuctionLooker.INSTANCE;
                looker.stopFinding();
                InkyClient.LOG.info("[ahtest] {}", Search.INSTANCE.customBlocks().keySet().stream()
                        .noneMatch(b -> net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(b).getPath().contains("diamond_ore"))
                    ? "PASS stopping took its blocks off Search again" : "FAIL blocks were left on Search");
                mc.gui.setScreen(null);
                InkyClient.LOG.info("[ahtest] done");
                mc.stop();
            }
            default -> { }
        }
    }

    private static List<ItemStack> page() {
        List<ItemStack> out = new ArrayList<>();
        out.add(item(Items.ELYTRA, 1, "Price: $12M", "Seller: SkyKing"));
        out.add(item(Items.BEACON, 1, "ᴘʀɪᴄᴇ: $8ᴍ", "ꜱᴇʟʟᴇʀ: Notch_99"));
        out.add(item(Items.NETHERITE_SWORD, 1, "Price » $5M", "Seller: blade"));
        out.add(item(Items.SPAWNER, 1, "Price: $3.5M", "Seller: farmer"));
        out.add(item(Items.ENCHANTED_GOLDEN_APPLE, 1, "Buy it now: 2,000,000", "Seller: gapple"));
        out.add(item(Items.DIAMOND, 64, "Price: $640K", "Seller: miner1"));
        out.add(item(Items.DIAMOND, 32, "Price: $300K", "Seller: miner2"));
        out.add(item(Items.ANCIENT_DEBRIS, 4, "Price: $400K", "Seller: nether"));
        out.add(item(Items.BLAZE_ROD, 64, "ᴘʀɪᴄᴇ: $200ᴋ", "ꜱᴇʟʟᴇʀ: blazer"));
        out.add(item(Items.SHULKER_SHELL, 16, "Price: $160K", "Seller: endy"));
        out.add(item(Items.TOTEM_OF_UNDYING, 1, "Price: $150K", "Seller: raid"));
        out.add(item(Items.ENDER_PEARL, 16, "Price: $48K", "Seller: pearl"));
        out.add(item(Items.IRON_INGOT, 64, "Price: $32K", "Seller: golem"));
        out.add(item(Items.SUGAR_CANE, 64, "Price: $6.4K", "Seller: cane"));
        out.add(item(Items.GUNPOWDER, 64, "Price: $25K", "Seller: boom"));
        out.add(item(Items.SLIME_BALL, 32, "Price: $40K", "Seller: bouncy"));
        // Junk listed at the most the server allows, as on Donut SMP: must not top the lists.
        out.add(item(Items.COOKED_BEEF, 42, "Price: $1T", "Seller: troll1"));
        out.add(item(Items.STICK, 2, "Price: $1T", "Seller: troll2"));
        out.add(item(Items.COBBLESTONE, 5, "Price: $1T", "Seller: troll3"));
        out.add(item(Items.PORKCHOP, 2, "Price: $1T", "Seller: troll4"));
        return out;
    }

    private static ItemStack item(Item item, int count, String price, String seller) {
        ItemStack s = new ItemStack(item, count);
        s.set(DataComponents.LORE, new ItemLore(List.of(Component.literal(""), Component.literal(price),
            Component.literal(seller), Component.literal("Expires: 1d 4h"))));
        return s;
    }

    private static void grab(Minecraft mc, String label) {
        Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
            msg -> InkyClient.LOG.info("[ahtest] {}: {}", label, msg.getString()));
    }
}
