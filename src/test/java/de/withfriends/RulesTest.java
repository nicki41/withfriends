package de.withfriends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.bukkit.NamespacedKey;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Stairs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The small decisions of the sleep vote, AFK, seats and world names. */
class RulesTest {
    @ParameterizedTest
    @CsvSource({
            "0, percent, 50, 1, 0", "1, percent, 50, 1, 1", "3, percent, 50, 1, 2", "4, percent, 50, 1, 2",
            "4, percent, 0, 1, 1", "4, percent, 500, 1, 4", "4, fixed, 50, 3, 3", "2, fixed, 50, 3, 2", "2, fixed, 50, 0, 1"})
    void sleepersNeeded(int players, String mode, int percent, int fixed, int expected) {
        assertEquals(expected, SleepVote.required(players, mode, percent, fixed));
    }

    @Test
    void afkProtectionStartsAfterTheDelay() {
        assertFalse(AfkManager.isProtected(1_000, 10_999, 10));
        assertTrue(AfkManager.isProtected(1_000, 11_000, 10));
        assertTrue(AfkManager.isProtected(1_000, 1_000, 0));
    }

    @ParameterizedTest
    @CsvSource({"BOTTOM, 0.5", "TOP, 1.0", "DOUBLE, 1.0"})
    void slabHeight(Slab.Type type, double expected) {
        Slab slab = mock(Slab.class);
        when(slab.getType()).thenReturn(type);
        assertEquals(expected, SeatManager.surface(slab));
    }

    @ParameterizedTest
    @CsvSource({"BOTTOM, 0.5", "TOP, 1.0"})
    void stairsHeight(Bisected.Half half, double expected) {
        Stairs stairs = mock(Stairs.class);
        when(stairs.getHalf()).thenReturn(half);
        assertEquals(expected, SeatManager.surface(stairs));
    }

    @ParameterizedTest
    @CsvSource({"minecraft:overworld, overworld", "minecraft:the_nether, nether", "minecraft:the_end, end",
            "minecraft:farmworld, custom", "other:overworld, custom"})
    void worldNames(String key, String expected) {
        assertEquals(expected, WithFriendsPlugin.worldKey(NamespacedKey.fromString(key)));
    }
}
