package dev.inky.client.module.modules.render;

import net.minecraft.sounds.SoundSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RevealTest {

    @Test
    void playerSoundsSayWhatSomeoneDid() {
        assertEquals("ate", Reveal.playerSound("minecraft:entity.generic.eat", SoundSource.PLAYERS));
        assertEquals("attacked", Reveal.playerSound("minecraft:entity.player.attack.sweep", SoundSource.PLAYERS));
        assertEquals("put on armour", Reveal.playerSound("minecraft:item.armor.equip_netherite", SoundSource.PLAYERS));
        assertEquals("placed a block", Reveal.playerSound("minecraft:block.stone.place", SoundSource.BLOCKS));
    }

    @Test
    void worldSoundsAreNotPlayers() {
        assertNull(Reveal.playerSound("minecraft:entity.zombie.ambient", SoundSource.HOSTILE));
        assertNull(Reveal.playerSound("minecraft:block.piston.extend", SoundSource.BLOCKS));
        assertNull(Reveal.playerSound("minecraft:entity.generic.eat", SoundSource.NEUTRAL));
        assertNull(Reveal.playerSound(null, SoundSource.PLAYERS));
    }

    @Test
    void oneWeakClueIsNotEnoughToShow() {
        Reveal.Suspect s = new Reveal.Suspect("jimboG11");
        s.clues.put("completes in /msg", new Reveal.Clue("completes in /msg", Reveal.Strength.MEDIUM, 1, 0, null));
        assertTrue(s.score() < Reveal.SHOW_SCORE, "a name in a completion list alone is not shown");
        s.clues.put("ate near you", new Reveal.Clue("ate near you", Reveal.Strength.STRONG, 2, 0, null));
        assertTrue(s.score() >= Reveal.SHOW_SCORE);
        assertEquals("ate near you", s.best().text(), "the strongest clue is the one shown");
    }
}
