package de.withfriends;

import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.ItemStack;

/**
 * Names the parts of an advancement. Minecraft calls them "minecraft:ice_spikes" or "apple"; what is
 * shown is the text key of that biome, mob or item, which the game of every player translates itself.
 */
final class PartNames {
    /** What the parts of an advancement are. If two fit equally well, the first one is taken. */
    enum Kind { BIOME, ENTITY, ITEM }

    private static final Pattern ARMOR_TRIM = Pattern.compile("([a-z]+)_armor_trim_smithing_template");

    private final BiFunction<Kind, NamespacedKey, String> textKeys;
    private final BiFunction<NamespacedKey, String, String> ownNames;

    /**
     * @param textKeys the text key of a biome, mob or item, or null if there is none with this id
     * @param ownNames the name of a part in the language file by advancement and criterion, or null
     */
    PartNames(BiFunction<Kind, NamespacedKey, String> textKeys, BiFunction<NamespacedKey, String, String> ownNames) {
        this.textKeys = textKeys;
        this.ownNames = ownNames;
    }

    /**
     * What most parts of a goal are, or null if none is anything known. A chicken is a mob to breed
     * and a food; what else is on the list decides.
     */
    Kind kindOf(Goal goal) {
        List<String> criteria = goal.parts().stream().flatMap(Collection::stream).toList();
        Map<Kind, Long> hits = Arrays.stream(Kind.values()).collect(Collectors.toMap(kind -> kind,
                kind -> criteria.stream().filter(criterion -> textKey(kind, criterion) != null).count()));
        return Arrays.stream(Kind.values()).filter(kind -> hits.get(kind) > 0)
                .max(Comparator.comparing((Kind kind) -> hits.get(kind)).thenComparing(Comparator.reverseOrder()))
                .orElse(null);
    }

    Component name(NamespacedKey advancement, String criterion, Kind kind) {
        String own = ownNames.apply(advancement, criterion);
        if (own != null) {
            return Component.text(own);
        }
        Matcher trim = ARMOR_TRIM.matcher(criterion);
        if (trim.find()) {
            return translated("trim_pattern.minecraft." + trim.group(1), trim.group(1) + "_armor_trim");
        }
        String key = textKey(kind, criterion);
        if (key == null) {
            key = Arrays.stream(Kind.values()).map(other -> textKey(other, criterion)).filter(Objects::nonNull)
                    .findFirst().orElse(null);
        }
        return key == null ? Component.text(readable(criterion)) : translated(key, criterion);
    }

    private static Component translated(String key, String criterion) {
        return Component.translatable().key(key).fallback(readable(criterion)).build();
    }

    private String textKey(Kind kind, String criterion) {
        NamespacedKey id = kind == null ? null : id(criterion);
        return id == null ? null : textKeys.apply(kind, id);
    }

    /** The id a criterion is named after, or null if it is not named like one. */
    static NamespacedKey id(String criterion) {
        return criterion.isEmpty() ? null : NamespacedKey.fromString(criterion);
    }

    /** "minecraft:ice_spikes" as "Ice Spikes", for what has no name anywhere. */
    static String readable(String criterion) {
        String words = criterion.substring(criterion.lastIndexOf(':') + 1);
        words = words.substring(words.lastIndexOf('/') + 1).replaceAll("[_\\s-]+", " ").trim();
        return words.isEmpty() ? criterion : Arrays.stream(words.split(" "))
                .map(word -> word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1))
                .collect(Collectors.joining(" "));
    }

    /** The text keys of the running server. */
    static String serverTextKey(Kind kind, NamespacedKey id) {
        return switch (kind) {
            case BIOME -> Registry.BIOME.get(id) == null ? null
                    : "biome." + id.getNamespace() + "." + id.getKey().replace('/', '.');
            case ENTITY -> {
                EntityType type = Registry.ENTITY_TYPE.get(id);
                yield type == null ? null : type.translationKey();
            }
            case ITEM -> {
                Material material = item(id);
                yield material == null ? null : new ItemStack(material).translationKey();
            }
        };
    }

    /** An item that stands for the part in a chest menu, or null if there is none. */
    static Material icon(Kind kind, String criterion) {
        Matcher trim = ARMOR_TRIM.matcher(criterion);
        if (trim.find()) {
            return item(NamespacedKey.minecraft(trim.group()));
        }
        NamespacedKey id = id(criterion);
        if (kind == null || id == null) {
            return null;
        }
        return switch (kind) {
            case BIOME -> Material.MAP;
            case ENTITY -> item(new NamespacedKey(id.getNamespace(), id.getKey() + "_spawn_egg"));
            case ITEM -> item(id);
        };
    }

    private static Material item(NamespacedKey id) {
        Material material = Registry.MATERIAL.get(id);
        return material == null || material.isAir() || !material.isItem() ? null : material;
    }
}
