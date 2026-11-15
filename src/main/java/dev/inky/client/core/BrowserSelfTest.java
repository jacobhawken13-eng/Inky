package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.browser.WebBrowser;
import dev.inky.client.schematic.SchematicLibrary;
import dev.inky.client.ui.SchematicBrowserScreen;
import net.minecraft.client.Minecraft;

/**
 * Development aid, off unless launched with {@code -Dinky.testBrowser=true} (no server needed).
 *
 * <p>Opens the schematic browser from the title screen, waits for Chromium (downloading it the first
 * time), loads each schematic site and takes a screenshot of it, then opens a schematic's file
 * address and checks it arrives in the schematics folder. Logs with {@code [browsertest]} and
 * closes the game.
 */
public final class BrowserSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testBrowser");
    private static final String FILE = System.getProperty("inky.testBrowserFile", "");
    private static final String[] PAGES = {
        "https://www.planetminecraft.com/projects/tag/schematics/",
        "https://www.minecraft-schematics.com/",
        "https://schemat.io/schematics",
    };
    private static int ticks, readyAt = -1, step;
    private static long filesBefore;
    private static String addressBefore;

    private BrowserSelfTest() {}

    /** Planet Minecraft: which wheel events scroll, then a real click on Download Schematic. */
    private static void pmc(Minecraft mc, int since) {
        WebBrowser.debug = true;
        String project = "https://www.planetminecraft.com/project/azure-fountain-free-download/";
        if (since == 20) SchematicBrowserScreen.debugGo(project);
        int[][] variants = {
            {java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1},
            {java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, -1},
            {java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 100, 1},
            {java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 100, -1},
            {java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, 120},
            {java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, -120},
            {java.awt.event.MouseWheelEvent.WHEEL_BLOCK_SCROLL, 1, 1},
            {java.awt.event.MouseWheelEvent.WHEEL_BLOCK_SCROLL, 1, -1},
        };
        for (int v = 0; v < variants.length; v++) {
            int at = 260 + v * 20;
            final int n = v;
            if (since == at) SchematicBrowserScreen.debugWheel(600, 400, variants[v][0], variants[v][1], variants[v][2]);
            if (since == at + 15) SchematicBrowserScreen.debugScript("console.log('[inky] wheel variant " + n + " (type " + variants[v][0]
                + ", amount " + variants[v][1] + ", rotation " + variants[v][2] + ") scrollY '+window.scrollY)");
        }
        int after = since - (260 + variants.length * 20);
        if (after == 10) {
            // The game's own wheel handler now: three notches down from the top.
            SchematicBrowserScreen.debugScript("window.scrollTo(0,0);");
        }
        if (after == 20 && mc.gui.screen() instanceof SchematicBrowserScreen screen) {
            for (int i = 0; i < 3; i++) screen.mouseScrolled(screen.width / 2.0, screen.height / 2.0, 0, -1);
        }
        if (after == 28) SchematicBrowserScreen.debugScript("console.log('[inky] after 3 wheel notches down: scrollY '+window.scrollY);"
            + "var a=[].slice.call(document.querySelectorAll('a')).filter(function(e){return /download schematic/i.test(e.innerText||'')})[0];"
            + "if(a)a.scrollIntoView({block:'center'});");
        if (after == 40) {
            // Where the button is, in page pixels, for a real click.
            SchematicBrowserScreen.debugScript("var a=[].slice.call(document.querySelectorAll('a')).filter(function(e){return /download schematic/i.test(e.innerText||'')})[0];"
                + "if(a){var r=a.getBoundingClientRect();console.log('[inky] button at '+Math.round(r.left+r.width/2)+' '+Math.round(r.top+r.height/2));}");
        }
        if (after == 60 && buttonX >= 0) SchematicBrowserScreen.debugClick(buttonX, buttonY);
        if (after == 260) {
            // Step two on Planet Minecraft: "Continue to download".
            buttonX = buttonY = -1;
            SchematicBrowserScreen.debugScript("var a=[].slice.call(document.querySelectorAll('a,button')).filter(function(e){return /continue to download/i.test(e.innerText||'')})[0];"
                + "if(a){a.scrollIntoView({block:'center'});setTimeout(function(){var r=a.getBoundingClientRect();"
                + "console.log('[inky] continue href='+(a.getAttribute('href')||'')+' target='+(a.getAttribute('target')||''));"
                + "console.log('[inky] button at '+Math.round(r.left+r.width/2)+' '+Math.round(r.top+r.height/2));},300);}");
        }
        if (after == 300 && buttonX >= 0) SchematicBrowserScreen.debugClick(buttonX, buttonY);
        if (after == 400) {
            net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                msg -> InkyClient.LOG.info("[browsertest] screenshot after the download click: {}", msg.getString()));
        }
        if (after == 420) {
            InkyClient.LOG.info("[browsertest] last download: {}", SchematicBrowserScreen.debugLastDownload());
            InkyClient.LOG.info("[browsertest] done");
            mc.stop();
        }
    }

    /** The button's page position, read back from the page's console. */
    public static volatile int buttonX = -1, buttonY = -1;

    public static void tick(Minecraft mc) {
        if (!ENABLED) return;
        ticks++;
        if (ticks == 40) {
            mc.gui.setScreen(new SchematicBrowserScreen(null));
            filesBefore = SchematicLibrary.list().size();
            InkyClient.LOG.info("[browsertest] opened the browser; {} schematics in the folder", filesBefore);
        }
        if (ticks < 40) return;
        if (readyAt < 0) {
            if (ticks % 200 == 0) InkyClient.LOG.info("[browsertest] {} ({}%)", WebBrowser.status(), Math.round(WebBrowser.percent()));
            if (WebBrowser.state() == WebBrowser.State.READY) {
                readyAt = ticks;
                InkyClient.LOG.info("[browsertest] Chromium is ready after {} s", (ticks - 40) / 20);
            } else if (WebBrowser.state() == WebBrowser.State.FAILED) {
                InkyClient.LOG.info("[browsertest] FAIL {}", WebBrowser.status());
                mc.stop();
            } else if (ticks > 40 + 20 * 60 * 8) {
                InkyClient.LOG.info("[browsertest] FAIL Chromium did not start within 8 minutes");
                mc.stop();
            }
            return;
        }
        int since = ticks - readyAt;
        if (Boolean.getBoolean("inky.testPmc")) { pmc(mc, since); return; }
        // Each page gets 12 seconds to load before its screenshot.
        if (step < PAGES.length) {
            if (since == step * 260 + 20) SchematicBrowserScreen.debugGo(PAGES[step]);
            if (since == step * 260 + 240 && step <= 1) {
                // Which empty, ad-sized boxes are left on the page?
                SchematicBrowserScreen.debugScript("document.querySelectorAll('div,section,aside,ins').forEach(function(e){var r=e.getBoundingClientRect();"
                    + "if(r.width>=250&&r.height>=50&&r.height<=700&&!(e.innerText||'').trim()&&e.querySelectorAll('img').length==0)"
                    + "console.log('[inky] empty '+e.tagName+' id='+e.id+' class='+e.className+' '+Math.round(r.width)+'x'+Math.round(r.height)"
                    + "+' parent id='+(e.parentElement?e.parentElement.id:'')+' parent class='+(e.parentElement?e.parentElement.className:''));});");
            }
            if (since == step * 260 + 260) {
                final int which = step;
                InkyClient.LOG.info("[browsertest] page {}: title \"{}\", ads blocked {} (list of {} domains)", PAGES[which],
                    SchematicBrowserScreen.debugTitle(), dev.inky.client.browser.AdBlocker.blockedOnPage(), dev.inky.client.browser.AdBlocker.listSize());
                net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                    msg -> InkyClient.LOG.info("[browsertest] screenshot of {}: {}", PAGES[which], msg.getString()));
                step++;
            }
            return;
        }
        int after = since - PAGES.length * 260;
        // Typing: a search page with its box focused, a word, then Enter.
        if (after == 20) SchematicBrowserScreen.debugGo("https://duckduckgo.com/");
        if (after == 140 && mc.gui.screen() instanceof SchematicBrowserScreen screen) {
            addressBefore = SchematicBrowserScreen.debugAddress();
            for (char c : "minecraft house schematic".toCharArray()) screen.charTyped(new net.minecraft.client.input.CharacterEvent(c));
            screen.keyPressed(new net.minecraft.client.input.KeyEvent(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, 0x1C, 0));
            screen.keyReleased(new net.minecraft.client.input.KeyEvent(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, 0x1C, 0));
        }
        if (after == 260) {
            String now = SchematicBrowserScreen.debugAddress();
            InkyClient.LOG.info("[browsertest] typing: {} -> {}", addressBefore, now);
            InkyClient.LOG.info("[browsertest] {}", now != null && now.contains("q=minecraft") ? "PASS typing and Enter reached the page" : "FAIL the search did not go through");
            net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                msg -> InkyClient.LOG.info("[browsertest] screenshot of the search: {}", msg.getString()));
        }
        after -= 280;
        if (after == 20 && !FILE.isEmpty()) {
            InkyClient.LOG.info("[browsertest] opening a schematic file address to download it");
            SchematicBrowserScreen.debugGo(FILE);
        }
        if (after == 300) {
            long now = SchematicLibrary.list().size();
            InkyClient.LOG.info("[browsertest] last download: {}", SchematicBrowserScreen.debugLastDownload());
            InkyClient.LOG.info("[browsertest] {}", FILE.isEmpty() ? "no file address given, download not tried"
                : now > filesBefore ? "PASS the download is in the schematics folder (" + filesBefore + " -> " + now + ")"
                : "FAIL no new schematic in the folder");
            InkyClient.LOG.info("[browsertest] done");
            mc.stop();
        }
    }
}
