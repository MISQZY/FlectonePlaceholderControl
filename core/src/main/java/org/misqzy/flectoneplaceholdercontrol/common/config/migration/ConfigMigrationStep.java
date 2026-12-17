package org.misqzy.flectoneplaceholdercontrol.common.config.migration;

import org.yaml.snakeyaml.nodes.MappingNode;

/**
 * Explicit versioned transform applied to a single YAML resource's composed
 * SnakeYAML {@link MappingNode} tree during config upgrades.
 */
public interface ConfigMigrationStep {

    /** Semver version introducing this schema change (runs when {@code from < target <= to}). */
    String targetVersion();

    /** Bundled resource path relative to the plugin data folder (e.g. {@code "config.yml"}). */
    String resourceName();

    /** Mutates {@code root} in place via {@link YamlNodeOps}. */
    void apply(MappingNode root);
}
