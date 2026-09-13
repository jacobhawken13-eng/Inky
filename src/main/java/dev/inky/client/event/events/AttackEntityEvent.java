package dev.inky.client.event.events;

import dev.inky.client.event.Event;
import net.minecraft.world.entity.Entity;

public class AttackEntityEvent extends Event {
    private final Entity target;
    public AttackEntityEvent(Entity target) { this.target = target; }
    public Entity getTarget() { return target; }
}
