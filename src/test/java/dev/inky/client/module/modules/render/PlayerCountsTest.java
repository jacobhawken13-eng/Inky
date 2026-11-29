package dev.inky.client.module.modules.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlayerCountsTest {

    @Test
    void aNetworkIsNotHiddenPlayers() {
        // The Donut SMP case from the report: 17267 in the server list, 86 in the tab list.
        PlayerCounts.Verdict v = PlayerCounts.compare(17267, 86);
        assertEquals(PlayerCounts.Kind.NETWORK, v.kind());
        assertEquals(17181, v.gap());
    }

    @Test
    void aFewMissingOnASmallServerAreHidden() {
        assertEquals(PlayerCounts.Kind.HIDDEN, PlayerCounts.compare(23, 21).kind());
        assertEquals(PlayerCounts.Kind.HIDDEN, PlayerCounts.compare(4, 3).kind());
        assertEquals(PlayerCounts.Kind.AGREE, PlayerCounts.compare(21, 21).kind());
        assertEquals(PlayerCounts.Kind.AGREE, PlayerCounts.compare(20, 21).kind());
    }

    @Test
    void manyMissingIsANetworkEvenWhenSmall() {
        assertEquals(PlayerCounts.Kind.NETWORK, PlayerCounts.compare(40, 10).kind());
        assertEquals(PlayerCounts.Kind.NETWORK, PlayerCounts.compare(200, 150).kind());
    }

    @Test
    void readsHeaderCounts() {
        assertEquals(17300, PlayerCounts.headerCount("Donut SMP\n17.3K Players"));
        assertEquals(120, PlayerCounts.headerCount("Online: 120"));
        assertEquals(17267, PlayerCounts.headerCount("17,267 players online"));
        assertEquals(52, PlayerCounts.headerCount("Players 52/200"));
        assertEquals(-1, PlayerCounts.headerCount("Welcome to the server"));
    }

    @Test
    void shortCounts() {
        assertEquals("17.3k", PlayerCounts.shortCount(17267));
        assertEquals("950", PlayerCounts.shortCount(950));
    }
}
