package org.misqzy.flectoneplaceholdercontrol.bukkit.config;

import org.bukkit.plugin.java.JavaPlugin;
import org.misqzy.flectoneplaceholdercontrol.common.config.migration.ConfigMigrations;
import org.misqzy.flectoneplaceholdercontrol.common.config.migration.VersionComparator;
import org.misqzy.flectoneplaceholdercontrol.common.config.migration.YamlNodeOps;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.logging.Logger;

/**
 * Comment-preserving configuration migrator with automatic pre-migration
 * backups under {@code backups/} and atomic temp-file writes.
 */
public final class ConfigMigrator {

    private static final String MAIN_CONFIG_RESOURCE = "config.yml";
    private static final String PLACEHOLDERS_RESOURCE = "placeholders.yml";
    private static final String INTEGRATIONS_RESOURCE = "integrations.yml";
    private static final String LEGACY_INTEGRATIONS_RESOURCE = "integrations.yaml";
    private static final String COMMANDS_RESOURCE = "commands.yml";
    private static final List<String> LOCALIZATION_RESOURCES = List.of(
            "localizations/messages_en.yml",
            "localizations/messages_ru.yml"
    );

    private static final String UNKNOWN_VERSION = "0.0.0";
    private static final String BACKUP_FOLDER = "backups";
    private static final int MAX_BACKUPS = 10;
    private static final DateTimeFormatter BACKUP_TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    private static final Set<String> USER_OWNED_PLACEHOLDER_MAPS = Set.of(
            "entries", "bars", "countdowns", "animations", "random-lists"
    );

    private final File dataFolder;
    private final Function<String, InputStream> resourceProvider;
    private final Logger logger;
    private final Yaml composer;
    private final Yaml serializer;

    public ConfigMigrator(JavaPlugin plugin) {
        this(plugin.getDataFolder(), plugin::getResource, plugin.getLogger());
    }

    ConfigMigrator(File dataFolder, Function<String, InputStream> resourceProvider, Logger logger) {
        this.dataFolder = dataFolder;
        this.resourceProvider = resourceProvider;
        this.logger = logger;

        LoaderOptions loaderOptions = new LoaderOptions();
        loaderOptions.setProcessComments(true);
        this.composer = new Yaml(loaderOptions);
        this.serializer = new Yaml(YamlNodeOps.defaultDumperOptions());
    }

    public void migrateIfNeeded() {
        migrateLegacyIntegrationsFile(dataFolder, logger);
        File configFile = new File(dataFolder, MAIN_CONFIG_RESOURCE);
        if (!configFile.exists()) return;

        MappingNode bundledMain = readBundled(MAIN_CONFIG_RESOURCE);
        MappingNode diskMain = readDisk(configFile);
        if (bundledMain == null || diskMain == null) {
            logger.severe("Skipping config migration because config.yml could not be parsed cleanly.");
            return;
        }

        String bundledVersion = readVersion(bundledMain);
        String onDiskVersion = readVersion(diskMain);
        if (VersionComparator.compare(onDiskVersion, bundledVersion) >= 0) return;

        // Migrate secondary files BEFORE bumping config.yml's version so partial failures retry cleanly.
        boolean secondaryMigrated = true;
        for (String resource : LOCALIZATION_RESOURCES) {
            secondaryMigrated &= migrateOne(resource, onDiskVersion, bundledVersion, true, Set.of(), false);
        }
        secondaryMigrated &= migrateOne(INTEGRATIONS_RESOURCE, onDiskVersion, bundledVersion, true, Set.of(), false);
        secondaryMigrated &= migrateOne(COMMANDS_RESOURCE, onDiskVersion, bundledVersion, true, Set.of(), false);
        // placeholders.yml merges new top-level options and new module sections/settings without touching user-owned maps.
        secondaryMigrated &= migrateOne(PLACEHOLDERS_RESOURCE, onDiskVersion, bundledVersion, true, USER_OWNED_PLACEHOLDER_MAPS, false);

        boolean mainMigrated = migrateOne(MAIN_CONFIG_RESOURCE, onDiskVersion, bundledVersion, true, Set.of(), secondaryMigrated);
        boolean allMigrated = secondaryMigrated && mainMigrated;

        if (allMigrated) {
            logger.info("Configs migrated " + onDiskVersion + " -> " + bundledVersion
                    + " (backups in " + BACKUP_FOLDER + "/).");
        } else {
            logger.severe("Config migration " + onDiskVersion + " -> " + bundledVersion
                    + " only partially completed - version not bumped so failed files will retry on next startup.");
        }
    }

    private boolean migrateOne(String resourceName, String fromVersion, String toVersion,
                               boolean mergeMissingKeys, Set<String> skipDescendKeys, boolean bumpMainVersion) {
        File target = new File(dataFolder, resourceName);
        if (!target.exists()) return true;

        MappingNode bundled = readBundled(resourceName);
        if (bundled == null) {
            logger.severe("Skipping migration of " + resourceName + " - bundled resource could not be read.");
            return false;
        }

        MappingNode disk = readDisk(target);
        if (disk == null) {
            logger.severe("Skipping migration of " + resourceName + " - on-disk YAML could not be parsed.");
            return false;
        }

        boolean modified = ConfigMigrations.apply(resourceName, disk, bundled, fromVersion, toVersion, mergeMissingKeys, skipDescendKeys);
        if (bumpMainVersion && MAIN_CONFIG_RESOURCE.equals(resourceName)) {
            YamlNodeOps.putScalarString(disk, "version", toVersion);
            modified = true;
        }
        if (!modified) {
            return true;
        }

        if (!backup(resourceName, target)) {
            logger.severe("Skipping migration of " + resourceName + " - backup failed.");
            return false;
        }
        return write(target, disk);
    }

    private MappingNode readBundled(String resourceName) {
        try (InputStream in = resourceProvider.apply(resourceName)) {
            if (in == null) return null;
            return asMapping(composer.compose(new InputStreamReader(in, StandardCharsets.UTF_8)));
        } catch (IOException | YAMLException e) {
            logger.warning("Failed to read bundled " + resourceName + ": " + e.getMessage());
            return null;
        }
    }

    private MappingNode readDisk(File file) {
        try (InputStreamReader reader = new InputStreamReader(Files.newInputStream(file.toPath()), StandardCharsets.UTF_8)) {
            return asMapping(composer.compose(reader));
        } catch (IOException | YAMLException e) {
            logger.warning("Failed to read " + file.getName() + " for migration: " + e.getMessage());
            return null;
        }
    }

    private static MappingNode asMapping(Node node) {
        return node instanceof MappingNode mapping ? mapping : null;
    }

    private static String readVersion(MappingNode map) {
        String version = map != null ? YamlNodeOps.getScalarString(map, "version") : null;
        return version != null && !version.isBlank() ? version.trim() : UNKNOWN_VERSION;
    }

    private boolean backup(String resourceName, File target) {
        File folder = new File(dataFolder, BACKUP_FOLDER);
        String safeName = resourceName.replace('/', '_').replace('\\', '_');
        String stamp = LocalDateTime.now().format(BACKUP_TIMESTAMP);
        File backup = new File(folder, safeName + ".backup_" + stamp);
        int counter = 1;
        while (backup.exists()) {
            backup = new File(folder, safeName + ".backup_" + stamp + "_" + counter++);
        }
        try {
            Files.createDirectories(folder.toPath());
            Files.copy(target.toPath(), backup.toPath());
            pruneOldBackups(folder, logger);
            return true;
        } catch (IOException e) {
            logger.severe("Failed to back up " + target.getName() + ": " + e.getMessage());
            return false;
        }
    }

    static void pruneOldBackups(File backupDir, Logger logger) {
        if (backupDir == null || !backupDir.isDirectory()) return;
        File[] files = backupDir.listFiles(File::isFile);
        if (files == null || files.length <= MAX_BACKUPS) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified).thenComparing(File::getName));
        int toDelete = files.length - MAX_BACKUPS;
        for (int i = 0; i < toDelete; i++) {
            try {
                Files.deleteIfExists(files[i].toPath());
            } catch (IOException e) {
                if (logger != null) {
                    logger.warning("Failed to prune old backup " + files[i].getName() + ": " + e.getMessage());
                }
            }
        }
    }

    private boolean write(File target, MappingNode content) {
        Path tmp = null;
        try {
            tmp = Files.createTempFile(target.getParentFile().toPath(), target.getName() + ".", ".tmp");
            try (OutputStreamWriter out = new OutputStreamWriter(Files.newOutputStream(tmp), StandardCharsets.UTF_8)) {
                serializer.serialize(content, out);
            }
            moveAtomicallyWithFallback(tmp, target.toPath());
            return true;
        } catch (IOException e) {
            logger.severe("Failed to write migrated " + target.getName() + ": " + e.getMessage());
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException cleanupFailure) {
                    logger.warning("Failed to clean up " + tmp.getFileName() + ": " + cleanupFailure.getMessage());
                }
            }
            return false;
        }
    }

    /**
     * Seamlessly renames legacy {@code integrations.yaml} to {@code integrations.yml}
     * (keeping a pre-migration backup in {@code backups/}) if the new filename does
     * not exist yet.
     */
    public static boolean migrateLegacyIntegrationsFile(File dataFolder, Logger logger) {
        if (dataFolder == null) return false;
        File legacy = new File(dataFolder, LEGACY_INTEGRATIONS_RESOURCE);
        File modern = new File(dataFolder, INTEGRATIONS_RESOURCE);
        if (!legacy.isFile() || modern.exists()) return false;

        try {
            File backupDir = new File(dataFolder, BACKUP_FOLDER);
            Files.createDirectories(backupDir.toPath());
            String stamp = LocalDateTime.now().format(BACKUP_TIMESTAMP);
            File backup = new File(backupDir, LEGACY_INTEGRATIONS_RESOURCE + ".backup_" + stamp);
            int counter = 1;
            while (backup.exists()) {
                backup = new File(backupDir, LEGACY_INTEGRATIONS_RESOURCE + ".backup_" + stamp + "_" + counter++);
            }
            Files.copy(legacy.toPath(), backup.toPath());
            moveAtomicallyWithFallback(legacy.toPath(), modern.toPath());
            if (logger != null) {
                logger.info("Migrated legacy integrations.yaml -> integrations.yml (backup saved to " + BACKUP_FOLDER + "/" + backup.getName() + ").");
            }
            return true;
        } catch (IOException e) {
            if (logger != null) {
                logger.severe("Failed to migrate integrations.yaml -> integrations.yml: " + e.getMessage());
            }
            return false;
        }
    }

    static void moveAtomicallyWithFallback(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
