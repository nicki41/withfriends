package de.withfriends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class YamlFilesTest {

    private static final String BUNDLED = """
            # Language of all texts.
            language: en

            sleep:
              # percent or fixed
              mode: percent
              percent: 50

            telemetry:
              enabled: true
            """;

    @TempDir
    Path folder;
    private final List<String> warnings = new ArrayList<>();

    @Test
    void createsMissingFileExactlyAsBundled() throws IOException {
        Path file = folder.resolve("sub/config.yml");
        YamlConfiguration yaml = YamlFiles.loadAndComplete(file, BUNDLED, warnings::add).orElseThrow();

        assertEquals(BUNDLED, Files.readString(file));
        assertEquals("en", yaml.getString("language"));
    }

    @Test
    void addsMissingSettingsWithCommentsAndKeepsExistingOnes() throws IOException {
        Path file = write("""
                # my own note
                telemetry:
                  enabled: false
                """);
        YamlConfiguration yaml = YamlFiles.loadAndComplete(file, BUNDLED, warnings::add).orElseThrow();

        assertFalse(yaml.getBoolean("telemetry.enabled"));
        assertEquals("percent", yaml.getString("sleep.mode"));
        String written = Files.readString(file);
        assertTrue(written.contains("# my own note"), written);
        assertTrue(written.contains("  # percent or fixed\n  mode: percent"), written);
        assertTrue(written.contains("telemetry:\n  enabled: false"), written);
    }

    @Test
    void doesNotTouchCompleteFile() throws IOException {
        String content = "language:   'de'\nsleep: {mode: fixed, percent: 2}\ntelemetry: {enabled: true}\n";
        Path file = write(content);
        YamlFiles.loadAndComplete(file, BUNDLED, warnings::add);

        assertEquals(content, Files.readString(file));
    }

    @Test
    void reportsAndKeepsBrokenFile() throws IOException {
        String broken = "language: de\n\tsleep: [\n";
        Path file = write(broken);
        Optional<YamlConfiguration> yaml = YamlFiles.loadAndComplete(file, BUNDLED, warnings::add);

        assertEquals(broken, Files.readString(file));
        assertTrue(yaml.isEmpty());
        assertEquals(1, warnings.size());
    }

    @Test
    void doesNotReplaceValueWithSection() throws IOException {
        Path file = write("sleep: false\n");
        YamlConfiguration yaml = YamlFiles.loadAndComplete(file, BUNDLED, warnings::add).orElseThrow();

        assertEquals("false", yaml.getString("sleep"));
    }

    private Path write(String content) throws IOException {
        Path file = folder.resolve("config.yml");
        Files.writeString(file, content);
        return file;
    }
}
