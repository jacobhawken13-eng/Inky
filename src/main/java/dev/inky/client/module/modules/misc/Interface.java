package dev.inky.client.module.modules.misc;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.ui.core.Palette;

/**
 * Client theme and HUD layout.
 *
 * <p>Enabling the module applies the custom accent (or the rainbow). The HUD settings apply
 * whether or not the module is enabled, since they describe how the HUD looks, not an effect.
 */
public class Interface extends Module {

    public static Interface INSTANCE;

    public enum HudSize { SMALL, NORMAL, LARGE }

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
        speed.visibleWhen(rainbow::get);
        showFps.visibleWhen(watermark::get);
        showPing.visibleWhen(watermark::get);
        showTime.visibleWhen(watermark::get);
        listInfo.visibleWhen(moduleList::get);
    }

    /** Screen pixels per HUD drawing unit for the chosen size. */
    public float hudPixelScale() {
        return switch (hudSize.getValue()) {
            case SMALL  -> 1.8f;
            case NORMAL -> 2.2f;
            case LARGE  -> 2.7f;
        };
    }

    @Override protected void onEnable()  { apply(); }
    @Override protected void onDisable() { Palette.accent = Palette.DEFAULT_ACCENT; }
    @Override protected void onSettingChanged() { if (isEnabled()) apply(); }

    public void onEvent(TickEvent event) {
        if (rainbow.get()) {
            float hue = ((System.currentTimeMillis() * speed.asFloat() / 12f) % 360f) / 360f;
            Palette.accent = Palette.hsv(hue, 0.72f, 1f);
        }
    }

    private void apply() {
        if (!rainbow.get()) Palette.accent = accent.argb();
    }
}
