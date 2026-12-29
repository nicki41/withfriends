package de.withfriends;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.annotations.SerializedName;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.bukkit.NamespacedKey;

/**
 * Remembers which parts of advancements every player has. The server only tells it about players who
 * are online, and a friend who has been somewhere is worth asking when they are not.
 */
final class AdvancementMemory {
    private final Gson gson = new Gson();
    private final Path file;
    private Data data = new Data();
    private boolean changed;

    AdvancementMemory(Path file) {
        this.file = file;
    }

    /**
     * @param world the main world, where the server keeps the progress. Everyone starts from zero in a
     *              new one, so what was remembered for another one is forgotten
     */
    void load(UUID world) {
        try {
            if (Files.exists(file)) {
                Data loaded = gson.fromJson(Files.readString(file, StandardCharsets.UTF_8), Data.class);
                if (loaded == null || loaded.players == null) {
                    throw new JsonParseException("There is nothing in it");
                }
                data = loaded;
                data.players.values().removeIf(player -> player == null);
            }
        } catch (IOException | RuntimeException exception) {
            throw new IllegalStateException("Could not read advancements.json" + PlayerDataStore.keepBrokenFile(file), exception);
        } finally {
            if (!world.equals(data.world)) {
                forgetEveryone();
                data.world = world;
                changed = true;
            }
        }
    }

    /** Writes the file if there is anything new in it. */
    void save() {
        if (!changed) {
            return;
        }
        data.players.values().removeIf(PlayerMemory::isEmpty);
        try {
            PlayerDataStore.replaceFile(file, gson.toJson(data));
            changed = false;
        } catch (IOException exception) {
            throw new IllegalStateException("Could not save advancements.json", exception);
        }
    }

    /** Replaces what is remembered of a player by what they have now. */
    void remember(UUID player, Map<NamespacedKey, ? extends Collection<String>> criteria) {
        if (isPrivate(player)) {
            return;
        }
        Map<String, Set<String>> found = new HashMap<>();
        criteria.forEach((advancement, had) -> {
            if (!had.isEmpty()) {
                found.put(advancement.asString(), new HashSet<>(had));
            }
        });
        PlayerMemory memory = of(player);
        if (!found.equals(memory.found())) {
            memory.found = found;
            changed = true;
        }
    }

    void add(UUID player, NamespacedKey advancement, String criterion) {
        if (isPrivate(player)) {
            return;
        }
        PlayerMemory memory = of(player);
        if (memory.found == null) {
            memory.found = new HashMap<>();
        }
        changed |= memory.found.computeIfAbsent(advancement.asString(), key -> new HashSet<>()).add(criterion);
    }

    /** Forgets what a player has, but not their settings. */
    void forget(UUID player) {
        PlayerMemory memory = data.players.get(player);
        if (memory != null && memory.found != null) {
            memory.found = null;
            changed = true;
        }
    }

    void forgetEveryone() {
        data.players.keySet().forEach(this::forget);
    }

    /** Everyone who has a part, that is one of its criteria. */
    Set<UUID> whoHas(NamespacedKey advancement, Collection<String> part) {
        String key = advancement.asString();
        return data.players.entrySet().stream()
                .filter(player -> !Collections.disjoint(player.getValue().found().getOrDefault(key, Set.of()), part))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    /** Whether the player wants no line above the hotbar. */
    boolean isQuiet(UUID player) {
        PlayerMemory memory = data.players.get(player);
        return memory != null && memory.quiet;
    }

    void setQuiet(UUID player, boolean quiet) {
        of(player).quiet = quiet;
        changed = true;
    }

    /** Whether the player does not want others to see what they have. Nothing is remembered of them. */
    boolean isPrivate(UUID player) {
        PlayerMemory memory = data.players.get(player);
        return memory != null && memory.hidden;
    }

    void setPrivate(UUID player, boolean hidden) {
        PlayerMemory memory = of(player);
        memory.hidden = hidden;
        memory.found = null;
        changed = true;
    }

    private PlayerMemory of(UUID player) {
        return data.players.computeIfAbsent(player, key -> new PlayerMemory());
    }

    private static final class Data {
        UUID world;
        Map<UUID, PlayerMemory> players = new HashMap<>();
    }

    private static final class PlayerMemory {
        boolean quiet;
        @SerializedName("private")
        boolean hidden;
        /** The criteria a player has, by advancement. Null if there are none. */
        Map<String, Set<String>> found;

        Map<String, Set<String>> found() {
            return found == null ? Map.of() : found;
        }

        boolean isEmpty() {
            return !quiet && !hidden && found().isEmpty();
        }
    }
}
