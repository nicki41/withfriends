package de.withfriends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import de.withfriends.PartNames.Kind;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PartNamesTest {
    private static final NamespacedKey ADVANCEMENT = NamespacedKey.minecraft("husbandry/complete_catalogue");
    /** Chicken and rabbit are mobs and food. */
    private static final Map<Kind, Set<String>> KNOWN = Map.of(
            Kind.BIOME, Set.of("minecraft:ice_spikes", "minecraft:desert", "terralith:sky/islands"),
            Kind.ENTITY, Set.of("minecraft:chicken", "minecraft:rabbit", "minecraft:cow"),
            Kind.ITEM, Set.of("minecraft:chicken", "minecraft:rabbit", "minecraft:apple"));

    private final PartNames names = new PartNames(
            (kind, id) -> KNOWN.get(kind).contains(id.asString()) ? kind + "." + id.asString() : null,
            (advancement, part) -> part.equals("minecraft:tabby") ? "Tabby Cat" : null);

    @Test
    void theRestOfTheListDecidesWhetherAChickenIsAMobOrFood() {
        assertEquals(Kind.ENTITY, names.kindOf(goal("minecraft:chicken", "minecraft:rabbit", "minecraft:cow")));
        assertEquals(Kind.ITEM, names.kindOf(goal("chicken", "rabbit", "apple")));
        assertEquals(Kind.BIOME, names.kindOf(goal("minecraft:desert", "minecraft:ice_spikes")));
        assertEquals(Kind.ENTITY, names.kindOf(goal("chicken", "rabbit")));
        assertNull(names.kindOf(goal("minecraft:tabby", "Not An Id")));
    }

    @Test
    void biomesMobsAndItemsAreTranslatedByTheGame() {
        assertTranslated("BIOME.minecraft:ice_spikes", "Ice Spikes", names.name(ADVANCEMENT, "minecraft:ice_spikes", Kind.BIOME));
        assertTranslated("ITEM.minecraft:chicken", "Chicken", names.name(ADVANCEMENT, "chicken", Kind.ITEM));
        assertTranslated("ENTITY.minecraft:chicken", "Chicken", names.name(ADVANCEMENT, "chicken", Kind.ENTITY));
        // One mob in a list of food.
        assertTranslated("ENTITY.minecraft:cow", "Cow", names.name(ADVANCEMENT, "cow", Kind.ITEM));
        assertTranslated("trim_pattern.minecraft.spire", "Spire Armor Trim", names.name(ADVANCEMENT,
                "armor_trimmed_minecraft:spire_armor_trim_smithing_template_smithing_trim", null));
    }

    @Test
    void whatMinecraftHasNoTextForComesFromTheLanguageFile() {
        assertEquals(Component.text("Tabby Cat"), names.name(ADVANCEMENT, "minecraft:tabby", null));
        assertEquals("Find The Cave", assertInstanceOf(TextComponent.class, names.name(ADVANCEMENT, "find_the_cave", null)).content());
    }

    @ParameterizedTest
    @CsvSource({"minecraft:ice_spikes, Ice Spikes", "apple, Apple", "pack:areas/old-mine, Old Mine", "Kill 10 mobs, Kill 10 Mobs", "'', ''", "minecraft:, minecraft:"})
    void readableNames(String criterion, String expected) {
        assertEquals(expected, PartNames.readable(criterion));
    }

    /** The variants of Minecraft 1.21 to 26.4, which have no text in the game. */
    @ParameterizedTest
    @ValueSource(strings = {"en", "de"})
    void everyCatWolfAndFrogHasAName(String language) {
        YamlConfiguration lang = YamlConfiguration.loadConfiguration(new InputStreamReader(
                PartNamesTest.class.getResourceAsStream("/lang/" + language + ".yml"), StandardCharsets.UTF_8));
        ConfigValues values = ConfigValues.from(new YamlConfiguration(), lang);
        Map<String, List<String>> variants = Map.of(
                "complete_catalogue", List.of("all_black", "black", "british_shorthair", "calico", "jellie", "persian", "ragdoll", "red", "siamese", "tabby", "white"),
                "whole_pack", List.of("ashen", "black", "chestnut", "pale", "rusty", "snowy", "spotted", "striped", "woods"),
                "leash_all_frog_variants", List.of("cold", "temperate", "warm"));

        variants.forEach((advancement, parts) -> parts.forEach(part ->
                assertNotNull(values.partName(NamespacedKey.minecraft("husbandry/" + advancement), "minecraft:" + part), part)));
        assertNull(values.partName(NamespacedKey.minecraft("adventure/adventuring_time"), "minecraft:desert"));
    }

    private static void assertTranslated(String key, String fallback, Component name) {
        TranslatableComponent translatable = assertInstanceOf(TranslatableComponent.class, name);
        assertEquals(key, translatable.key());
        assertEquals(fallback, translatable.fallback());
    }

    private static Goal goal(String... criteria) {
        return AdvancementParts.goal(ADVANCEMENT, Arrays.stream(criteria).map(List::of).toList(), true).orElseThrow();
    }
}
