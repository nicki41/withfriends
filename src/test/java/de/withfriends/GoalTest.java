package de.withfriends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.bukkit.NamespacedKey;
import org.junit.jupiter.api.Test;

class GoalTest {

    @Test
    void unfinishedOnesComeFirstAndTheClosestToDoneOnTop() {
        List<String> sorted = Stream.of(standing("done", 5, 5), standing("untouched_long", 0, 54), standing("biomes", 41, 54),
                        standing("frogs", 1, 3), standing("untouched_short", 0, 3), standing("food", 39, 40), standing("also_done", 3, 3),
                        standing("half", 2, 4), standing("half_of_more", 20, 40))
                .sorted(Goal.CLOSEST_FIRST).map(standing -> standing.goal().key().getKey()).toList();

        assertEquals(List.of("food", "biomes", "half", "half_of_more", "frogs", "untouched_short", "untouched_long", "also_done", "done"), sorted);
    }

    @Test
    void oneCriterionOfAPartIsEnough() {
        Goal goal = goal(List.of("a", "b"), List.of("c"));
        assertEquals(List.of(List.of("a", "b"), List.of("c")), goal.standing(Set.of()).missing());
        assertEquals(List.of(List.of("c")), goal.standing(Set.of("b", "unknown")).missing());
        assertEquals(1, goal.standing(Set.of("a", "b")).done());
        assertTrue(goal.standing(Set.of("a", "c")).finished());
    }

    /** The second way to do the same thing is no progress, and gets no line. */
    @Test
    void onlyTheFirstCriterionCompletesAPart() {
        Goal goal = goal(List.of("a", "b"), List.of("c"));
        // The server may have added the new one already when it asks.
        assertTrue(goal.completesPart("a", Set.of()));
        assertTrue(goal.completesPart("a", Set.of("a", "c")));
        assertFalse(goal.completesPart("a", Set.of("a", "b")));
        assertFalse(goal.completesPart("unknown", Set.of()));
    }

    /**
     * Servers before 1.21.4 don't tell whether all criteria are needed. "Any mob" is done with the first
     * one and must never be listed with 40 missing mobs.
     */
    @Test
    void advancementsThatMayNeedOneOfManyAreOnlyShownWhenItIsClear() {
        Goal unknown = AdvancementParts.goal(NamespacedKey.minecraft("mobs"), List.of(List.of("a"), List.of("b"), List.of("c")), false).orElseThrow();
        assertFalse(unknown.standing(Set.of()).needsSeveral(false));
        assertFalse(unknown.standing(Set.of("a")).needsSeveral(true));
        assertTrue(unknown.standing(Set.of("a")).needsSeveral(false));
        assertTrue(unknown.standing(Set.of("a", "b", "c")).needsSeveral(true));
        assertTrue(goal(List.of("a"), List.of("b")).standing(Set.of()).needsSeveral(false));
    }

    @Test
    void advancementsWithASinglePartAreNoGoal() {
        assertEquals(Optional.empty(), AdvancementParts.goal(NamespacedKey.minecraft("kill_a_mob"), List.of(List.of("zombie", "spider")), true));
    }

    /** A datapack can do that. Nothing completes the empty part, so there is nothing to look for. */
    @Test
    void advancementsWithAnEmptyPartAreNoGoal() {
        assertEquals(Optional.empty(), AdvancementParts.goal(NamespacedKey.minecraft("broken"), List.of(List.of("a"), List.of("b"), List.of()), true));
    }

    @Test
    void partsAreReadFromTheFilesOfTheServer() {
        String any = "{\"criteria\": {\"a\": {}, \"b\": {}}, \"requirements\": [[\"a\", \"b\"]]}";
        assertEquals(Optional.of(List.of(List.of("a", "b"))), AdvancementParts.parse(new StringReader(any), Set.of("a", "b")));
        // Without requirements every criterion is needed.
        String all = "{\"criteria\": {\"a\": {}, \"b\": {}}}";
        assertEquals(2, AdvancementParts.parse(new StringReader(all), Set.of("a", "b")).orElseThrow().size());
        // A datapack has replaced the advancement, the file says nothing about it.
        assertEquals(Optional.empty(), AdvancementParts.parse(new StringReader(any), Set.of("a", "b", "c")));
    }

    @SafeVarargs
    private static Goal goal(List<String>... parts) {
        return AdvancementParts.goal(NamespacedKey.minecraft("test"), List.of(parts), true).orElseThrow();
    }

    private static Goal.Standing standing(String key, int done, int total) {
        List<List<String>> parts = IntStream.range(0, total).mapToObj(number -> List.of("part" + number)).toList();
        return AdvancementParts.goal(NamespacedKey.minecraft(key), parts, true).orElseThrow()
                .standing(IntStream.range(0, done).mapToObj(number -> "part" + number).toList());
    }
}
