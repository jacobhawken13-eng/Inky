package dev.inky.client.browser;

import dev.inky.client.InkyClient;
import dev.inky.client.schematic.SchematicLibrary;
import dev.inky.client.schematic.SchematicReader;
import me.friwi.jcefmaven.CefAppBuilder;
import me.friwi.jcefmaven.EnumProgress;
import me.friwi.jcefmaven.MavenCefAppHandlerAdapter;
import net.fabricmc.loader.api.FabricLoader;
import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.CefSettings;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.browser.InkyOsrBrowser;
import org.cef.callback.CefBeforeDownloadCallback;
import org.cef.callback.CefDownloadItem;
import org.cef.callback.CefDownloadItemCallback;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefDownloadHandlerAdapter;
import org.cef.handler.CefLifeSpanHandlerAdapter;
import org.cef.handler.CefLoadHandlerAdapter;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Chromium, for the schematic browser: installed on first use, started once, shared by every
 * browser screen after that.
 *
 * <p>jcefmaven fetches Chromium for this platform (about 150 MB) into {@code .minecraft/inky-browser}
 * the first time, then starts it with windowless rendering, which is what lets the game draw the
 * pages itself (InkyOsrBrowser). Cookies and logins are kept between sessions, so signing in to a
 * site once is enough.
 *
 * <p>Every download goes straight to the schematics folder without asking. A zip is unpacked
 * there, keeping only the schematic files in it, so a download is ready to place the moment it
 * finishes.
 */
public final class WebBrowser {

    public enum State { NOT_STARTED, INSTALLING, READY, FAILED }

    private static volatile State state = State.NOT_STARTED;
    private static volatile String status = "";
    private static volatile float percent = -1;
    private static CefApp app;
    /** Set when the game stops, for a start still under way to shut itself down. */
    private static volatile boolean stopping;
    private static CefClient client;

    /** Called on Chromium's threads with what happens to downloads, for the screen to show. */
    public interface Listener {
        void title(String title);
        void address(String url);
        void loading(boolean loading);
        void downloaded(Path file, String message);
    }

    private static volatile Listener listener;
    /** For the self-test: log pages, popups and blocked requests. */
    public static volatile boolean debug;

    private WebBrowser() {}

    public static State state() { return state; }
    public static String status() { return status; }
    public static float percent() { return percent; }

    public static void setListener(Listener l) { listener = l; }

    /** Installs (the first time) and starts Chromium off the game thread. */
    public static synchronized void start() {
        if (state == State.INSTALLING || state == State.READY) return;
        state = State.INSTALLING;
        status = "Getting Chromium ready";
        AdBlocker.start();
        Thread t = new Thread(WebBrowser::install, "Inky browser start");
        t.setDaemon(true);
        t.start();
    }

    private static void install() {
        try {
            Path home = FabricLoader.getInstance().getGameDir().resolve("inky-browser");
            CefAppBuilder builder = new CefAppBuilder();
            builder.setInstallDir(home.resolve("chromium").toFile());
            builder.setProgressHandler(WebBrowser::progress);
            CefSettings settings = builder.getCefSettings();
            settings.windowless_rendering_enabled = true;
            settings.cache_path = home.resolve("profile").toAbsolutePath().toString();
            settings.root_cache_path = home.toAbsolutePath().toString();
            settings.persist_session_cookies = true;
            settings.log_severity = CefSettings.LogSeverity.LOGSEVERITY_WARNING;
            // Pages scroll and animate smoothly enough at 60 frames a second without costing the game more.
            builder.addJcefArgs("--off-screen-frame-rate=60", "--disable-gpu-compositing");
            builder.setAppHandler(new MavenCefAppHandlerAdapter() { });
            // Chromium calls back on the AWT thread, where the game's log loses stack traces: catch
            // them in the queue itself, which lasts however often the thread is replaced.
            java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().push(new java.awt.EventQueue() {
                @Override
                protected void dispatchEvent(java.awt.AWTEvent event) {
                    try {
                        super.dispatchEvent(event);
                    } catch (Throwable e) {
                        InkyClient.LOG.error("[browser] error on the AWT thread", e);
                    }
                }
            });
            app = builder.build();
            client = app.createClient();
            addHandlers(client);
            synchronized (WebBrowser.class) {
                if (stopping) {
                    // The game stopped while this was starting: shutdown() found nothing to shut then.
                    client.dispose();
                    app.dispose();
                    state = State.NOT_STARTED;
                    return;
                }
                state = State.READY;
            }
            status = "Ready";
            InkyClient.LOG.info("[browser] Chromium ready");
        } catch (Throwable e) {
            state = State.FAILED;
            status = "Chromium could not start: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            InkyClient.LOG.error("[browser] Chromium could not start", e);
        }
    }

    private static void progress(EnumProgress step, float pct) {
        percent = pct;
        status = switch (step) {
            case LOCATING -> "Looking for Chromium";
            case DOWNLOADING -> "Downloading Chromium (about 150 MB, only the first time)";
            case EXTRACTING -> "Unpacking Chromium";
            case INSTALL -> "Installing Chromium";
            case INITIALIZING -> "Starting Chromium";
            case INITIALIZED -> "Ready";
        };
    }

    /**
     * A new browser on {@code url}, drawing into {@code sink}, at a size and scale set before it is
     * made so its first layout is already right; null until Chromium is ready.
     */
    public static InkyOsrBrowser open(String url, InkyOsrBrowser.Sink sink, int pixelWidth, int pixelHeight, double scale) {
        if (state != State.READY) return null;
        InkyOsrBrowser browser = new InkyOsrBrowser(client, url, false, null, sink);
        browser.resize(pixelWidth, pixelHeight, scale);
        browser.createImmediately();
        return browser;
    }

    /** Shuts Chromium down, so the game can exit; called when the game stops. */
    public static synchronized void shutdown() {
        stopping = true;
        if (state != State.READY) return;
        try {
            dev.inky.client.ui.SchematicBrowserScreen.closeBrowser();
            client.dispose();
            app.dispose();
        } catch (Throwable e) {
            InkyClient.LOG.warn("[browser] Chromium did not shut down cleanly", e);
        }
        state = State.NOT_STARTED;
    }

    // -- Handlers -----------------------------------------------------------------------------------

    private static void addHandlers(CefClient client) {
        client.addDisplayHandler(new CefDisplayHandlerAdapter() {
            @Override public void onTitleChange(CefBrowser browser, String title) {
                Listener l = listener;
                if (l != null) l.title(title);
            }

            @Override public boolean onConsoleMessage(CefBrowser browser, org.cef.CefSettings.LogSeverity level, String message, String source, int line) {
                if (message != null && message.startsWith("[inky]")) {
                    InkyClient.LOG.info("[browser] page says: {}", message);
                    // Only the self-test's own page is listened to, and never trusted to be well formed.
                    if (debug && message.startsWith("[inky] button at ")) {
                        String[] xy = message.substring("[inky] button at ".length()).trim().split(" ");
                        try {
                            int x = Integer.parseInt(xy[0]), y = Integer.parseInt(xy[1]);
                            dev.inky.client.core.BrowserSelfTest.buttonX = x;
                            dev.inky.client.core.BrowserSelfTest.buttonY = y;
                        } catch (RuntimeException ignored) {
                            // Not two numbers.
                        }
                    }
                }
                return false;
            }

            @Override public void onAddressChange(CefBrowser browser, CefFrame frame, String url) {
                Listener l = listener;
                if (l != null && frame.isMain()) l.address(url);
            }
        });
        client.addLoadHandler(new CefLoadHandlerAdapter() {
            @Override public void onLoadingStateChange(CefBrowser browser, boolean isLoading, boolean canGoBack, boolean canGoForward) {
                Listener l = listener;
                if (l != null) l.loading(isLoading);
            }

            @Override public void onLoadStart(CefBrowser browser, CefFrame frame, org.cef.network.CefRequest.TransitionType type) {
                if (frame.isMain()) AdBlocker.pageStarted();
            }

            @Override public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
                // There is only one view, and off-screen Chromium drops requests for new windows, so
                // links that open a new tab (Planet Minecraft's Download Schematic is one) open here.
                // A click stays a real click this way, referrer and all, which the site's download
                // needs: its download address sent on its own bounces back to the project page.
                if (frame.isMain()) frame.executeJavaScript(SAME_TAB_JS, frame.getURL(), 0);
                // Hide the boxes the blocked ads leave empty.
                if (frame.isMain() && AdBlocker.enabled()) {
                    frame.executeJavaScript("(function(){var s=document.createElement('style');s.id='inky-adblock';s.textContent="
                        + quote(AdBlocker.cssFor(frame.getURL())) + ";(document.head||document.documentElement).appendChild(s);})();", frame.getURL(), 0);
                }
            }
        });
        // Every request a page makes: cancelled when it goes to an ad or tracker domain.
        org.cef.handler.CefResourceRequestHandlerAdapter filter = new org.cef.handler.CefResourceRequestHandlerAdapter() {
            @Override public boolean onBeforeResourceLoad(CefBrowser browser, CefFrame frame, org.cef.network.CefRequest request) {
                boolean page = request.getResourceType() == org.cef.network.CefRequest.ResourceType.RT_MAIN_FRAME;
                boolean block = AdBlocker.blocks(request.getURL(), page);
                if (debug && (block || page)) InkyClient.LOG.info("[browser] {} {} {}", block ? "blocked" : "page", request.getResourceType(), request.getURL());
                return block;
            }
        };
        client.addRequestHandler(new org.cef.handler.CefRequestHandlerAdapter() {
            @Override public org.cef.handler.CefResourceRequestHandler getResourceRequestHandler(CefBrowser browser, CefFrame frame,
                    org.cef.network.CefRequest request, boolean isNavigation, boolean isDownload, String requestInitiator,
                    org.cef.misc.BoolRef disableDefaultHandling) {
                return filter;
            }
        });
        // A link that opens a new window or tab opens here instead: there is only one view.
        client.addLifeSpanHandler(new CefLifeSpanHandlerAdapter() {
            @Override public boolean onBeforePopup(CefBrowser browser, CefFrame frame, String targetUrl, String targetFrameName) {
                if (debug) InkyClient.LOG.info("[browser] popup to {}", targetUrl);
                // Not an ad's pop-up, though: it would take the place of the page you are on.
                if (targetUrl != null && !targetUrl.isBlank() && !AdBlocker.blocks(targetUrl, false)) browser.loadURL(targetUrl);
                return true;
            }
        });
        client.addDownloadHandler(new CefDownloadHandlerAdapter() {
            @Override
            public boolean onBeforeDownload(CefBrowser browser, CefDownloadItem item, String suggestedName, CefBeforeDownloadCallback callback) {
                Path target = uniqueName(downloadsFolder(), safeName(suggestedName));
                InkyClient.LOG.info("[browser] downloading {} to {}", item.getURL(), target);
                callback.Continue(target.toAbsolutePath().toString(), false);
                return true;
            }

            @Override
            public void onDownloadUpdated(CefBrowser browser, CefDownloadItem item, CefDownloadItemCallback callback) {
                if (!item.isComplete() || item.getFullPath() == null || item.getFullPath().isEmpty()) return;
                Path file = Path.of(item.getFullPath());
                String message = finish(file);
                InkyClient.LOG.info("[browser] {}", message);
                Listener l = listener;
                if (l != null) l.downloaded(file, message);
            }
        });
    }

    /** Opens new-tab links and window.open in this view instead. */
    private static final String SAME_TAB_JS = "(function(){if(window.__inkyTabs)return;window.__inkyTabs=1;"
        + "document.addEventListener('click',function(e){var a=e.target&&e.target.closest?e.target.closest('a[target]'):null;"
        + "if(a&&!/^_(self|top|parent)$/i.test(a.target))a.target='_self';},true);"
        + "window.open=function(u){if(u)location.href=u;return window;};})();";

    /** A string as a JavaScript string literal. */
    private static String quote(String text) {
        return new com.google.gson.Gson().toJson(text);
    }

    /** Where downloads land before they are sorted: a folder inside the schematics folder. */
    private static Path downloadsFolder() {
        Path dir = SchematicLibrary.folder().resolve("downloads");
        try {
            Files.createDirectories(dir);
        } catch (IOException ignored) {
            // Continue: the download itself will say if it cannot be written.
        }
        return dir;
    }

    /**
     * What to do with a finished download: a schematic stays where it is; a zip has its schematics
     * taken out next to it and is then deleted; anything else is left for you to look at.
     */
    static String finish(Path file) {
        String name = file.getFileName().toString();
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".zip")) {
            int found = 0;
            try (InputStream raw = Files.newInputStream(file); ZipInputStream zip = new ZipInputStream(raw)) {
                for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                    // By hand: Path.of throws on names another system allows ("a: b?.schem").
                    String entryName = entry.getName().replace('\\', '/');
                    entryName = entryName.substring(entryName.lastIndexOf('/') + 1);
                    if (entry.isDirectory() || entryName.toLowerCase(Locale.ROOT).endsWith(".zip") || !SchematicReader.supported(entryName)) continue;
                    Path out = uniqueName(file.getParent(), safeName(entryName));
                    Files.copy(zip, out, StandardCopyOption.REPLACE_EXISTING);
                    found++;
                }
            } catch (IOException e) {
                return "Downloaded " + name + ", but it could not be unpacked: " + e.getMessage();
            }
            if (found == 0) return "Downloaded " + name + ": no schematic inside it";
            try {
                Files.deleteIfExists(file);
            } catch (IOException ignored) {
                // Leave the zip if it cannot be removed.
            }
            return "Unpacked " + found + " schematic" + (found == 1 ? "" : "s") + " from " + name;
        }
        if (SchematicReader.supported(name)) return "Downloaded " + name + ": ready in the Schematics menu";
        return "Downloaded " + name + " (not a schematic)";
    }

    private static String safeName(String name) {
        String cleaned = name == null || name.isBlank() ? "download" : name.replaceAll("[\\\\/:*?\"<>|]", "_");
        return cleaned.length() > 120 ? cleaned.substring(0, 120) : cleaned;
    }

    /** {@code name}, or {@code name (2)} and so on when that is taken. */
    static Path uniqueName(Path dir, String name) {
        Path p = dir.resolve(name);
        if (!Files.exists(p)) return p;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; ; i++) {
            p = dir.resolve(base + " (" + i + ")" + ext);
            if (!Files.exists(p)) return p;
        }
    }
}
