package de.withfriends;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

/**
 * Reads the plugin's YAML files and adds the settings that are missing in them - a server that
 * updates the plugin gets new options, with their comments, in its existing files.
 */
final class YamlFiles {

    /**
     * The files read from the plugin jar. Plugin managers can disable and enable the plugin again,
     * and the server closes its jar in between.
     */
    private static final Map<String, String> BUNDLED_TEXTS = new HashMap<>();

    private YamlFiles() {
    }

    /**
     * Loads {@code file}, creating it from {@code bundledText} (the file in the plugin jar) first if
     * it does not exist and adding what is missing otherwise. A file with a syntax error is left
     * exactly as it is; the result is empty then, and the caller uses {@link #parseBundled}.
     */
    static Optional<YamlConfiguration> loadAndComplete(Path file, String bundledText, Consumer<String> warn) {
        YamlConfiguration bundled = parseBundled(bundledText);
        YamlConfiguration current = new YamlConfiguration();
        current.options().width(1000);
        try {
            if (!Files.exists(file)) {
                write(file, bundledText);
                return Optional.of(bundled);
            }
            current.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
            if (!complete(current, bundled).isEmpty()) {
                write(file, current.saveToString());
            }
        } catch (InvalidConfigurationException exception) {
            warn.accept(file.getFileName() + " has a syntax error, the default settings are used until it is fixed: "
                    + exception.getMessage());
            return Optional.empty();
        } catch (IOException exception) {
            warn.accept("Could not read or write " + file + ": " + exception.getMessage());
        }
        current.setDefaults(bundled);
        return Optional.of(current);
    }

    /**
     * Copies every setting (with its comments) that {@code current} does not have from
     * {@code defaults} and returns the added paths. Existing values are never changed.
     */
    static List<String> complete(YamlConfiguration current, YamlConfiguration defaults) {
        List<String> added = new ArrayList<>();
        for (String path : defaults.getKeys(true)) {
            if (current.contains(path, true) || hasValueInsteadOfSection(current, path)) {
                continue;
            }
            if (defaults.isConfigurationSection(path)) {
                current.createSection(path);
            } else {
                current.set(path, defaults.get(path));
            }
            current.setComments(path, defaults.getComments(path));
            current.setInlineComments(path, defaults.getInlineComments(path));
            added.add(path);
        }
        return added;
    }

    /** True for {@code sleep.mode} if the file has {@code sleep: false} - setting it would replace that value. */
    private static boolean hasValueInsteadOfSection(YamlConfiguration current, String path) {
        for (int dot = path.indexOf('.'); dot >= 0; dot = path.indexOf('.', dot + 1)) {
            String parent = path.substring(0, dot);
            if (current.contains(parent, true) && !current.isConfigurationSection(parent)) {
                return true;
            }
        }
        return false;
    }

    /** The content of a file in the plugin jar. */
    static String bundledText(Plugin plugin, String name) {
        return BUNDLED_TEXTS.computeIfAbsent(name, key -> read(plugin, key));
    }

    private static String read(Plugin plugin, String name) {
        try (InputStream resource = plugin.getResource(name)) {
            if (resource == null) {
                throw new IllegalStateException(name + " is missing in the plugin jar");
            }
            return new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    static YamlConfiguration parseBundled(String text) {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(text);
        } catch (InvalidConfigurationException exception) {
            throw new IllegalStateException("Broken file in the plugin jar", exception);
        }
        return yaml;
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }
}
