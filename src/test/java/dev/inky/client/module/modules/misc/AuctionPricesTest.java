package dev.inky.client.module.modules.misc;

import dev.inky.client.module.modules.misc.AuctionPrices.Listing;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AuctionPricesTest {

    @Test
    void readsPricesInTheCommonFormats() {
        assertEquals(1500, AuctionPrices.price(List.of("Price: $1.5K")));
        assertEquals(250_000, AuctionPrices.price(List.of("Buy it now: 250,000")));
        assertEquals(2_400_000, AuctionPrices.price(List.of("Seller: Steve", "Price » $2.4M", "Expires: 2d 3h")));
        assertEquals(900, AuctionPrices.price(List.of("Some item", "$900")));
        assertEquals(1e9, AuctionPrices.price(List.of("Cost: 1b")));
        assertEquals(-1, AuctionPrices.price(List.of("A sword", "Expires in 23h")));
    }

    @Test
    void readsSmallCapitals() {
        // Donut SMP writes its menus in small capitals.
        assertEquals(40_000, AuctionPrices.price(List.of("ᴘʀɪᴄᴇ: $40ᴋ")));
        assertEquals("price: $40k", AuctionPrices.fold("ᴘʀɪᴄᴇ: $40ᴋ"));
    }

    @Test
    void aLabelledPriceBeatsOtherDollarAmounts() {
        assertEquals(5000, AuctionPrices.price(List.of("Worth $100 each", "Price: $5K")));
    }

    @Test
    void readsTheSellerInItsOwnCase() {
        assertEquals("Notch_99", AuctionPrices.seller(List.of("Price: $5K", "Seller: Notch_99")));
        assertEquals("", AuctionPrices.seller(List.of("Price: $5K")));
    }

    @Test
    void recognisesAuctionScreens() {
        assertTrue(AuctionPrices.isAuctionTitle("Auction House"));
        assertTrue(AuctionPrices.isAuctionTitle("ᴀᴜᴄᴛɪᴏɴ (Page 2)"));
        assertTrue(AuctionPrices.isAuctionTitle("AH - Page 1"));
        assertTrue(AuctionPrices.isAuctionTitle("/ah"));
        assertFalse(AuctionPrices.isAuctionTitle("Large Chest"));
        assertFalse(AuctionPrices.isAuctionTitle("Shulker Box"));
        assertFalse(AuctionPrices.isAuctionTitle("Ahead"));
    }

    @Test
    void formatsMoney() {
        assertEquals("$1.5M", AuctionPrices.money(1_500_000));
        assertEquals("$250K", AuctionPrices.money(250_000));
        assertEquals("$1.5K", AuctionPrices.money(1500));
        assertEquals("$900", AuctionPrices.money(900));
    }

    @Test
    void ranksTheMostExpensiveAndTheEasiestMoney() {
        List<Listing> l = List.of(
            new Listing("minecraft:netherite_sword", "Netherite Sword", 1, 5_000_000, "a"),
            new Listing("minecraft:diamond", "Diamond", 64, 640_000, "b"),       // 10K each
            new Listing("minecraft:diamond", "Diamond", 1, 12_000, "c"),
            new Listing("minecraft:diamond", "Diamond", 32, 288_000, "d"),       // 9K each
            new Listing("minecraft:sugar_cane", "Sugar Cane", 64, 6_400, "e"),   // 100 each
            new Listing("minecraft:dragon_egg", "Dragon Egg", 1, 90_000_000, "f"));
        List<Listing> top = AuctionPrices.mostExpensive(l, 3);
        assertEquals("minecraft:dragon_egg", top.get(0).itemId());
        assertEquals("minecraft:netherite_sword", top.get(1).itemId());

        List<AuctionPrices.EasyMoney> easy = AuctionPrices.easyMoney(l, 10);
        assertEquals("minecraft:diamond", easy.get(0).stats().itemId(), "diamonds beat cane, which has only one listing");
        assertEquals(9_000, easy.get(0).stats().rate(), 0.01, "the going rate is the cheap end, not one hopeful listing");
        assertEquals(3, easy.get(0).stats().listings());
        assertTrue(easy.stream().noneMatch(e -> e.stats().itemId().equals("minecraft:dragon_egg")), "no guide for a dragon egg");
        assertTrue(easy.get(0).guide().findable());
        assertTrue(easy.get(0).guide().blocks().contains("deepslate_diamond_ore"));
    }

    @Test
    void junkAtThePriceCapAndJokePricesAreLeftOut() {
        // What Donut SMP's /ah showed: steak, sticks and cobblestone at $1T, the most it allows.
        List<Listing> l = new java.util.ArrayList<>(List.of(
            new Listing("minecraft:cooked_beef", "Steak", 42, 1e12, "a"),
            new Listing("minecraft:tnt", "TNT", 3, 1e12, "b"),
            new Listing("minecraft:stick", "Stick", 2, 1e12, "c"),
            new Listing("minecraft:porkchop", "Raw Porkchop", 2, 1e12, "d"),
            new Listing("minecraft:beacon", "Beacon", 1, 9_000_000, "e"),
            new Listing("minecraft:bone", "Bone", 64, 6_400, "f"),
            new Listing("minecraft:bone", "Bone", 64, 5_000, "g"),
            new Listing("minecraft:bone", "Bone", 64, 7_000, "h"),
            new Listing("minecraft:bone", "Bone", 2, 25_000_000, "i"))); // a joke price among real ones
        AuctionPrices.Cleaned c = AuctionPrices.clean(l);
        assertEquals(1e12, c.cap());
        assertEquals(4, c.atCap());
        assertEquals(1, c.outliers());
        assertEquals("minecraft:beacon", AuctionPrices.mostExpensive(l, 1).get(0).itemId());

        List<AuctionPrices.EasyMoney> easy = AuctionPrices.easyMoney(l, 10);
        assertEquals(1, easy.size(), "porkchop is gone with the cap; bone stays: " + easy);
        assertEquals("minecraft:bone", easy.get(0).stats().itemId());
        assertEquals(5_000 / 64.0, easy.get(0).stats().rate(), 0.01);
    }

    @Test
    void aSingleTopPriceIsNotACap() {
        List<Listing> l = List.of(new Listing("minecraft:elytra", "Elytra", 1, 12e6, "a"),
            new Listing("minecraft:diamond", "Diamond", 1, 10_000, "b"));
        assertEquals(-1, AuctionPrices.clean(l).cap());
        assertEquals(2, AuctionPrices.clean(l).kept().size());
    }

    @Test
    void remembersWhichLineThePriceCameFrom() {
        assertEquals("Price: $5K", AuctionPrices.priceSource(List.of("Worth $100 each", "  Price: $5K")));
        assertEquals("$900", AuctionPrices.priceSource(List.of("A thing", "$900")));
    }

    @Test
    void guidesCoverFamilies() {
        assertNotNull(ObtainGuide.of("minecraft:cherry_log"));
        assertEquals(List.of("sheep"), ObtainGuide.of("minecraft:lime_wool").entities());
        assertNull(ObtainGuide.of("minecraft:command_block"));
    }
}
