package dev.inky.client.module.modules.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MobInfoTest {

    @Test
    void jumpHeightFollowsTheGamePhysics() {
        // A player's jump (0.42) peaks at the well-known 1.2522 blocks under the same physics.
        assertEquals(1.2522, MobInfo.jumpHeight(0.42), 0.0005);
        assertTrue(MobInfo.jumpHeight(0.7) > MobInfo.jumpHeight(0.4));
        assertTrue(MobInfo.jumpHeight(1.0) > MobInfo.jumpHeight(0.7));
    }
}
