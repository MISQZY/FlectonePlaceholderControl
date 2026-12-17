package org.misqzy.flectoneplaceholdercontrol.bukkit.config;

import org.misqzy.flectoneplaceholdercontrol.common.config.migration.YamlNodeOps;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.Tag;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.function.Function;
import java.util.logging.Logger;

/**
 * Shared comment-preserving SnakeYAML read → mutate → atomic-write helper
 * used by {@link PlaceholdersConfigWriter} and {@link IntegrationsConfigWriter}.
 */
final class YamlFileMutation {

    private final Yaml composer;
    private final Yaml serializer;

    YamlFileMutation() {
        LoaderOptions loaderOptions = new LoaderOptions();
        loaderOptions.setProcessComments(true);
        this.composer = new Yaml(loaderOptions);
        this.serializer = new Yaml(YamlNodeOps.defaultDumperOptions());
    }

    boolean apply(File file, Logger logger, Function<MappingNode, Boolean> action) {
        if (file == null || !file.isFile()) return false;

        MappingNode root;
        try (InputStreamReader reader = new InputStreamReader(Files.newInputStream(file.toPath()), StandardCharsets.UTF_8)) {
            Node composed = composer.compose(reader);
            if (composed == null) {
                root = new MappingNode(Tag.MAP, new ArrayList<>(), DumperOptions.FlowStyle.BLOCK);
            } else if (composed instanceof MappingNode map) {
                if (Tag.COMMENT.equals(map.getTag())) {
                    map.setTag(Tag.MAP);
                    map.setFlowStyle(DumperOptions.FlowStyle.BLOCK);
                }
                root = map;
            } else if (composed instanceof ScalarNode scalar && Tag.NULL.equals(scalar.getTag())) {
                root = new MappingNode(Tag.MAP, new ArrayList<>(), DumperOptions.FlowStyle.BLOCK);
            } else {
                return false;
            }
        } catch (IOException | YAMLException e) {
            logger.severe("Failed to read " + file.getName() + " for update: " + e.getMessage());
            return false;
        }

        if (!Boolean.TRUE.equals(action.apply(root))) {
            return false;
        }

        Path tmp = null;
        try {
            tmp = Files.createTempFile(file.getParentFile().toPath(), file.getName() + ".", ".tmp");
            try (OutputStreamWriter out = new OutputStreamWriter(Files.newOutputStream(tmp), StandardCharsets.UTF_8)) {
                serializer.serialize(root, out);
            }
            ConfigMigrator.moveAtomicallyWithFallback(tmp, file.toPath());
            return true;
        } catch (IOException e) {
            logger.severe("Failed to write " + file.getName() + ": " + e.getMessage());
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // Best-effort cleanup
                }
            }
            return false;
        }
    }
}
