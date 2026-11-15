package dev.inky.client.browser;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class AdBlockerTest {

    @Test
    void blocksListedDomainsAndTheirSubdomains() {
        AdBlocker.useForTest(Set.of("doubleclick.net", "ads.example.com"));
        assertTrue(AdBlocker.blocks("https://doubleclick.net/x.js", false));
        assertTrue(AdBlocker.blocks("https://securepubads.g.doubleclick.net/tag/js/gpt.js?x=1", false));
        assertTrue(AdBlocker.blocks("https://ads.example.com:8443/banner.png", false));
        // A sibling of a listed subdomain is someone else.
        assertFalse(AdBlocker.blocks("https://www.example.com/page.css", false));
        assertFalse(AdBlocker.blocks("https://notdoubleclick.net/x.js", false));
    }

    @Test
    void neverBlocksThePageItselfOrTheSchematicSites() {
        AdBlocker.useForTest(Set.of("planetminecraft.com", "tracker.test"));
        assertFalse(AdBlocker.blocks("https://www.planetminecraft.com/project/x/download/schematic/", false), "an allowed site");
        assertFalse(AdBlocker.blocks("https://tracker.test/", true), "a page you go to yourself");
        assertTrue(AdBlocker.blocks("https://tracker.test/pixel.gif", false));
    }

    @Test
    void readsHostsFromUrls() {
        assertEquals("a.b.com", AdBlocker.host("https://A.B.com/path?q#f"));
        assertEquals("host.net", AdBlocker.host("http://user:pw@host.net:80/"));
        assertNull(AdBlocker.host("about:blank"));
    }
}
