package de.withfriends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ConfigValuesTest {
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-z-]+)}");

    @Test
    void languagesHaveTheSameTextsAndPlaceholders() {
        YamlConfiguration english = bundled("lang/en.yml");
        YamlConfiguration german = bundled("lang/de.yml");
        assertEquals(keys(english), keys(german));
        for (String key : keys(english)) {
            assertEquals(find(PLACEHOLDER, english.getString(key)), find(PLACEHOLDER, german.getString(key)), key);
        }
    }

    @Test
    void everyTextUsedInTheCodeExistsInTheLanguageFiles() throws IOException {
        Set<String> used = find(Pattern.compile("(?:message|plainText|lang\\.getString)\\(\\s*\"([a-z.-]+[a-z])\""), sources());
        Set<String> known = keys(bundled("lang/en.yml"));
        assertTrue(used.size() > 30, used::toString);
        used.removeAll(known);
        assertEquals(Set.of(), used);
    }

    /** Also the texts that are chosen between two paths. */
    @Test
    void everythingAboutMissingPartsIsInTheFiles() throws IOException {
        Set<String> used = find(Pattern.compile("\"(missing\\.[a-z.-]+[a-z])\""), sources());
        assertTrue(used.size() > 30, used::toString);
        used.removeAll(keys(bundled("lang/en.yml")));
        used.removeAll(keys(bundled("config.yml")));
        assertEquals(Set.of(), used);
    }

    @Test
    void everySettingUsedInTheCodeExistsInTheConfig() throws IOException {
        Set<String> known = keys(bundled("config.yml"));
        Set<String> used = find(Pattern.compile("(?:settings|config)\\.get(?:Boolean|Int|String|StringList)\\(\"([a-z.-]+[a-z])\""), sources());
        assertTrue(used.size() > 40, used::toString);
        find(Pattern.compile("enabled\\(\"([a-z-]+)\"\\)"), sources()).forEach(feature -> used.add("features." + feature));
        used.removeAll(known);
        assertEquals(Set.of(), used);
    }

    /**
     * A comment belongs to the setting below it. One at the end of a section would end up behind the
     * settings that a later version adds.
     */
    @ParameterizedTest
    @ValueSource(strings = {"config.yml", "lang/en.yml", "lang/de.yml"})
    void everyCommentHasItsSettingBelow(String name) throws IOException {
        List<String> lines = Files.readAllLines(Path.of("src/main/resources").resolve(name));
        for (int line = 0; line < lines.size(); line++) {
            if (lines.get(line).strip().startsWith("#")) {
                List<String> below = lines.subList(line, lines.size()).stream()
                        .filter(text -> !text.isBlank() && !text.strip().startsWith("#")).limit(1).toList();
                assertEquals(List.of(indentation(lines.get(line))), below.stream().map(ConfigValuesTest::indentation).toList(), lines.get(line));
            }
        }
    }

    private static int indentation(String line) {
        return line.length() - line.stripLeading().length();
    }

    @ParameterizedTest
    @ValueSource(strings = {"hello", "<red>x", "</white>", "back\\", "a\\\\", "\\<b>", "back\\slash", "{player}"})
    void textTypedByPlayersIsShownAsTyped(String reason) {
        ConfigValues values = ConfigValues.from(bundled("config.yml"), bundled("lang/en.yml"));
        Component message = values.message("afk.now-reason", "", Map.of("reason", ConfigValues.escape(reason)), false);

        assertEquals("{player} is now AFK: " + reason, plain(message));
    }

    @Test
    void textWithOldColorCodesIsShownInsteadOfFailing() {
        YamlConfiguration lang = new YamlConfiguration();
        lang.set("afk.now", "§7{player}");
        ConfigValues values = ConfigValues.from(new YamlConfiguration(), lang);

        assertEquals("§7Nick", plain(values.message("afk.now", "", Map.of("player", "Nick"), false)));
    }

    @Test
    void extraWorldsKeepTheirNameAndCanGetANicerOne() {
        YamlConfiguration lang = bundled("lang/de.yml");
        ConfigValues values = ConfigValues.from(bundled("config.yml"), lang);

        assertEquals("Oberwelt", values.worldLabel("overworld", "world"));
        assertEquals("farmworld", values.worldLabel("custom", "farmworld"));
        lang.set("worlds.farmworld", "Farmwelt");
        assertEquals("Farmwelt", values.worldLabel("custom", "farmworld"));
    }

    @Test
    void searchRadiusIsLimited() {
        YamlConfiguration settings = new YamlConfiguration();
        settings.set("death-chest.search-radius", 5000);
        settings.set("death-chest.lava-radius", -3);
        ConfigValues values = ConfigValues.from(settings, new YamlConfiguration());

        assertEquals(16, values.deathChestSearchRadius());
        assertEquals(0, values.deathChestLavaRadius());
    }

    @Test
    void placeholdersCanBeNamesThatTheGameTranslates() {
        ConfigValues values = ConfigValues.from(bundled("config.yml"), bundled("lang/en.yml"));
        Component biome = Component.translatable("biome.minecraft.ice_spikes");
        Component line = values.message("missing.progress.biome", Map.of("count", "12"), Map.of("part", biome));

        assertEquals("biome.minecraft.ice_spikes found, 12 biomes to go", plain(line));
        assertTrue(line.toString().contains("TranslatableComponent"), line::toString);
    }

    @Test
    void advancementsCanBeHidden() {
        YamlConfiguration settings = bundled("config.yml");
        ConfigValues values = ConfigValues.from(settings, new YamlConfiguration());
        NamespacedKey biomes = NamespacedKey.minecraft("adventure/adventuring_time");
        NamespacedKey datapack = new NamespacedKey("mypack", "collect/everything");
        assertTrue(values.missingLists(biomes));
        assertTrue(values.missingLists(datapack));
        assertFalse(values.missingLists(NamespacedKey.minecraft("adventure/salvage_sherd")));

        settings.set("missing.hidden", List.of("adventure/adventuring_time", "mypack:collect/everything"));
        assertFalse(values.missingLists(biomes));
        assertFalse(values.missingLists(datapack));
        settings.set("missing.hidden", List.of());
        settings.set("missing.include-datapack-advancements", false);
        assertTrue(values.missingLists(biomes));
        assertFalse(values.missingLists(datapack));
    }

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    private static Set<String> keys(YamlConfiguration yaml) {
        return yaml.getKeys(true).stream().filter(key -> !yaml.isConfigurationSection(key))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> find(Pattern pattern, String text) {
        Set<String> found = new TreeSet<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            found.add(matcher.group(1));
        }
        return found;
    }

    private static String sources() throws IOException {
        StringBuilder all = new StringBuilder();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                all.append(Files.readString(file));
            }
        }
        return all.toString();
    }

    private static YamlConfiguration bundled(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                ConfigValuesTest.class.getResourceAsStream("/" + name), StandardCharsets.UTF_8));
    }
}
