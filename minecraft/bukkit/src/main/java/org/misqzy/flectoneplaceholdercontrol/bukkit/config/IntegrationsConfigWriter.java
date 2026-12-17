package org.misqzy.flectoneplaceholdercontrol.bukkit.config;

import org.bukkit.plugin.java.JavaPlugin;
import org.misqzy.flectoneplaceholdercontrol.common.config.migration.YamlNodeOps;
import org.yaml.snakeyaml.nodes.MappingNode;

import java.io.File;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Comment-preserving writer for toggling integration flags inside
 * {@code integrations.yml} via {@code /fpc integration enable|disable <target>}.
 */
public final class IntegrationsConfigWriter {

    public static final Set<String> FLECTONEPULSE_TARGETS = Set.of(
            "flectonepulse",
            "flectonepulse.colors",
            "flectonepulse.message-dispatch",
            "flectonepulse.lifecycle-sync",
            "flectonepulse.native-tags"
    );

    private final File file;
    private final Logger logger;
    private final YamlFileMutation mutation = new YamlFileMutation();

    public IntegrationsConfigWriter(JavaPlugin plugin) {
        this(plugin.getDataFolder(), plugin.getLogger());
    }

    IntegrationsConfigWriter(File dataFolder, Logger logger) {
        this.file = new File(dataFolder, "integrations.yml");
        this.logger = logger;
    }

    /**
     * Updates {@code target} in {@code integrations.yml} atomically while
     * preserving comments.
     */
    public boolean setIntegrationEnabled(String target, boolean enabled) {
        return mutation.apply(file, logger, root -> {
            applyToggle(root, target, enabled);
            return true;
        });
    }

    /** Mutates a composed {@code integrations.yml} tree in place (also usable from unit tests). */
    public static void applyToggle(MappingNode root, String target, boolean enabled) {
        String normalized = target.toLowerCase(Locale.ROOT);
        switch (normalized) {
            case "flectonepulse" -> {
                MappingNode fp = YamlNodeOps.getOrCreateMappingIgnoreCase(root, "flectonepulse");
                YamlNodeOps.putScalarBooleanIgnoreCase(fp, "enabled", enabled);
            }
            case "flectonepulse.colors" -> {
                MappingNode fp = YamlNodeOps.getOrCreateMappingIgnoreCase(root, "flectonepulse");
                YamlNodeOps.putScalarBooleanIgnoreCase(fp, "colors", enabled);
            }
            case "flectonepulse.message-dispatch" -> {
                MappingNode fp = YamlNodeOps.getOrCreateMappingIgnoreCase(root, "flectonepulse");
                YamlNodeOps.putScalarBooleanIgnoreCase(fp, "message-dispatch", enabled);
            }
            case "flectonepulse.lifecycle-sync" -> {
                MappingNode fp = YamlNodeOps.getOrCreateMappingIgnoreCase(root, "flectonepulse");
                YamlNodeOps.putScalarBooleanIgnoreCase(fp, "lifecycle-sync", enabled);
            }
            case "flectonepulse.native-tags" -> {
                MappingNode fp = YamlNodeOps.getOrCreateMappingIgnoreCase(root, "flectonepulse");
                YamlNodeOps.putScalarBooleanIgnoreCase(fp, "native-tags", enabled);
            }
            default -> {
                MappingNode external = YamlNodeOps.getOrCreateMappingIgnoreCase(root, "integrations");
                MappingNode entry = YamlNodeOps.getOrCreateMappingIgnoreCase(external, normalized);
                YamlNodeOps.putScalarBooleanIgnoreCase(entry, "enabled", enabled);
            }
        }
    }
}
