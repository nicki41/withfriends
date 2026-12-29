package de.withfriends;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.advancement.Advancement;
import org.bukkit.advancement.AdvancementRequirement;

/**
 * Finds out which criteria of an advancement belong together. "Monsters Hunted" needs every one of
 * its mobs, "Monster Hunter" has the same list and needs any of them.
 */
final class AdvancementParts {
    private static final boolean TOLD_BY_SERVER = hasRequirements();

    private AdvancementParts() {
    }

    /** The advancement as a goal, or nothing if it has a single part or is never shown to players. */
    static Optional<Goal> read(Advancement advancement) {
        if (advancement.getDisplay() == null || advancement.getCriteria().size() < 2) {
            return Optional.empty();
        }
        Optional<List<List<String>>> known = TOLD_BY_SERVER
                ? Optional.of(FromServer.parts(advancement)) : fromServerFiles(advancement);
        return goal(advancement.getKey(), known.orElseGet(() -> eachOnItsOwn(advancement.getCriteria())), known.isPresent());
    }

    static Optional<Goal> goal(NamespacedKey key, List<List<String>> parts, boolean partsKnown) {
        // Datapacks can have an empty part. Nothing completes it, so nobody can ever get the advancement.
        boolean impossible = parts.stream().anyMatch(List::isEmpty);
        return parts.size() < 2 || impossible ? Optional.empty() : Optional.of(new Goal(key,
                parts.stream().sorted(Comparator.comparing(part -> part.getFirst())).toList(), partsKnown));
    }

    private static List<List<String>> eachOnItsOwn(Collection<String> criteria) {
        return criteria.stream().map(List::of).toList();
    }

    /**
     * Before 1.21.4 plugins can't ask for this. The advancements of the game are files in the server
     * jar, for those of datapacks there is nothing to look at.
     */
    private static Optional<List<List<String>>> fromServerFiles(Advancement advancement) {
        NamespacedKey key = advancement.getKey();
        String file = "data/" + key.getNamespace() + "/advancement/" + key.getKey() + ".json";
        try (InputStream stream = Bukkit.getServer().getClass().getClassLoader().getResourceAsStream(file)) {
            return stream == null ? Optional.empty()
                    : parse(new InputStreamReader(stream, StandardCharsets.UTF_8), Set.copyOf(advancement.getCriteria()));
        } catch (IOException | RuntimeException exception) {
            return Optional.empty();
        }
    }

    /** Nothing if the file has other criteria than the advancement: a datapack has replaced it. */
    static Optional<List<List<String>>> parse(Reader file, Set<String> criteria) {
        JsonObject advancement = JsonParser.parseReader(file).getAsJsonObject();
        if (!advancement.getAsJsonObject("criteria").keySet().equals(criteria)) {
            return Optional.empty();
        }
        JsonArray requirements = advancement.getAsJsonArray("requirements");
        if (requirements == null) {
            return Optional.of(eachOnItsOwn(criteria));
        }
        List<List<String>> parts = new ArrayList<>();
        for (JsonElement requirement : requirements) {
            parts.add(requirement.getAsJsonArray().asList().stream().map(JsonElement::getAsString).toList());
        }
        return Optional.of(parts);
    }

    private static boolean hasRequirements() {
        try {
            Advancement.class.getMethod("getRequirements");
            return true;
        } catch (NoSuchMethodException exception) {
            return false;
        }
    }

    /** Only loaded by servers that have these methods, 1.21.4 and newer. */
    private static final class FromServer {
        static List<List<String>> parts(Advancement advancement) {
            return advancement.getRequirements().getRequirements().stream()
                    .map(AdvancementRequirement::getRequiredCriteria)
                    .map(List::copyOf)
                    .toList();
        }
    }
}
