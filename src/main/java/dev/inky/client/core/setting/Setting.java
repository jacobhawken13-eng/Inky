package dev.inky.client.core.setting;

public abstract class Setting<T> {

    private final String name;
    private final String description;
    protected T value;

    /** Module-wide hook, wired by Module.register. */
    private Runnable onChange;
    /** Per-setting hook, so a module can react to one setting without re-applying all of them. */
    private Runnable listener;

    /** When false the setting is hidden in the GUI; used for dependent options. */
    private java.util.function.BooleanSupplier visible = () -> true;

    public Setting(String name, String description, T defaultValue) {
        this.name        = name;
        this.description = description;
        this.value       = defaultValue;
    }

    public String getName()        { return name; }
    public String getDescription() { return description; }
    public T getValue()            { return value; }
    public void setValue(T value)  { this.value = value; changed(); }

    public void setOnChange(Runnable onChange) { this.onChange = onChange; }

    /**
     * Attaches a listener for this setting alone. Returns {@code this} so it can be chained
     * onto a {@code register(...)} call.
     *
     * <p>This exists so modules can separate cheap changes from expensive ones. XRay used to
     * rebuild every chunk from a single module-wide hook, which meant dragging its Line Width
     * slider triggered a full world-renderer reload on every mouse-move frame.
     */
    public Setting<T> onChanged(Runnable listener) { this.listener = listener; return this; }

    /** Marks this setting visible only while {@code condition} holds. */
    public Setting<T> visibleWhen(java.util.function.BooleanSupplier condition) {
        this.visible = condition;
        return this;
    }

    public boolean isVisible() { return visible.getAsBoolean(); }

    /** Subclasses must call this after mutating {@link #value} directly. */
    protected void changed() {
        if (listener != null) listener.run();
        if (onChange != null) onChange.run();
    }
}
