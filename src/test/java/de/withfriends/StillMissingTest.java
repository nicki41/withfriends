package de.withfriends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.advancement.Advancement;
import org.bukkit.advancement.AdvancementProgress;
import org.bukkit.advancement.AdvancementRequirement;
import org.bukkit.advancement.AdvancementRequirements;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

class StillMissingTest {
    private static final UUID WORLD = UUID.randomUUID();
    private static final NamespacedKey BIOMES = NamespacedKey.minecraft("adventure/adventuring_time");

    @TempDir
    Path folder;
    private final WithFriendsPlugin plugin = mock(WithFriendsPlugin.class);
    private final Logger logger = mock(Logger.class);
    private final YamlConfiguration settings = bundled("config.yml");
    private final Player anna = player();
    private final Player tom = player();
    private MockedStatic<Bukkit> bukkit;
    private Path file;
    private StillMissing stillMissing;

    @BeforeEach
    void setUp() {
        file = folder.resolve("advancements.json");
        bukkit = mockStatic(Bukkit.class);
        World world = mock(World.class);
        when(world.getUID()).thenReturn(WORLD);
        bukkit.when(Bukkit::getWorlds).thenReturn(List.of(world));
        bukkit.when(Bukkit::getOnlinePlayers).thenReturn(List.of(anna, tom));
        serverHas(advancement(BIOMES, List.of(List.of("desert"), List.of("plains"))));
        settings.set("missing.action-bar", false);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.getLogger()).thenReturn(logger);
        configure();
        stillMissing = new StillMissing(plugin, mock(PlayerDataStore.class));
        stillMissing.load();
    }

    @AfterEach
    void tearDown() {
        bukkit.close();
    }

    @Test
    void whatPlayersHaveIsRemembered() {
        stillMissing.remember(anna);
        stillMissing.gotCriterion(tom, progress(BIOMES), "plains");
        assertEquals(Set.of(anna.getUniqueId()), whoHas("desert"));
        assertEquals(Set.of(tom.getUniqueId()), whoHas("plains"));
    }

    /** They can't use /missing private, so nothing may be known about them. */
    @Test
    void nothingIsRememberedOfPlayersWithoutThePermission() {
        stillMissing.remember(anna);
        when(anna.hasPermission("withfriends.missing")).thenReturn(false);

        stillMissing.gotCriterion(anna, progress(BIOMES), "plains");
        assertEquals(Set.of(), whoHas("plains"));
        stillMissing.remember(anna);
        assertEquals(Set.of(), whoHas("desert"), "also what was remembered before");
    }

    @Test
    void whatWasRememberedIsDeletedWhenTheOwnerSwitchesItOff() throws IOException {
        stillMissing.remember(anna);
        stillMissing.toggleQuiet(anna);
        stillMissing.togglePrivate(tom);
        stillMissing.save();
        assertTrue(Files.readString(file).contains("desert"));

        settings.set("missing.show-who-has-it", false);
        configure();
        stillMissing.reload();

        // In the file at once, not with the next autosave.
        assertFalse(Files.readString(file).contains("desert"));
        assertTrue(stored().isQuiet(anna.getUniqueId()));
        assertTrue(stored().isPrivate(tom.getUniqueId()));
    }

    /** Nobody could ever finish such an advancement of a datapack. The others are still there. */
    @Test
    void anAdvancementWithAnEmptyRequirementIsLeftOut() {
        NamespacedKey broken = new NamespacedKey("club", "broken");
        serverHas(advancement(broken, List.of(List.of("a"), List.of("b"), List.of())),
                advancement(BIOMES, List.of(List.of("desert"), List.of("plains"))));
        stillMissing.reload();

        assertEquals(Set.of(anna.getUniqueId(), tom.getUniqueId()), whoHas("desert"));
        assertEquals(Set.of(), stored().whoHas(broken, List.of("a", "b")));
    }

    @Test
    void theWarningAboutABrokenFileSaysThatTheChoicesOfThePlayersAreLost() throws IOException {
        Files.writeString(file, "{\"broken");
        stillMissing.load();

        verify(logger).warning(contains("/missing private"));
    }

    /** /missing quiet can be typed again and again, and the file of a big server has some megabytes. */
    @Test
    void onlyTheChoiceForPrivacyIsSavedAtOnce() {
        stillMissing.save();
        stillMissing.toggleQuiet(anna);
        assertFalse(stored().isQuiet(anna.getUniqueId()));
        stillMissing.togglePrivate(anna);
        assertTrue(stored().isPrivate(anna.getUniqueId()));
        assertTrue(stored().isQuiet(anna.getUniqueId()));
    }

    private void configure() {
        ConfigValues values = ConfigValues.from(settings, bundled("lang/en.yml"));
        when(plugin.configValues()).thenReturn(values);
    }

    private Set<UUID> whoHas(String criterion) {
        stillMissing.save();
        return stored().whoHas(BIOMES, List.of(criterion));
    }

    private AdvancementMemory stored() {
        AdvancementMemory memory = new AdvancementMemory(file);
        memory.load(WORLD);
        return memory;
    }

    private void serverHas(Advancement... advancements) {
        bukkit.when(Bukkit::advancementIterator).thenAnswer(call -> List.of(advancements).iterator());
        for (Advancement advancement : advancements) {
            NamespacedKey key = advancement.getKey();
            bukkit.when(() -> Bukkit.getAdvancement(key)).thenReturn(advancement);
        }
    }

    private static Advancement advancement(NamespacedKey key, List<List<String>> parts) {
        List<AdvancementRequirement> each = parts.stream().map(part -> {
            AdvancementRequirement requirement = mock(AdvancementRequirement.class);
            when(requirement.getRequiredCriteria()).thenReturn(part);
            return requirement;
        }).toList();
        AdvancementRequirements all = mock(AdvancementRequirements.class);
        when(all.getRequirements()).thenReturn(each);
        Advancement advancement = mock(Advancement.class);
        when(advancement.getKey()).thenReturn(key);
        when(advancement.getDisplay()).thenReturn(mock(io.papermc.paper.advancement.AdvancementDisplay.class));
        when(advancement.getCriteria()).thenReturn(parts.stream().flatMap(Collection::stream).toList());
        when(advancement.getRequirements()).thenReturn(all);
        return advancement;
    }

    private static AdvancementProgress progress(NamespacedKey key) {
        Advancement advancement = mock(Advancement.class);
        when(advancement.getKey()).thenReturn(key);
        AdvancementProgress progress = mock(AdvancementProgress.class);
        when(progress.getAdvancement()).thenReturn(advancement);
        when(progress.getAwardedCriteria()).thenReturn(Set.of("desert"));
        return progress;
    }

    private static Player player() {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.hasPermission("withfriends.missing")).thenReturn(true);
        when(player.getAdvancementProgress(any())).thenAnswer(call -> progress(BIOMES));
        return player;
    }

    private static YamlConfiguration bundled(String name) {
        try {
            return YamlFiles.parseBundled(Files.readString(Path.of("src/main/resources").resolve(name), StandardCharsets.UTF_8));
        } catch (IOException exception) {
            throw new java.io.UncheckedIOException(exception);
        }
    }
}
