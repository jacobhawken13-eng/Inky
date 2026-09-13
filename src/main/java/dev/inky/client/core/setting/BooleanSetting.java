package dev.inky.client.core.setting;

public class BooleanSetting extends Setting<Boolean> {

    public BooleanSetting(String name, String description, boolean defaultValue) {
        super(name, description, defaultValue);
    }

    public void toggle() { value = !value; changed(); }

    /** Unboxed read, so hot paths do not go through Boolean. */
    public boolean get() { return value; }
}
