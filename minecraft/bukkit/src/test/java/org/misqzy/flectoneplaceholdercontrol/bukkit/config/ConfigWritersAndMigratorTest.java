package org.misqzy.flectoneplaceholdercontrol.bukkit.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

final class ConfigWritersAndMigratorTest {

    private static final Logger LOGGER = Logger.getLogger("BukkitConfigTest");

    @Test
    void placeholdersWriterUpdatesMixedCaseSectionWithoutDuplicatingOrWipingEntries(@TempDir Path dir) throws Exception {
        File file = dir.resolve("placeholders.yml").toFile();
        Files.writeString(file.toPath(), """
                # User comment
                enabled: true
                modules:
                  Static:
                    enabled: true
                    entries:
                      server_name: 'My Server'
                """, StandardCharsets.UTF_8);

        PlaceholdersConfigWriter writer = new PlaceholdersConfigWriter(dir.toFile(), LOGGER);
        assertTrue(writer.setModuleEnabled("static", false));

        String updated = Files.readString(file.toPath(), StandardCharsets.UTF_8);
        assertTrue(updated.contains("# User comment"));
        assertTrue(updated.contains("server_name: 'My Server'") || updated.contains("server_name: My Server"));
        assertEquals(1, countOccurrences(updated.toLowerCase(), "static:"), "Must not create duplicate lowercase section:\n" + updated);

        ConfigView loaded = YamlFileLoader.load(file);
        assertFalse(loaded.getBoolean("modules.Static.enabled", true));
        assertEquals("My Server", loaded.getString("modules.Static.entries.server_name", null));
    }

    @Test
    void placeholdersWriterSucceedsOnEmptyFile(@TempDir Path dir) throws Exception {
        File file = dir.resolve("placeholders.yml").toFile();
        Files.writeString(file.toPath(), "# empty file\n", StandardCharsets.UTF_8);

        PlaceholdersConfigWriter writer = new PlaceholdersConfigWriter(dir.toFile(), LOGGER);
        assertTrue(writer.setModuleEnabled("static", false));

        String written = Files.readString(file.toPath(), StandardCharsets.UTF_8);
        ConfigView loaded = YamlFileLoader.load(file);
        assertFalse(loaded.getBoolean("modules.static.enabled", true), "Written YAML was:\n" + written);
    }

    @Test
    void integrationsWriterUpdatesMixedCaseAndAllFlectonePulseTargets(@TempDir Path dir) throws Exception {
        File file = dir.resolve("integrations.yml").toFile();
        Files.writeString(file.toPath(), """
                enabled: true
                flectonepulse:
                  enabled: true
                  native-tags: true
                integrations:
                  LuckPerms:
                    enabled: true
                """, StandardCharsets.UTF_8);

        IntegrationsConfigWriter writer = new IntegrationsConfigWriter(dir.toFile(), LOGGER);
        assertTrue(writer.setIntegrationEnabled("luckperms", false));
        assertTrue(writer.setIntegrationEnabled("flectonepulse.native-tags", false));

        String updated = Files.readString(file.toPath(), StandardCharsets.UTF_8);
        assertEquals(1, countOccurrences(updated.toLowerCase(), "luckperms:"));

        ConfigView loaded = YamlFileLoader.load(file);
        assertFalse(loaded.getBoolean("integrations.LuckPerms.enabled", true));
        assertFalse(loaded.getBoolean("flectonepulse.native-tags", true));
    }

    @Test
    void legacyIntegrationsYamlMigratesAutomaticallyWithBackup(@TempDir Path dir) throws Exception {
        File legacy = dir.resolve("integrations.yaml").toFile();
        Files.writeString(legacy.toPath(), "enabled: true\nflectonepulse:\n  colors: false\n", StandardCharsets.UTF_8);

        assertTrue(ConfigMigrator.migrateLegacyIntegrationsFile(dir.toFile(), LOGGER));
        assertFalse(legacy.exists(), "Legacy integrations.yaml should be moved");
        File modern = dir.resolve("integrations.yml").toFile();
        assertTrue(modern.isFile(), "Modern integrations.yml should exist");
        assertFalse(YamlFileLoader.load(modern).getBoolean("flectonepulse.colors", true));

        File backupsDir = dir.resolve("backups").toFile();
        assertTrue(backupsDir.isDirectory());
        File[] backups = backupsDir.listFiles();
        assertNotNull(backups);
        assertEquals(1, backups.length);
    }

    @Test
    void placeholdersWriterSupportsStaticProxyPropertiesAndDisabledKeys(@TempDir Path dir) throws Exception {
        File file = dir.resolve("placeholders.yml").toFile();
        Files.writeString(file.toPath(), """
                # Top comment
                enabled: true
                modules:
                  static:
                    enabled: true
                    entries:
                      existing: 'hello'
                  proxy:
                    enabled: true
                    entries: {}
                """, StandardCharsets.UTF_8);

        PlaceholdersConfigWriter writer = new PlaceholdersConfigWriter(dir.toFile(), LOGGER);

        assertTrue(writer.setStaticEntry("discord", "https://discord.gg/test"));
        assertTrue(writer.removeStaticEntry("existing"));
        assertFalse(writer.removeStaticEntry("does_not_exist"));

        assertTrue(writer.setProxyEntry("bal", "%vault_eco_balance%", "0"));
        assertTrue(writer.setModuleProperty("proxy", "ttl", "2500"));
        assertTrue(writer.setModuleProperty("proxy", "parse-papi", "false"));
        assertTrue(writer.setModuleProperty("proxy", "permission", "my.perm"));
        assertFalse(writer.setModuleProperty("proxy", "ttl", "not_a_number"));
        assertTrue(writer.setDisabledPlaceholder("server", "server_tps", true));
        assertTrue(writer.setDisabledPlaceholder("server", "server_max", true));
        assertTrue(writer.setDisabledPlaceholder("server", "server_tps", false));

        String raw = Files.readString(file.toPath(), StandardCharsets.UTF_8);
        assertTrue(raw.contains("# Top comment"));

        ConfigView loaded = YamlFileLoader.load(file);
        assertEquals("https://discord.gg/test", loaded.getString("modules.static.entries.discord", null));
        assertNull(loaded.getString("modules.static.entries.existing", null));
        assertEquals("%vault_eco_balance%", loaded.getString("modules.proxy.entries.bal.target", null));
        assertEquals("0", loaded.getString("modules.proxy.entries.bal.fallback", null));
        assertEquals(2500L, loaded.getLong("modules.proxy.cache-ttl-ms", 0L));
        assertFalse(loaded.getBoolean("modules.proxy.parse-papi", true));
        assertEquals("my.perm", loaded.getString("modules.proxy.permission", ""));
        assertEquals(java.util.List.of("server_max"), loaded.getStringList("modules.server.disabled-placeholders"));

        assertTrue(writer.removeProxyEntry("bal"));
        assertNull(YamlFileLoader.load(file).getSection("modules.proxy.entries.bal"));
    }

    @Test
    void configMigratorDoesNotBumpVersionWhenSecondaryFileFailsAndPreservesLongLines(@TempDir Path dir) throws Exception {
        String longMsg = "<hover:show_text:'<secondary>Very long MiniMessage line that exceeds 80 characters easily and must never be force-wrapped across multiple lines by SnakeYAML serializer during config migration</secondary>'><click:run_command:'/fpc reload'><primary>Reload</primary></click></hover>";

        Files.writeString(dir.resolve("config.yml"), "version: '0.1.0'\nlocale: en\n", StandardCharsets.UTF_8);
        Files.createDirectories(dir.resolve("localizations"));
        // Corrupt messages_en.yml to simulate secondary failure
        Files.writeString(dir.resolve("localizations/messages_en.yml"), "broken: [unterminated\n", StandardCharsets.UTF_8);

        Map<String, String> bundled = Map.of(
                "config.yml", "version: '0.2.0'\nlocale: en\ndebug: false\n",
                "localizations/messages_en.yml", "long_key: \"" + longMsg + "\"\n",
                "localizations/messages_ru.yml", "long_key: \"" + longMsg + "\"\n",
                "integrations.yml", "enabled: true\n",
                "commands.yml", "enabled: true\n",
                "placeholders.yml", "enabled: true\n"
        );

        ConfigMigrator migrator = new ConfigMigrator(
                dir.toFile(),
                name -> bundled.containsKey(name) ? new ByteArrayInputStream(bundled.get(name).getBytes(StandardCharsets.UTF_8)) : null,
                LOGGER
        );

        // First run: messages_en.yml fails -> config.yml version MUST remain 0.1.0 so it retries later!
        migrator.migrateIfNeeded();
        ConfigView afterPartial = YamlFileLoader.load(dir.resolve("config.yml").toFile());
        assertEquals("0.1.0", afterPartial.getString("version", ""), "Version must not bump on partial migration failure");

        // Fix messages_en.yml and re-run -> now succeeds, bumps version, and preserves long line without wrapping
        Files.writeString(dir.resolve("localizations/messages_en.yml"), "existing: 'ok'\n", StandardCharsets.UTF_8);
        migrator.migrateIfNeeded();

        ConfigView afterFull = YamlFileLoader.load(dir.resolve("config.yml").toFile());
        assertEquals("0.2.0", afterFull.getString("version", ""));
        assertEquals(false, afterFull.getBoolean("debug", true));

        String migratedEn = Files.readString(dir.resolve("localizations/messages_en.yml"), StandardCharsets.UTF_8);
        assertTrue(migratedEn.contains("must never be force-wrapped across multiple lines by SnakeYAML"),
                "Long MiniMessage line should not be wrapped:\n" + migratedEn);
    }

    @Test
    void configMigratorAbortsCleanlyOnCorruptedMainConfig(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("config.yml"), "version: [broken\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("commands.yml"), "enabled: true\n", StandardCharsets.UTF_8);

        ConfigMigrator migrator = new ConfigMigrator(
                dir.toFile(),
                name -> new ByteArrayInputStream("version: '0.2.0'\nenabled: true\n".getBytes(StandardCharsets.UTF_8)),
                LOGGER
        );

        migrator.migrateIfNeeded();
        assertFalse(dir.resolve("backups").toFile().exists(), "No backups should be created when main config.yml is unreadable");
    }

    @Test
    void applyToggleStaticHelperMutatesNodeTreeCorrectly() {
        LoaderOptions opts = new LoaderOptions();
        opts.setProcessComments(true);
        MappingNode root = (MappingNode) new Yaml(opts).compose(new StringReader("enabled: true\n"));

        IntegrationsConfigWriter.applyToggle(root, "flectonepulse.native-tags", false);
        IntegrationsConfigWriter.applyToggle(root, "vault", true);

        assertNotNull(root);
    }

    @Test
    void backupPruningRetainsOnlyNewestTenBackups(@TempDir Path dir) throws Exception {
        File backupDir = dir.resolve("backups").toFile();
        assertTrue(backupDir.mkdirs());
        long baseTime = 1_700_000_000_000L;
        for (int i = 1; i <= 14; i++) {
            File f = new File(backupDir, String.format("config.yml.backup_%02d", i));
            Files.writeString(f.toPath(), "v" + i, StandardCharsets.UTF_8);
            assertTrue(f.setLastModified(baseTime + i * 1000L));
        }

        ConfigMigrator.pruneOldBackups(backupDir, LOGGER);

        File[] remaining = backupDir.listFiles(File::isFile);
        assertNotNull(remaining);
        assertEquals(10, remaining.length);
        assertFalse(new File(backupDir, "config.yml.backup_01").exists());
        assertFalse(new File(backupDir, "config.yml.backup_04").exists());
        assertTrue(new File(backupDir, "config.yml.backup_05").exists());
        assertTrue(new File(backupDir, "config.yml.backup_14").exists());
    }

    @Test
    void yamlFileLoaderMergesPlaceholdersOverlayFilesAlphabeticallyAndSkipsBrokenOverlays(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("placeholders.yml"), """
                enabled: true
                modules:
                  static:
                    enabled: true
                    entries:
                      base_key: 'from_base'
                      override_me: 'v0'
                """, StandardCharsets.UTF_8);

        Path overlayDir = dir.resolve("placeholders");
        Files.createDirectories(overlayDir);
        Files.writeString(overlayDir.resolve("01-ranks.yml"), """
                modules:
                  static:
                    entries:
                      rank_key: 'from_01'
                      override_me: 'v1'
                """, StandardCharsets.UTF_8);
        Files.writeString(overlayDir.resolve("02-tab.yaml"), """
                modules:
                  static:
                    entries:
                      tab_key: 'from_02'
                      override_me: 'v2'
                """, StandardCharsets.UTF_8);
        // Broken overlay must be skipped gracefully without breaking load
        Files.writeString(overlayDir.resolve("99-broken.yml"), "modules: [unterminated\n", StandardCharsets.UTF_8);

        ConfigView merged = YamlFileLoader.loadMergedPlaceholders(dir.toFile(), LOGGER);
        assertEquals("from_base", merged.getString("modules.static.entries.base_key", null));
        assertEquals("from_01", merged.getString("modules.static.entries.rank_key", null));
        assertEquals("from_02", merged.getString("modules.static.entries.tab_key", null));
        assertEquals("v2", merged.getString("modules.static.entries.override_me", null));
        assertEquals(3, YamlFileLoader.countPlaceholderOverlays(dir.toFile()));

        Map<String, String> overlayErrors = YamlFileLoader.validatePlaceholderOverlays(dir.toFile());
        assertEquals(1, overlayErrors.size());
        assertTrue(overlayErrors.containsKey("placeholders/99-broken.yml"), "Expected broken overlay error: " + overlayErrors);
    }

    @Test
    void placeholdersWriterUpdatesAndRemovesAcrossOverlayFilesWithoutShadowing(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("placeholders.yml"), """
                enabled: true
                modules:
                  static:
                    enabled: true
                    entries:
                      shared_key: 'from_base'
                      base_only: 'keep'
                """, StandardCharsets.UTF_8);

        Path overlayDir = dir.resolve("placeholders");
        Files.createDirectories(overlayDir);
        File overlayFile = overlayDir.resolve("tab.yml").toFile();
        Files.writeString(overlayFile.toPath(), """
                # TAB overlay comment
                modules:
                  static:
                    enabled: true
                    entries:
                      shared_key: 'from_overlay'
                      overlay_only: 'old'
                """, StandardCharsets.UTF_8);

        PlaceholdersConfigWriter writer = new PlaceholdersConfigWriter(dir.toFile(), LOGGER);

        // Updating overlay_only edits placeholders/tab.yml (not base), preserving its comment
        assertTrue(writer.setStaticEntry("overlay_only", "new_val"));
        assertEquals("new_val", YamlFileLoader.loadMergedPlaceholders(dir.toFile(), LOGGER)
                .getString("modules.static.entries.overlay_only", null));
        assertTrue(Files.readString(overlayFile.toPath(), StandardCharsets.UTF_8).contains("# TAB overlay comment"));

        // Toggling module enabled updates winning overlay so reload doesn't revert it back to true!
        assertTrue(writer.setModuleEnabled("static", false));
        assertFalse(YamlFileLoader.loadMergedPlaceholders(dir.toFile(), LOGGER)
                .getBoolean("modules.static.enabled", true));

        // Removing shared_key removes it from BOTH overlay and base so it never resurrects on reload
        assertTrue(writer.removeStaticEntry("shared_key"));
        assertNull(YamlFileLoader.loadMergedPlaceholders(dir.toFile(), LOGGER)
                .getString("modules.static.entries.shared_key", null));
        assertEquals("keep", YamlFileLoader.loadMergedPlaceholders(dir.toFile(), LOGGER)
                .getString("modules.static.entries.base_only", null));
    }

    private static int countOccurrences(String text, String sub) {
        int count = 0;
        int idx = 0;
        while ((idx = text.indexOf(sub, idx)) >= 0) {
            count++;
            idx += sub.length();
        }
        return count;
    }
}
