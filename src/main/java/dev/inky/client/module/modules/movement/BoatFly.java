package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;

/**
 * Fly any boat or chest boat you are steering, over land, water and air. Jump rises, the Sprint
 * key descends, and the boat turns to face where you look.
 */
public class BoatFly extends VehicleFlyModule {

    public static BoatFly INSTANCE;

    public final BooleanSetting faceLook = register(new BooleanSetting("Face Look",
        "Turn the boat to face where you are looking", true));

    public BoatFly() {
        super("BoatFly", "Fly the boat you are steering, with anti-kick");
        INSTANCE = this;
    }

    @Override
    protected boolean handles(Entity vehicle) {
        return vehicle instanceof AbstractBoat;
    }

    @Override
    protected void beforeMove(LocalPlayer player, Entity vehicle) {
        if (!faceLook.get()) return;
        // A boat steers by its own yaw; align it so the paddles and hull point the way you fly.
        vehicle.setYRot(player.getYRot());
        vehicle.yRotO = player.getYRot();
    }
}
