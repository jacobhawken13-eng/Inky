package dev.inky.client.event.events;

import dev.inky.client.event.Event;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

public class BlockBreakEvent extends Event {
    private final BlockPos  pos;
    private final Direction face;

    public BlockBreakEvent(BlockPos pos, Direction face) {
        this.pos  = pos;
        this.face = face;
    }

    public BlockPos  getPos()  { return pos; }
    public Direction getFace() { return face; }
}
