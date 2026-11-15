package dev.inky.client.module.modules.misc;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.ui.core.Theme;

/**
 * Client theme and HUD layout.
 *
 * <p>The theme and HUD settings apply whether or not the module is enabled, since they describe
 * how the client looks, not an effect. Enabling the module turns on the accent overrides: your
 * own colour (with Custom Accent) or the rainbow.
 */
public class Interface extends Module {

    public static Interface INSTANCE;

    public enum HudSize { SMALL, NORMAL, LARGE }

    /** Which ClickGUI opens: Modern is the card grid, Classic the three panes it replaced. */
    public enum GuiStyle { MODERN, CLASSIC }

    public final EnumSetting<GuiStyle> gui = register(new EnumSetting<>("ClickGUI",
        "Modern: tabs, a grid of module cards and a settings sheet. Classic: the original three panes", GuiStyle.MODERN));
    public final EnumSetting<Theme> theme = register(new EnumSetting<>("Theme",
        "Look of the ClickGUI and HUD: Inky glass, Neon glow, Frost glass, Terminal, Aurora gradients or Carbon", Theme.INKY));
    public final BooleanSetting customAccent = register(new BooleanSetting("Custom Accent",
        "Use your own accent colour instead of the theme's (while Interface is on)", false));
    public final ColorSetting accent = register(new ColorSetting("Accent", "Client accent colour", Palette.DEFAULT_ACCENT));
    public final BooleanSetting rainbow = register(new BooleanSetting("Rainbow", "Cycle the accent hue", false));
    public final NumberSetting<Float> speed = register(new NumberSetting<>("Rainbow Speed", "Hue cycle speed", 1.0f, 0.1f, 5.0f));

    public final EnumSetting<HudSize> hudSize = register(new EnumSetting<>("HUD Size", "Overall size of the HUD", HudSize.NORMAL));
    public final BooleanSetting watermark = register(new BooleanSetting("Watermark", "Show the client bar top left", true));
    public final BooleanSetting showFps   = register(new BooleanSetting("Show FPS", "Frame rate in the watermark", true));
    public final BooleanSetting showPing  = register(new BooleanSetting("Show Ping", "Latency in the watermark", true));
    public final BooleanSetting showTime  = register(new BooleanSetting("Show Uptime", "Session time in the watermark", true));
    public final BooleanSetting moduleList = register(new BooleanSetting("Module List", "List enabled modules top right", true));
    public final BooleanSetting listInfo   = register(new BooleanSetting("Module Info", "Show each module's mode next to its name", true));

    public Interface() {
        super("Interface", "Client theme, accent colour and HUD layout", Category.MISC);
        INSTANCE = this;
        accent.visibleWhen(customAccent::get);
        speed.visibleWhen(rainbow::get);
        showFps.visibleWhen(watermark::get);
        showPing.visibleWhen(watermark::get);
        showTime.visibleWhen(watermark::get);
        listInfo.visibleWhen(moduleList::get);
        // Changed with a ClickGUI open: the other one takes its place there and then.
        gui.onChanged(() -> {
            if (mc == null) return;
            mc.execute(() -> {
                if (dev.inky.client.ui.ClickGuiScreen.isOpen()) mc.gui.setScreen(dev.inky.client.ui.ClickGuiScreen.create());
            });
        });
        applyLook();
    }

    /** Screen pixels per HUD drawing unit for the chosen size. */
    public float hudPixelScale() {
        return switch (hudSize.getValue()) {
            case SMALL  -> 1.8f;
            case NORMAL -> 2.2f;
            case LARGE  -> 2.7f;
        };
    }

    @Override protected void onEnable()  { applyLook(); }
    @Override protected void onDisable() { applyLook(); }
    @Override protected void onSettingChanged() { applyLook(); }

    @Override
    public String getInfo() {
        return theme.getValue().displayName;
    }

    public void onEvent(TickEvent event) {
        if (isEnabled() && rainbow.get()) {
            float hue = ((System.currentTimeMillis() * speed.asFloat() / 12f) % 360f) / 360f;
            Palette.accent = Palette.hsv(hue, 0.72f, 1f);
        }
    }

    /** Loads the theme, then layers the accent override on top. */
    private void applyLook() {
        Palette.apply(theme.getValue());
        if (isEnabled() && customAccent.get() && !rainbow.get()) Palette.accent = accent.argb();
    }
}
