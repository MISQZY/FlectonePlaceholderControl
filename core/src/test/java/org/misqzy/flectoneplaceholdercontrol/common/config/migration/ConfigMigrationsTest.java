package org.misqzy.flectoneplaceholdercontrol.common.config.migration;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class ConfigMigrationsTest {

    @Test
    void preservesCommentsAndUserCustomizationsWhileMergingMissingKeys() {
        LoaderOptions loaderOptions = new LoaderOptions();
        loaderOptions.setProcessComments(true);
        Yaml composer = new Yaml(loaderOptions);

        DumperOptions dumperOptions = new DumperOptions();
        dumperOptions.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        dumperOptions.setProcessComments(true);
        Yaml serializer = new Yaml(dumperOptions);

        String diskYaml = """
                # Custom admin header comment
                version: '0.1.0'
                # User customized locale
                locale: ru
                colors:
                  primary: '#FF0000'
                """;

        String bundledYaml = """
                # Bundled header
                version: '0.2.0'
                locale: en
                colors:
                  primary: '<fcolor:1>'
                  # Secondary color added in 0.2.0
                  secondary: '<fcolor:2>'
                # New top-level feature flag
                update-checker:
                  enabled: true
                """;

        MappingNode disk = (MappingNode) composer.compose(new StringReader(diskYaml));
        MappingNode bundled = (MappingNode) composer.compose(new StringReader(bundledYaml));

        ConfigMigrations.apply("config.yml", disk, bundled, "0.1.0", "0.2.0", true);
        YamlNodeOps.putScalarString(disk, "version", "0.2.0");

        StringWriter out = new StringWriter();
        serializer.serialize(disk, out);
        String rendered = out.toString();

        // Admin comments and custom values survive
        assertTrue(rendered.contains("# Custom admin header comment"));
        assertTrue(rendered.contains("# User customized locale"));
        assertTrue(rendered.contains("locale: ru"));
        assertTrue(rendered.contains("primary: '#FF0000'"));

        // Version updated & newly added bundled keys + their comments were merged
        assertTrue(rendered.contains("version: 0.2.0") || rendered.contains("version: '0.2.0'"));
        assertTrue(rendered.contains("# Secondary color added in 0.2.0"));
        assertTrue(rendered.contains("secondary: '<fcolor:2>'"));
        assertTrue(rendered.contains("# New top-level feature flag"));
        assertTrue(rendered.contains("update-checker:"));
    }

    @Test
    void versionComparatorOrdersSemverNumerically() {
        assertTrue(VersionComparator.compare("0.1.10", "0.1.2") > 0);
        assertEquals(0, VersionComparator.compare("0.1", "0.1.0"));
        assertTrue(VersionComparator.compare("0.2.0", "0.1.99") > 0);
    }

    @Test
    void getOrCreateMappingPreservesCommentsWhenUpdatingNestedBoolean() {
        LoaderOptions loaderOptions = new LoaderOptions();
        loaderOptions.setProcessComments(true);
        Yaml composer = new Yaml(loaderOptions);

        DumperOptions dumperOptions = new DumperOptions();
        dumperOptions.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        dumperOptions.setProcessComments(true);
        Yaml serializer = new Yaml(dumperOptions);

        String yaml = """
                # Integrations config
                enabled: true
                flectonepulse:
                  # Toggle fcolor palette
                  colors: true
                """;

        MappingNode root = (MappingNode) composer.compose(new StringReader(yaml));
        MappingNode fp = YamlNodeOps.getOrCreateMapping(root, "flectonepulse");
        YamlNodeOps.putScalarBoolean(fp, "colors", false);
        MappingNode external = YamlNodeOps.getOrCreateMapping(root, "integrations");
        MappingNode lp = YamlNodeOps.getOrCreateMapping(external, "luckperms");
        YamlNodeOps.putScalarBoolean(lp, "enabled", false);

        StringWriter out = new StringWriter();
        serializer.serialize(root, out);
        String rendered = out.toString();

        assertTrue(rendered.contains("# Integrations config"));
        assertTrue(rendered.contains("# Toggle fcolor palette"));
        assertTrue(rendered.contains("colors: false"));
        assertTrue(rendered.contains("luckperms:"));
        assertTrue(rendered.contains("enabled: false"));
    }

    @Test
    void safePlaceholdersMergeAddsNewOptionsAndModulesWithoutPollutingUserOwnedMaps() {
        LoaderOptions loaderOptions = new LoaderOptions();
        loaderOptions.setProcessComments(true);
        Yaml composer = new Yaml(loaderOptions);
        Yaml serializer = new Yaml(YamlNodeOps.defaultDumperOptions());

        String diskYaml = """
                enabled: true
                modules:
                  static:
                    enabled: true
                    entries:
                      my_custom: 'keep me'
                  colored_stats:
                    enabled: true
                """;
        String bundledYaml = """
                enabled: true
                cache-max-entries: 8192
                boolean-labels:
                  true: 'true'
                  false: 'false'
                modules:
                  static:
                    enabled: true
                    entries:
                      server_name: 'Default Example'
                  colored_stats:
                    enabled: true
                    reset-tag: '<reset>'
                  brand_new_module:
                    enabled: true
                """;

        MappingNode disk = (MappingNode) composer.compose(new StringReader(diskYaml));
        MappingNode bundled = (MappingNode) composer.compose(new StringReader(bundledYaml));

        boolean modified = ConfigMigrations.apply(
                "placeholders.yml", disk, bundled, "0.1.0", "0.2.0", true,
                Set.of("entries", "bars", "countdowns", "animations", "random-lists")
        );
        assertTrue(modified);

        StringWriter out = new StringWriter();
        serializer.serialize(disk, out);
        String rendered = out.toString();

        // New top-level options, new module option, and brand-new module ARE merged
        assertTrue(rendered.contains("cache-max-entries: 8192"), rendered);
        assertTrue(rendered.contains("boolean-labels:"), rendered);
        assertTrue(rendered.contains("reset-tag: '<reset>'"), rendered);
        assertTrue(rendered.contains("brand_new_module:"), rendered);
        // Existing user-owned entries map is preserved untouched (bundled example NOT re-added!)
        assertTrue(rendered.contains("my_custom: 'keep me'"), rendered);
        assertFalse(rendered.contains("server_name: 'Default Example'"), rendered);
    }
}
