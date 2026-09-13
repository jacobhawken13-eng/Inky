package dev.inky.client.core.setting;

public class NumberSetting<T extends Number> extends Setting<T> {

    private final double min;
    private final double max;

    public NumberSetting(String name, String description, T defaultValue, double min, double max) {
        super(name, description, defaultValue);
        this.min = min;
        this.max = max;
    }

    public double getMin() { return min; }
    public double getMax() { return max; }

    /**
     * Clamped assignment. {@link Setting#setValue} used to bypass the range entirely, so a
     * config file or command could push a setting outside its own slider bounds.
     */
    @Override
    public void setValue(T value) { setValueRaw(value.doubleValue()); }

    @SuppressWarnings("unchecked")
    public void setValueRaw(double raw) {
        double clamped = Math.max(min, Math.min(max, raw));
        T original = getValue();
        if (original instanceof Integer)     value = (T) Integer.valueOf((int) Math.round(clamped));
        else if (original instanceof Float)  value = (T) Float.valueOf((float) clamped);
        else                                 value = (T) Double.valueOf(clamped);
        changed();
    }

    /** Current value as a 0..1 position within [min, max], for slider rendering. */
    public double fraction() {
        double span = max - min;
        return span <= 0 ? 0 : Math.max(0, Math.min(1, (asDouble() - min) / span));
    }

    public double asDouble() { return value.doubleValue(); }
    public float  asFloat()  { return value.floatValue(); }
    public int    asInt()    { return value.intValue(); }
}
