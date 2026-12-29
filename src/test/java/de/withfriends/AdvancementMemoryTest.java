package de.withfriends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.bukkit.NamespacedKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AdvancementMemoryTest {
    private static final NamespacedKey BIOMES = NamespacedKey.minecraft("adventure/adventuring_time");
    private static final NamespacedKey FOOD = NamespacedKey.minecraft("husbandry/balanced_diet");
    private static final UUID WORLD = UUID.randomUUID();
    private static final UUID ANNA = UUID.randomUUID();
    private static final UUID TOM = UUID.randomUUID();

    @TempDir
    Path folder;
    private Path file;
    private AdvancementMemory memory;

    @BeforeEach
    void setUp() {
        file = folder.resolve("advancements.json");
        memory = new AdvancementMemory(file);
        memory.load(WORLD);
    }

    @Test
    void remembersWhoHasWhatAfterARestart() {
        memory.remember(ANNA, Map.of(BIOMES, List.of("desert", "plains"), FOOD, List.of()));
        memory.add(TOM, BIOMES, "desert");
        memory.save();

        AdvancementMemory loaded = reloaded(WORLD);
        assertEquals(Set.of(ANNA, TOM), loaded.whoHas(BIOMES, List.of("desert")));
        assertEquals(Set.of(ANNA), loaded.whoHas(BIOMES, List.of("jungle", "plains")));
        assertEquals(Set.of(), loaded.whoHas(BIOMES, List.of("jungle")));
        assertEquals(Set.of(), loaded.whoHas(FOOD, List.of("desert")));
    }

    /** Progress can be taken away with /advancement revoke. */
    @Test
    void whatAPlayerHasNowReplacesWhatWasRemembered() {
        memory.remember(ANNA, Map.of(BIOMES, List.of("desert", "plains")));
        memory.remember(ANNA, Map.of(BIOMES, List.of("plains")));

        assertEquals(Set.of(), memory.whoHas(BIOMES, List.of("desert")));
        assertEquals(Set.of(ANNA), memory.whoHas(BIOMES, List.of("plains")));
    }

    @Test
    void nothingIsRememberedOfPlayersWhoDoNotWantIt() throws IOException {
        memory.remember(ANNA, Map.of(BIOMES, List.of("desert")));
        memory.setPrivate(ANNA, true);
        assertEquals(Set.of(), memory.whoHas(BIOMES, List.of("desert")));

        memory.add(ANNA, BIOMES, "plains");
        memory.remember(ANNA, Map.of(BIOMES, List.of("desert", "plains")));
        memory.save();
        assertFalse(Files.readString(file).contains("desert"), "not in the file either");
        assertTrue(reloaded(WORLD).isPrivate(ANNA));

        memory.setPrivate(ANNA, false);
        memory.remember(ANNA, Map.of(BIOMES, List.of("desert")));
        assertEquals(Set.of(ANNA), memory.whoHas(BIOMES, List.of("desert")));
    }

    /** The server keeps the progress in the world, everybody starts again in a new one. */
    @Test
    void aNewWorldForgetsTheProgressButNotTheSettings() {
        memory.remember(ANNA, Map.of(BIOMES, List.of("desert")));
        memory.setQuiet(ANNA, true);
        memory.setPrivate(TOM, true);
        memory.save();

        AdvancementMemory loaded = reloaded(UUID.randomUUID());
        assertEquals(Set.of(), loaded.whoHas(BIOMES, List.of("desert")));
        assertTrue(loaded.isQuiet(ANNA));
        assertTrue(loaded.isPrivate(TOM));
        assertFalse(loaded.isQuiet(TOM));
    }

    @Test
    void savesOnlyWhenSomethingIsNew() throws IOException {
        memory.remember(ANNA, Map.of(BIOMES, List.of("desert")));
        memory.save();
        Files.delete(file);

        memory.remember(ANNA, Map.of(BIOMES, List.of("desert")));
        memory.add(ANNA, BIOMES, "desert");
        memory.save();
        assertTrue(Files.notExists(file));
        memory.add(ANNA, BIOMES, "plains");
        memory.save();
        assertTrue(Files.exists(file));
    }

    @Test
    void keepsAFileThatCannotBeRead() throws IOException {
        Files.writeString(file, "{\"broken");
        AdvancementMemory broken = new AdvancementMemory(file);
        assertThrows(IllegalStateException.class, () -> broken.load(WORLD));
        broken.add(ANNA, BIOMES, "desert");
        broken.save();

        try (Stream<Path> files = Files.list(folder)) {
            assertEquals(1, files.filter(path -> path.getFileName().toString().startsWith("advancements.json.broken-")).count());
        }
        assertEquals(Set.of(ANNA), reloaded(WORLD).whoHas(BIOMES, List.of("desert")));
    }

    /** A full disk or a crash can leave an empty file. There were choices of players in it, too. */
    @ParameterizedTest
    @ValueSource(strings = {"", " \n", "null", "{\"players\": null}"})
    void anEmptyFileIsABrokenOne(String content) throws IOException {
        Files.writeString(file, content);
        AdvancementMemory broken = new AdvancementMemory(file);

        assertThrows(IllegalStateException.class, () -> broken.load(WORLD));
        try (Stream<Path> files = Files.list(folder)) {
            assertEquals(1, files.filter(path -> path.getFileName().toString().startsWith("advancements.json.broken-")).count());
        }
    }

    private AdvancementMemory reloaded(UUID world) {
        AdvancementMemory loaded = new AdvancementMemory(file);
        loaded.load(world);
        return loaded;
    }
}
