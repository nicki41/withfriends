package de.withfriends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlayerDataStoreTest {
    @TempDir
    Path folder;
    private Path file;
    private PlayerDataStore store;

    @BeforeEach
    void setUp() {
        file = folder.resolve("players.json");
        store = new PlayerDataStore(file);
    }

    @Test
    void savesAndLoads() {
        Player player = player("Nick", 0, 0);
        store.joined(player);
        store.incrementDeaths(player);
        store.save();

        PlayerDataStore loaded = new PlayerDataStore(file);
        loaded.load();
        assertEquals(1, loaded.deaths(player.getUniqueId()));
        assertEquals(Optional.of(player.getUniqueId()), loaded.findByName("nick"));
    }

    /** The next save would overwrite the file, and with it everything that can still be repaired. */
    @Test
    void keepsAFileThatCannotBeRead() throws IOException {
        Files.writeString(file, "{\"broken");
        assertThrows(IllegalStateException.class, store::load);
        store.save();

        try (Stream<Path> files = Files.list(folder)) {
            Path kept = files.filter(path -> path.getFileName().toString().startsWith("players.json.broken-")).findFirst().orElseThrow();
            assertEquals("{\"broken", Files.readString(kept));
        }
    }

    @Test
    void newPlayersStartWithWhatTheServerCounted() {
        Player player = player("Nick", 7, 20 * 3600);
        store.joined(player);
        assertEquals(7, store.deaths(player.getUniqueId()));
        assertEquals(3600, store.playtimeSeconds(player.getUniqueId()));

        // Only once: the statistic goes on counting.
        when(player.getStatistic(Statistic.DEATHS)).thenReturn(50);
        store.joined(player);
        assertEquals(7, store.deaths(player.getUniqueId()));
    }

    @Test
    void playersOnlineWhenTheServerStopsWereLastSeenThen() {
        Player player = player("Nick", 0, 0);
        store.joined(player);
        store.closeSessions();

        assertNotNull(store.data(player.getUniqueId()).lastSeen);
    }

    @Test
    void findsThePlayerWhoUsedANameLast() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        store.data(first).name = "Nick";
        store.data(first).lastJoin = "2024-01-01T00:00:00Z";
        store.data(second).name = "Nick";
        store.data(second).lastJoin = "2026-01-01T00:00:00Z";

        assertEquals(Optional.of(second), store.findByName("NICK"));
    }

    @Test
    void namesOfThoseWhoWereHereLastComeFirst() {
        UUID early = UUID.randomUUID();
        UUID late = UUID.randomUUID();
        store.data(early).name = "Anna";
        store.data(early).lastJoin = "2026-01-01T00:00:00Z";
        store.data(late).name = "Tom";
        store.data(late).lastJoin = "2026-02-01T00:00:00Z";

        assertEquals(List.of("Tom", "Anna"), store.names(List.of(early, UUID.randomUUID(), late)));
    }

    @Test
    void topListIsSortedAndLeavesOutZero() {
        for (int deaths = 0; deaths < 5; deaths++) {
            store.joined(player("Player" + deaths, deaths, 0));
        }
        List<PlayerDataStore.TopEntry> top = store.top(store::deaths, 3);

        assertEquals(List.of(new PlayerDataStore.TopEntry("Player4", 4), new PlayerDataStore.TopEntry("Player3", 3),
                new PlayerDataStore.TopEntry("Player2", 2)), top);
        assertEquals(4, store.top(store::deaths, 10).size());
    }

    /**
     * Saving ends and starts every session. Players whose ids share a bucket of the map kept passing
     * each other in it, and the server stood still.
     */
    @Test
    void savingTheSessionsOfManyPlayersEnds() {
        for (int i = 0; i < 200; i++) {
            store.joined(player("Player" + i, 0, 0));
        }
        assertTimeoutPreemptively(Duration.ofSeconds(10), store::saveSessions);
        assertTimeoutPreemptively(Duration.ofSeconds(10), store::closeSessions);
    }

    private static Player player(String name, int deaths, int playedTicks) {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getName()).thenReturn(name);
        when(player.getStatistic(Statistic.DEATHS)).thenReturn(deaths);
        when(player.getStatistic(Statistic.PLAY_ONE_MINUTE)).thenReturn(playedTicks);
        return player;
    }
}
