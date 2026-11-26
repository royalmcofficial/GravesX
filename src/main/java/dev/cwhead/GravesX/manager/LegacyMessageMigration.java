package dev.cwhead.GravesX.manager;

import com.ranull.graves.Graves;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Imports default messages from the legacy config layout into the bundled English language file.
 */
final class LegacyMessageMigration {
    private static final String BUNDLED_LANGUAGE_RESOURCE = "config/language/en-US.yml";
    private static final String LEGACY_MESSAGE_PATH = "settings.default.default.message";
    private static final String LEGACY_GUI_TITLE_PATH = "settings.default.default.gui.grave.title";

    private LegacyMessageMigration() {
    }

    static void importIfMissing(Graves plugin, File dataFolder, File configFolder) {
        Path dataPath = dataFolder.toPath();
        Path configPath = configFolder.toPath();
        Path destination = configPath.resolve("language").resolve("en-US.yml");

        if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }

        Path rootConfig = dataPath.resolve("config.yml");
        Path source = Files.exists(rootConfig, LinkOption.NOFOLLOW_LINKS)
                ? rootConfig
                : configPath.resolve("grave.yml");
        if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }

        YamlConfiguration legacy = loadLegacyFile(source);
        YamlConfiguration language = loadBundledLanguage(plugin);
        ConfigurationSection legacyMessages = legacy.getConfigurationSection(LEGACY_MESSAGE_PATH);

        ConfigurationSection languageMessages = language.getConfigurationSection("message");
        if (languageMessages == null) {
            Object existingMessage = language.get("message");
            if (existingMessage != null) {
                language.set("message", null);
            }
            languageMessages = language.createSection("message");
        }

        int importedValues = legacyMessages == null
                ? 0
                : copyLeaves(legacyMessages, languageMessages);

        if (legacy.contains(LEGACY_GUI_TITLE_PATH, true)) {
            Object legacyTitle = legacy.get(LEGACY_GUI_TITLE_PATH);
            if (legacyTitle != null) {
                setLegacyValue(languageMessages, "gui.title", legacyTitle);
                importedValues++;
            }
        }

        if (importedValues == 0) {
            return;
        }

        Path temporary = null;
        try {
            Path languageDirectory = destination.getParent();
            Files.createDirectories(languageDirectory);
            temporary = Files.createTempFile(languageDirectory, ".en-US.yml-import-", ".tmp");
            Files.writeString(
                    temporary,
                    language.saveToString(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING
            );

            try {
                Files.move(temporary, destination);
                temporary = null;
            } catch (FileAlreadyExistsException alreadyCreated) {
                plugin.getLogger().info("Legacy message import skipped because a language file already exists at "
                        + destination.toAbsolutePath());
                return;
            }

            plugin.getLogger().info("Imported " + importedValues + " legacy message value(s) from "
                    + source.toAbsolutePath() + " into " + destination.toAbsolutePath());
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to import legacy messages from "
                    + source.toAbsolutePath() + " into " + destination.toAbsolutePath(), exception);
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException exception) {
                    throw new IllegalStateException("Unable to remove staged legacy-message file "
                            + temporary.toAbsolutePath(), exception);
                }
            }
        }
    }

    private static YamlConfiguration loadLegacyFile(Path source) {
        YamlConfiguration configuration = new YamlConfiguration();
        configuration.options().parseComments(true);
        try {
            configuration.load(source.toFile());
            return configuration;
        } catch (IOException | InvalidConfigurationException exception) {
            throw new IllegalStateException("Unable to strictly load legacy message source "
                    + source.toAbsolutePath(), exception);
        }
    }

    private static YamlConfiguration loadBundledLanguage(Graves plugin) {
        try (InputStream resource = plugin.getResource(BUNDLED_LANGUAGE_RESOURCE)) {
            if (resource == null) {
                throw new IllegalStateException("Bundled language resource is missing: "
                        + BUNDLED_LANGUAGE_RESOURCE);
            }

            YamlConfiguration configuration = new YamlConfiguration();
            configuration.options().parseComments(true);
            configuration.loadFromString(new String(resource.readAllBytes(), StandardCharsets.UTF_8));
            return configuration;
        } catch (IOException | InvalidConfigurationException exception) {
            throw new IllegalStateException("Unable to strictly load bundled language resource "
                    + BUNDLED_LANGUAGE_RESOURCE, exception);
        }
    }

    private static int copyLeaves(ConfigurationSection source, ConfigurationSection destination) {
        int count = 0;
        for (String key : source.getKeys(false)) {
            Object value = source.get(key);
            if (value instanceof ConfigurationSection sourceChild) {
                ConfigurationSection destinationChild = destination.getConfigurationSection(key);
                if (destinationChild == null) {
                    Object existing = destination.get(key);
                    if (existing != null) {
                        destination.set(key, null);
                    }
                    destinationChild = destination.createSection(key);
                }
                count += copyLeaves(sourceChild, destinationChild);
            } else if (value != null) {
                destination.set(key, value);
                count++;
            }
        }
        return count;
    }

    private static void setLegacyValue(ConfigurationSection destination, String path, Object value) {
        int separator = path.indexOf('.');
        if (separator < 0) {
            destination.set(path, value);
            return;
        }

        String sectionName = path.substring(0, separator);
        ConfigurationSection child = destination.getConfigurationSection(sectionName);
        if (child == null) {
            Object existing = destination.get(sectionName);
            if (existing != null) {
                destination.set(sectionName, null);
            }
            child = destination.createSection(sectionName);
        }
        setLegacyValue(child, path.substring(separator + 1), value);
    }
}
