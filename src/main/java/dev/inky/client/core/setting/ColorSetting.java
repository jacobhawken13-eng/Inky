package dev.inky.client.core.setting;

/** An ARGB colour setting, stored as a packed int so it serialises trivially. */
public class ColorSetting extends Setting<Integer> {

    public ColorSetting(String name, String description, int argb) {
        super(name, description, argb);
    }

    public int argb() { return getValue(); }
    public int rgb()  { return getValue() & 0xFFFFFF; }

    public int a() { return (getValue() >> 24) & 0xFF; }
    public int r() { return (getValue() >> 16) & 0xFF; }
    public int g() { return (getValue() >> 8) & 0xFF; }
    public int b() { return getValue() & 0xFF; }

    public float rf() { return r() / 255f; }
    public float gf() { return g() / 255f; }
    public float bf() { return b() / 255f; }
    public float af() { return a() / 255f; }

    /** Sets one channel (shift = 24/16/8/0 for A/R/G/B). */
    public void setChannel(int shift, int channel) {
        int cleared = getValue() & ~(0xFF << shift);
        setValue(cleared | ((channel & 0xFF) << shift));
    }
}
