package dev.inky.client.browser;

import dev.inky.client.InkyClient;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Blocks ads and trackers in the schematic browser.
 *
 * <p>Every request a page makes goes past {@link #blocks} before Chromium sends it
 * (WebBrowser's request handler). A request to a domain on the list, or any subdomain of one, is
 * cancelled, so the ad never downloads: pages load faster and the ad networks' scripts never run.
 * The list is StevenBlack's unified hosts file, about 76 000 ad, tracker and malware domains, kept
 * in {@code inky-browser/blocklist.txt} and fetched again once a week; until the first fetch a short
 * built-in list of the big ad networks is used.
 *
 * <p>Only what a page pulls in is blocked, never the page you go to yourself, and never the
 * schematic sites' own domains, so a download or a site's own check can not be broken by the list.
 * After a page loads, {@link #HIDE_CSS} hides the boxes the missing ads leave empty.
 */
public final class AdBlocker {

    private static final String LIST_URL = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts";
    private static final Duration REFRESH = Duration.ofDays(7);

    /** Never blocked, whatever the list says: the sites this browser is for, and what they need. */
    private static final Set<String> ALLOWED = Set.of(
        "planetminecraft.com", "minecraft-schematics.com", "schemat.io", "storage.schemat.io",
        "cloudflare.com", "challenges.cloudflare.com", "duckduckgo.com");

    /** The big ad networks, for before the full list has been fetched. */
    private static final String[] BUILT_IN = {
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com", "googletagservices.com",
        "google-analytics.com", "googletagmanager.com", "adnxs.com", "adsrvr.org", "amazon-adsystem.com", "taboola.com",
        "outbrain.com", "criteo.com", "criteo.net", "pubmatic.com", "rubiconproject.com", "openx.net", "casalemedia.com",
        "33across.com", "sharethrough.com", "media.net", "moatads.com", "scorecardresearch.com", "quantserve.com",
        "adform.net", "smartadserver.com", "yieldmo.com", "teads.tv", "sovrn.com", "lijit.com", "indexww.com",
        "venatus.com", "venatusmedia.com", "playwire.com", "nitropay.com", "ezoic.net", "ezojs.com", "mediavine.com",
        "adthrive.com", "raptive.com", "freestar.com", "pbxai.com", "confiant-integrations.net", "adsafeprotected.com",
        "doubleverify.com", "zemanta.com", "revcontent.com", "mgid.com", "adskeeper.com", "propellerads.com",
        "popads.net", "popcash.net", "exoclick.com", "hotjar.com", "clarity.ms", "facebook.net", "ads-twitter.com",
    };

    /** Hides the empty slots blocked ads leave, and the frames around them. */
    public static final String HIDE_CSS = String.join(",",
        "ins.adsbygoogle", "iframe[src*='doubleclick']", "iframe[src*='googlesyndication']", "iframe[id^='google_ads']",
        "div[id^='div-gpt-ad']", "div[id^='google_ads']", "[id^='taboola']", "[class*='taboola']", ".OUTBRAIN", "[data-ad-slot]",
        "[data-google-query-id]", "[aria-label='Advertisement']", ".adsbox", ".ad-slot", ".ad-container", ".advertisement",
        "[id^='nitropay']", "[id^='venatus']", "[class^='vm-placement']", "[data-freestar-ad]")
        + "{display:none!important;visibility:hidden!important;height:0!important;min-height:0!important}";

    /**
     * Each site's own empty ad slots, which only make sense on that site: an id like "prefooter"
     * holds an ad on Planet Minecraft and could be real content anywhere else.
     */
    private static final java.util.Map<String, String> SITE_CSS = java.util.Map.of(
        "planetminecraft.com", "#ultra_wide,#instream-video,#prefooter,.responsive728-wrap");

    /** The rules for a page: the general ones, and the page's site's own. */
    public static String cssFor(String url) {
        String host = url == null ? null : host(url);
        String extra = "";
        if (host != null) {
            for (var e : SITE_CSS.entrySet()) {
                if (host.equals(e.getKey()) || host.endsWith("." + e.getKey())) extra = e.getValue() + "{display:none!important}";
            }
        }
        return HIDE_CSS + extra;
    }

    private static volatile Set<String> blocked = Set.of(BUILT_IN);
    private static volatile boolean enabled = true;
    private static final AtomicInteger blockedOnPage = new AtomicInteger();
    private static boolean started;

    private AdBlocker() {}

    private static Path home() {
        return FabricLoader.getInstance().getGameDir().resolve("inky-browser");
    }

    /** Loads the list (and the on/off choice), and fetches a fresh list in the background when it is old. */
    public static synchronized void start() {
        if (started) return;
        started = true;
        Path settings = home().resolve("adblock.txt");
        try {
            if (Files.exists(settings)) enabled = !Files.readString(settings).trim().equals("off");
        } catch (IOException ignored) {
            // Keep the default: on.
        }
        Thread t = new Thread(AdBlocker::loadList, "Inky ad block list");
        t.setDaemon(true);
        t.start();
    }

    private static void loadList() {
        Path file = home().resolve("blocklist.txt");
        try {
            boolean stale = !Files.exists(file)
                || Files.getLastModifiedTime(file).toInstant().isBefore(java.time.Instant.now().minus(REFRESH));
            if (Files.exists(file)) use(Files.readString(file, StandardCharsets.UTF_8), "saved");
            if (stale) {
                HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
                HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(LIST_URL)).timeout(Duration.ofSeconds(60)).build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (response.statusCode() == 200 && response.body().length() > 10_000) {
                    Files.createDirectories(file.getParent());
                    Files.writeString(file, response.body(), StandardCharsets.UTF_8);
                    use(response.body(), "fresh");
                }
            }
        } catch (Exception e) {
            InkyClient.LOG.warn("[adblock] could not get the block list; using {} domains", blocked.size(), e);
        }
    }

    /** Reads a hosts file: lines of "0.0.0.0 domain", with comments and the local names skipped. */
    private static void use(String hosts, String which) {
        Set<String> out = new HashSet<>(90_000);
        for (String b : BUILT_IN) out.add(b);
        for (String line : hosts.split("\n")) {
            int hash = line.indexOf('#');
            if (hash >= 0) line = line.substring(0, hash);
            line = line.trim();
            if (line.isEmpty()) continue;
            String[] parts = line.split("\\s+");
            if (parts.length < 2 || !(parts[0].equals("0.0.0.0") || parts[0].equals("127.0.0.1"))) continue;
            String domain = parts[1].toLowerCase(Locale.ROOT);
            if (domain.equals("localhost") || domain.equals("0.0.0.0") || domain.startsWith("local")) continue;
            out.add(domain);
        }
        blocked = out;
        InkyClient.LOG.info("[adblock] {} list: {} domains", which, out.size());
    }

    public static boolean enabled() { return enabled; }

    public static void setEnabled(boolean on) {
        enabled = on;
        try {
            Files.createDirectories(home());
            Files.writeString(home().resolve("adblock.txt"), on ? "on" : "off");
        } catch (IOException ignored) {
            // The choice still holds for this session.
        }
    }

    /** Requests blocked since the last page started loading. */
    public static int blockedOnPage() { return blockedOnPage.get(); }
    public static void pageStarted() { blockedOnPage.set(0); }
    public static int listSize() { return blocked.size(); }

    /**
     * True when this request should not go out: not the page itself, not one of the allowed
     * sites, and to a listed domain or a subdomain of one.
     */
    public static boolean blocks(String url, boolean isPageItself) {
        if (!enabled || isPageItself || url == null) return false;
        String host = host(url);
        if (host == null || allowed(host)) return false;
        Set<String> list = blocked;
        // The host and every domain above it: ads.x.doubleclick.net, x.doubleclick.net, doubleclick.net.
        for (String h = host; ; ) {
            if (list.contains(h)) {
                blockedOnPage.incrementAndGet();
                return true;
            }
            int dot = h.indexOf('.');
            if (dot < 0 || h.indexOf('.', dot + 1) < 0) return false; // stop at the registrable domain
            h = h.substring(dot + 1);
        }
    }

    private static boolean allowed(String host) {
        for (String a : ALLOWED) {
            if (host.equals(a) || host.endsWith("." + a)) return true;
        }
        return false;
    }

    static String host(String url) {
        int scheme = url.indexOf("://");
        if (scheme < 0) return null;
        String rest = url.substring(scheme + 3);
        // The authority runs up to the path, query or fragment; any login before an @ is not the host.
        int authorityEnd = rest.length();
        for (char c : new char[] {'/', '?', '#'}) {
            int i = rest.indexOf(c);
            if (i >= 0 && i < authorityEnd) authorityEnd = i;
        }
        String authority = rest.substring(0, authorityEnd);
        authority = authority.substring(authority.lastIndexOf('@') + 1);
        int colon = authority.indexOf(':');
        String host = (colon >= 0 ? authority.substring(0, colon) : authority).toLowerCase(Locale.ROOT);
        return host.isEmpty() ? null : host;
    }

    /** For tests: replace the list. */
    static void useForTest(Set<String> domains) {
        blocked = Set.copyOf(domains);
    }
}
