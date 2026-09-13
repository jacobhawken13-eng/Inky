package dev.inky.client.module;

import dev.inky.client.core.setting.Setting;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public abstract class Module {

    /**
     * The game client.
     *
     * <p>Deliberately not a {@code static final} snapshot. A mixin that runs during registry
     * bootstrap, before the client exists, can load a module class early; a final field
     * captured at that moment is null for the rest of the session. That is exactly what
     * silently broke every render module when the Jesus fluid-collision mixin was added, since
     * block shape caching calls it during bootstrap. The initialiser binds it explicitly.
     */
    protected static Minecraft mc = Minecraft.getInstance();

    /** Binds the client instance; called from the mod initialiser and re-checked each tick. */
    public static void bindClient() {
        if (mc == null) mc = Minecraft.getInstance();
    }

    private final String   name;
    private final String   description;
    private final Category category;
    private boolean        enabled = false;
    private int            key     = GLFW.GLFW_KEY_UNKNOWN;
    /** When true the hotkey acts as a momentary switch: active only while the key is held. */
    private boolean        holdMode = false;

    private final List<Setting<?>> settings = new ArrayList<>();

    public Module(String name, String description, Category category) {
        this.name        = name;
        this.description = description;
        this.category    = category;
    }

    protected <T extends Setting<?>> T register(T setting) {
        settings.add(setting);
        setting.setOnChange(this::onSettingChanged);
        return setting;
    }

    /**
     * Called whenever any setting on this module changes. Override for cheap, module-wide
     * re-application. For anything expensive, attach a per-setting listener with
     * {@code Setting.onChanged} instead, so unrelated sliders do not trigger it.
     */
    protected void onSettingChanged() {}

    public void enable() {
        if (enabled) return;
        enabled = true;
        onEnable();
    }

    public void disable() {
        if (!enabled) return;
        enabled = false;
        onDisable();
    }

    /** Sets state directly; used by config load so a profile can turn modules off. */
    public void setEnabled(boolean state) {
        if (state) enable();
        else       disable();
    }

    public void toggle() {
        if (enabled) disable();
        else         enable();
    }

    protected void onEnable()  {}
    protected void onDisable() {}

    /** Called when the world unloads, so modules can drop entity and position references. */
    public void onWorldChanged() {}

    public int      getKey()        { return key; }
    public void     setKey(int key) { this.key = key; }

    public boolean  isHoldMode()              { return holdMode; }
    public void     setHoldMode(boolean hold) { this.holdMode = hold; }
    public void     toggleHoldMode()          { this.holdMode = !this.holdMode; }

    public boolean  isEnabled()      { return enabled; }
    public String   getName()        { return name; }
    public String   getDescription() { return description; }
    public Category getCategory()    { return category; }
    public List<Setting<?>> getSettings() { return Collections.unmodifiableList(settings); }

    /**
     * Short state shown dimmed next to the name in the HUD module list. Defaults to the value of
     * the first visible option setting (for example ESP's box mode); null shows nothing.
     */
    public String getInfo() {
        for (Setting<?> s : settings) {
            if (s instanceof dev.inky.client.core.setting.EnumSetting<?> e && s.isVisible()) {
                String n = e.getValue().name().replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
                return n.isEmpty() ? null : Character.toUpperCase(n.charAt(0)) + n.substring(1);
            }
        }
        return null;
    }
}
