package dev.inky.client.module.modules.movement;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;

/**
 * Fly any mob you are steering: saddled horses, donkeys, mules and camels, and pigs or striders
 * while holding their stick. Boats are left to BoatFly. Minecarts are moved by the server, so
 * they cannot be flown from the client.
 */
public class EntityFly extends VehicleFlyModule {

    public static EntityFly INSTANCE;

    public EntityFly() {
        super("EntityFly", "Fly the mob you are riding and steering, with anti-kick");
        INSTANCE = this;
    }

    @Override
    protected boolean handles(Entity vehicle) {
        return !(vehicle instanceof AbstractBoat);
    }
}
