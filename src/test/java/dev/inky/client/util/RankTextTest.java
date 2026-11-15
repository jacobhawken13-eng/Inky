package dev.inky.client.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RankTextTest {

    @Test
    void readsPlainRanks() {
        assertEquals("Admin", RankText.rank("[Admin] ", "Steve"));
        assertEquals("T-mod", RankText.rank("§c§lT-MOD §7| ", "Steve"));
        assertEquals("Owner", RankText.rank("OWNER Steve", "Steve"));
        assertEquals("Trial mod", RankText.rank("Trial Mod ", "Steve"));
        assertEquals("Helper", RankText.rank("helper_team", "Steve"));
    }

    @Test
    void readsFancyLetters() {
        assertEquals("Admin", RankText.rank("\u1d00\u1d05\u1d0d\u026a\u0274 ", "Steve"));        // small capitals
        assertEquals("Mod", RankText.rank("\uff2d\uff4f\uff44 ", "Steve"));                       // full-width
        assertEquals("Staff", RankText.rank("\ud835\udc12\ud835\udc2d\ud835\udc1a\ud835\udc1f\ud835\udc1f", "Steve")); // bold maths letters
    }

    @Test
    void ignoresNamesAndOtherWords() {
        assertNull(RankText.rank("Modern_Steve", "Modern_Steve"));
        assertNull(RankText.rank("[VIP] ", "Steve"));
        assertNull(RankText.rank("Model builder", "Steve"));
        assertNull(RankText.rank("[Member] ", "Steve"));
    }
}
