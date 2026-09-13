package dev.inky.client.core.setting;

public class EnumSetting<E extends Enum<E>> extends Setting<E> {

    private final Class<E> enumClass;

    public EnumSetting(String name, String description, E defaultValue) {
        super(name, description, defaultValue);
        this.enumClass = defaultValue.getDeclaringClass();
    }

    public E[] constants() { return enumClass.getEnumConstants(); }

    public void cycle() {
        E[] constants = enumClass.getEnumConstants();
        value = constants[(value.ordinal() + 1) % constants.length];
        changed();
    }

    public void cycleBack() {
        E[] constants = enumClass.getEnumConstants();
        value = constants[(value.ordinal() - 1 + constants.length) % constants.length];
        changed();
    }

    /** Returns false when {@code name} matches no constant, so callers can report it. */
    public boolean setValueByName(String name) {
        for (E constant : enumClass.getEnumConstants()) {
            if (constant.name().equalsIgnoreCase(name)) {
                value = constant;
                changed();
                return true;
            }
        }
        return false;
    }
}
