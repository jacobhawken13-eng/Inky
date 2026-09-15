package dev.inky.client.module;

import dev.inky.client.ui.core.Palette;

public enum Category {
    COMBAT   ("Combat",   0xFFFF6B6B),
    MOVEMENT ("Movement", 0xFF4ECDC4),
    RENDER   ("Render",   0xFFA78BFA),
    PLAYER   ("Player",   0xFF6EE7A8),
    HUD      ("HUD",      0xFFFBBF57),
    MISC     ("Misc",     0xFFF472B6),
    /** Only has modules when a Baritone jar is installed; empty categories are hidden in the ClickGUI. */
    BARITONE ("Baritone", 0xFF60A5FA);

    private final String displayName;
    private final int    color;

    Category(String displayName, int color) {
        this.displayName = displayName;
        this.color       = color;
    }

    public String getDisplayName() { return displayName; }

    /** Identity colour, used by the ClickGUI rail and the HUD module list. */
    public int getColor() { return color; }

    /** The same hue dimmed, for inactive states. */
    public int getMutedColor() { return Palette.shade(color, 0.7f); }
}
