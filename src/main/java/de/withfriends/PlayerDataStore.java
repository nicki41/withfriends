package de.withfriends;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToLongFunction;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;

final class PlayerDataStore {
    private static final Type JSON_TYPE = new TypeToken<Map<String, PlayerRecord>>() { }.getType();
    private static final int TICKS_PER_SECOND = 20;

    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final Path file;
    private final Map<UUID, PlayerRecord> players = new ConcurrentHashMap<>();
    private final Map<UUID, Long> sessions = new ConcurrentHashMap<>();

    PlayerDataStore(Path file) {
        this.file = file;
    }

    void load() {
        if (!Files.exists(file)) {
            return;
        }
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            Map<String, PlayerRecord> loaded = gson.fromJson(json, JSON_TYPE);
            if (loaded == null) {
                return;
            }
            loaded.forEach((uuid, data) -> {
                try {
                    players.put(UUID.fromString(uuid), data == null ? new PlayerRecord() : data);
                } catch (IllegalArgumentException ignored) {
                    // Ignore malformed UUID entries instead of preventing plugin startup.
                }
            });
        } catch (IOException | RuntimeException exception) {
            throw new IllegalStateException("Could not read players.json" + keepBrokenFile(file), exception);
        }
    }

    /**
     * Moves a file that can't be read out of the way. The next save would overwrite it otherwise, and
     * with it everything that could still be repaired by hand.
     *
     * @return the end of the log message
     */
    static String keepBrokenFile(Path file) {
        Path backup = file.resolveSibling(file.getFileName() + ".broken-" + System.currentTimeMillis());
        try {
            Files.move(file, backup);
            return " (kept as " + backup.getFileName() + ")";
        } catch (IOException exception) {
            return " (and could not keep a copy: " + exception.getMessage() + ")";
        }
    }

    void save() {
        try {
            Map<String, PlayerRecord> serializable = new HashMap<>();
            players.forEach((uuid, data) -> serializable.put(uuid.toString(), data));
            replaceFile(file, gson.toJson(serializable));
        } catch (IOException exception) {
            throw new IllegalStateException("Could not save players.json", exception);
        }
    }

    /** Writes to a second file first, so that a crash never leaves half of the content behind. */
    static void replaceFile(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temporary, content, StandardCharsets.UTF_8);
        try {
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    void joined(Player player) {
        boolean known = players.containsKey(player.getUniqueId());
        PlayerRecord data = data(player.getUniqueId());
        data.name = player.getName();
        data.lastJoin = Instant.now().toString();
        if (!known) {
            // The server counted before this plugin did, continue from there.
            data.deaths = player.getStatistic(Statistic.DEATHS);
            data.playtimeSeconds = player.getStatistic(Statistic.PLAY_ONE_MINUTE) / TICKS_PER_SECOND;
        }
        sessions.put(player.getUniqueId(), System.currentTimeMillis());
    }

    void left(Player player) {
        endSession(player.getUniqueId());
        data(player.getUniqueId()).name = player.getName();
    }

    /** Ends the session of everyone who is still online when the server stops. */
    void closeSessions() {
        List.copyOf(sessions.keySet()).forEach(this::endSession);
    }

    /** Adds the running sessions to the saved playtime, so that a crash costs a few minutes at most. */
    void saveSessions() {
        // A copy: starting a session again puts it behind the others in the map, where a running
        // iteration finds it once more - and never ends.
        for (UUID uuid : List.copyOf(sessions.keySet())) {
            if (addSessionTime(uuid)) {
                sessions.put(uuid, System.currentTimeMillis());
            }
        }
        save();
    }

    int incrementDeaths(Player player) {
        PlayerRecord data = data(player.getUniqueId());
        data.name = player.getName();
        return ++data.deaths;
    }

    int deaths(UUID uuid) {
        PlayerRecord data = players.get(uuid);
        return data == null ? 0 : data.deaths;
    }

    long playtimeSeconds(UUID uuid) {
        PlayerRecord data = players.get(uuid);
        Long started = sessions.get(uuid);
        long activeSession = started == null ? 0 : Math.max(0, (System.currentTimeMillis() - started) / 1000);
        return (data == null ? 0 : data.playtimeSeconds) + activeSession;
    }

    /** The player with this name, online or not; the one seen last if the name changed hands. */
    Optional<UUID> findByName(String name) {
        return players.entrySet().stream()
                .filter(entry -> entry.getValue().name != null && entry.getValue().name.equalsIgnoreCase(name))
                .max(Comparator.comparing(entry -> entry.getValue().lastJoin == null ? "" : entry.getValue().lastJoin))
                .map(Map.Entry::getKey);
    }

    /** The names of these players, those who were here last first. */
    List<String> names(Collection<UUID> uuids) {
        return uuids.stream().map(players::get)
                .filter(data -> data != null && data.name != null)
                .sorted(Comparator.comparing((PlayerRecord data) -> data.lastJoin == null ? "" : data.lastJoin).reversed())
                .map(data -> data.name)
                .toList();
    }

    /** The players with the highest values above zero, highest first. */
    List<TopEntry> top(ToLongFunction<UUID> value, int limit) {
        return players.entrySet().stream()
                .map(entry -> new TopEntry(entry.getValue().name, value.applyAsLong(entry.getKey())))
                .filter(entry -> entry.value() > 0 && entry.name() != null)
                .sorted(Comparator.comparingLong(TopEntry::value).reversed().thenComparing(TopEntry::name))
                .limit(limit)
                .toList();
    }

    record TopEntry(String name, long value) {
    }

    PlayerRecord data(UUID uuid) {
        return players.computeIfAbsent(uuid, ignored -> new PlayerRecord());
    }

    static final class PlayerRecord {
        String name = "Unknown";
        int deaths;
        long playtimeSeconds;
        String lastJoin;
        String lastSeen;
    }

    private void endSession(UUID uuid) {
        addSessionTime(uuid);
        data(uuid).lastSeen = Instant.now().toString();
    }

    private boolean addSessionTime(UUID uuid) {
        Long started = sessions.remove(uuid);
        if (started == null) {
            return false;
        }
        data(uuid).playtimeSeconds += Math.max(0, (System.currentTimeMillis() - started) / 1000);
        return true;
    }
}
