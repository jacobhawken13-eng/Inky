package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;

/**
 * Fly or speed up any mob you are steering: saddled horses, donkeys, mules and camels, and pigs or
 * striders while holding their stick. Boats are left to BoatFly. Minecarts are moved by the
 * server, so they cannot be flown from the client.
 *
 * <p>Max Horse Jump always sends a fully charged jump. The client normally charges the jump bar
 * while you hold jump and sends its level (0 to 100) when you let go; this sends 100 every time.
 */
public class EntityFly extends VehicleFlyModule {

    public static EntityFly INSTANCE;

    public final BooleanSetting maxJump = register(new BooleanSetting("Max Horse Jump",
        "Horses, donkeys and camels always jump at full power, without charging", true));

    public EntityFly() {
        super("EntityFly", "Fly or speed up the mob you are riding and steering");
        INSTANCE = this;
    }

    @Override
    protected boolean handles(Entity vehicle) {
        return !(vehicle instanceof AbstractBoat);
    }

    public boolean fullJump() {
        return isEnabled() && maxJump.get();
    }
}
