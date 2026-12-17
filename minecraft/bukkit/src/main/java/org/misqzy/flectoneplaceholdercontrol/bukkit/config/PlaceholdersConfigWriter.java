package org.misqzy.flectoneplaceholdercontrol.bukkit.config;

import org.bukkit.plugin.java.JavaPlugin;
import org.misqzy.flectoneplaceholdercontrol.common.config.migration.YamlNodeOps;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.SequenceNode;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.logging.Logger;

/**
 * Comment-preserving, overlay-aware writer for mutating {@code placeholders.yml}
 * (and any matching {@code placeholders/*.yml} overlay file) via admin commands
 * ({@code module}, {@code static}, {@code proxy}) without losing YAML comments
 * or being silently shadowed by overlay files on reload.
 */
public final class PlaceholdersConfigWriter {

    private final File dataFolder;
    private final File file;
    private final Logger logger;
    private final YamlFileMutation mutation = new YamlFileMutation();

    public PlaceholdersConfigWriter(JavaPlugin plugin) {
        this(plugin.getDataFolder(), plugin.getLogger());
    }

    PlaceholdersConfigWriter(File dataFolder, Logger logger) {
        this.dataFolder = dataFolder;
        this.file = new File(dataFolder, "placeholders.yml");
        this.logger = logger;
    }

    /** Persists {@code modules.<moduleId>.enabled = enabled} into the winning config/overlay file. */
    public boolean setModuleEnabled(String moduleId, boolean enabled) {
        String id = moduleId.toLowerCase(Locale.ROOT);
        File target = resolveWriteTarget(root -> hasModuleKey(root, id, "enabled"));
        return mutate(target, root -> {
            MappingNode modulesNode = YamlNodeOps.getOrCreateMappingIgnoreCase(root, "modules");
            MappingNode moduleNode = YamlNodeOps.getOrCreateMappingIgnoreCase(modulesNode, id);
            YamlNodeOps.putScalarBooleanIgnoreCase(moduleNode, "enabled", enabled);
            return true;
        });
    }

    /** Adds or updates {@code modules.static.entries.<key> = value} in the winning config/overlay file. */
    public boolean setStaticEntry(String key, String value) {
        if (key == null || key.isBlank()) return false;
        String normKey = key.trim().toLowerCase(Locale.ROOT);
        File target = resolveWriteTarget(root -> hasModuleEntry(root, "static", normKey));
        return mutate(target, root -> {
            MappingNode modulesNode = YamlNodeOps.getOrCreateMappingIgnoreCase(root, "modules");
            MappingNode staticNode = YamlNodeOps.getOrCreateMappingIgnoreCase(modulesNode, "static");
            MappingNode entriesNode = YamlNodeOps.getOrCreateMappingIgnoreCase(staticNode, "entries");
            YamlNodeOps.putScalarStringIgnoreCase(entriesNode, normKey, value != null ? value : "");
            return true;
        });
    }

    /** Removes {@code modules.static.entries.<key>} from base and any overlays. Returns {@code false} if absent everywhere. */
    public boolean removeStaticEntry(String key) {
        if (key == null || key.isBlank()) return false;
        String normKey = key.trim().toLowerCase(Locale.ROOT);
        return removeAcrossAllFiles(root -> {
            MappingNode modulesNode = YamlNodeOps.getMappingIgnoreCase(root, "modules");
            if (modulesNode == null) return false;
            MappingNode staticNode = YamlNodeOps.getMappingIgnoreCase(modulesNode, "static");
            if (staticNode == null) return false;
            MappingNode entriesNode = YamlNodeOps.getMappingIgnoreCase(staticNode, "entries");
            return entriesNode != null && YamlNodeOps.removeIgnoreCase(entriesNode, normKey);
        });
    }

    /** Adds or updates {@code modules.proxy.entries.<alias>} in the winning config/overlay file. */
    public boolean setProxyEntry(String alias, String target, String fallback) {
        if (alias == null || alias.isBlank() || target == null || target.isBlank()) return false;
        String normAlias = alias.trim().toLowerCase(Locale.ROOT);
        File targetFile = resolveWriteTarget(root -> hasModuleEntry(root, "proxy", normAlias));
        return mutate(targetFile, root -> {
            MappingNode modulesNode = YamlNodeOps.getOrCreateMappingIgnoreCase(root, "modules");
            MappingNode proxyNode = YamlNodeOps.getOrCreateMappingIgnoreCase(modulesNode, "proxy");
            MappingNode entriesNode = YamlNodeOps.getOrCreateMappingIgnoreCase(proxyNode, "entries");
            MappingNode aliasNode = YamlNodeOps.getOrCreateMappingIgnoreCase(entriesNode, normAlias);
            YamlNodeOps.putScalarStringIgnoreCase(aliasNode, "target", target.trim());
            if (fallback != null) {
                YamlNodeOps.putScalarStringIgnoreCase(aliasNode, "fallback", fallback);
            }
            return true;
        });
    }

    /** Removes {@code modules.proxy.entries.<alias>} from base and any overlays. Returns {@code false} if absent everywhere. */
    public boolean removeProxyEntry(String alias) {
        if (alias == null || alias.isBlank()) return false;
        String normAlias = alias.trim().toLowerCase(Locale.ROOT);
        return removeAcrossAllFiles(root -> {
            MappingNode modulesNode = YamlNodeOps.getMappingIgnoreCase(root, "modules");
            if (modulesNode == null) return false;
            MappingNode proxyNode = YamlNodeOps.getMappingIgnoreCase(modulesNode, "proxy");
            if (proxyNode == null) return false;
            MappingNode entriesNode = YamlNodeOps.getMappingIgnoreCase(proxyNode, "entries");
            return entriesNode != null && YamlNodeOps.removeIgnoreCase(entriesNode, normAlias);
        });
    }

    /**
     * Updates a common module property ({@code ttl}/{@code cache-ttl-ms},
     * {@code parse-papi}, {@code permission}, {@code viewer-permission},
     * {@code no-permission-value}) in the winning config/overlay file.
     */
    public boolean setModuleProperty(String moduleId, String property, String rawValue) {
        if (moduleId == null || moduleId.isBlank() || property == null || property.isBlank()) return false;
        String id = moduleId.trim().toLowerCase(Locale.ROOT);
        String prop = property.trim().toLowerCase(Locale.ROOT);
        String val = rawValue != null ? rawValue.trim() : "";
        String yamlKey = "ttl".equals(prop) ? "cache-ttl-ms" : prop;

        File target = resolveWriteTarget(root -> hasModuleKey(root, id, yamlKey));
        return mutate(target, root -> {
            MappingNode modulesNode = YamlNodeOps.getOrCreateMappingIgnoreCase(root, "modules");
            MappingNode moduleNode = YamlNodeOps.getOrCreateMappingIgnoreCase(modulesNode, id);
            return switch (prop) {
                case "ttl", "cache-ttl-ms" -> {
                    long parsed;
                    try {
                        parsed = Math.max(0L, Long.parseLong(val));
                    } catch (NumberFormatException e) {
                        yield false;
                    }
                    YamlNodeOps.putScalarLongIgnoreCase(moduleNode, "cache-ttl-ms", parsed);
                    yield true;
                }
                case "parse-papi" -> {
                    if (!"true".equalsIgnoreCase(val) && !"false".equalsIgnoreCase(val)) yield false;
                    YamlNodeOps.putScalarBooleanIgnoreCase(moduleNode, "parse-papi", Boolean.parseBoolean(val));
                    yield true;
                }
                case "permission", "viewer-permission", "no-permission-value" -> {
                    String effective = ("none".equalsIgnoreCase(val) || "clear".equalsIgnoreCase(val)) ? "" : val;
                    YamlNodeOps.putScalarStringIgnoreCase(moduleNode, prop, effective);
                    yield true;
                }
                default -> false;
            };
        });
    }

    /** Adds or removes {@code placeholderKey} in {@code modules.<moduleId>.disabled-placeholders}. */
    public boolean setDisabledPlaceholder(String moduleId, String placeholderKey, boolean disable) {
        if (moduleId == null || moduleId.isBlank() || placeholderKey == null || placeholderKey.isBlank()) return false;
        String id = moduleId.trim().toLowerCase(Locale.ROOT);
        String key = placeholderKey.trim().toLowerCase(Locale.ROOT);

        File target = resolveWriteTarget(root -> hasModuleKey(root, id, "disabled-placeholders"));
        return mutate(target, root -> {
            MappingNode modulesNode = YamlNodeOps.getOrCreateMappingIgnoreCase(root, "modules");
            MappingNode moduleNode = YamlNodeOps.getOrCreateMappingIgnoreCase(modulesNode, id);
            SequenceNode seq = YamlNodeOps.getOrCreateSequenceIgnoreCase(moduleNode, "disabled-placeholders");
            if (disable) {
                YamlNodeOps.addSequenceStringIgnoreCase(seq, key);
            } else {
                YamlNodeOps.removeSequenceStringIgnoreCase(seq, key);
            }
            return true;
        });
    }

    private boolean mutate(File target, Function<MappingNode, Boolean> action) {
        return mutation.apply(target, logger, action);
    }

    private boolean removeAcrossAllFiles(Function<MappingNode, Boolean> remover) {
        boolean removedAny = false;
        for (File overlay : overlayFilesDescending()) {
            if (mutate(overlay, remover)) {
                removedAny = true;
            }
        }
        if (file.isFile() && mutate(file, remover)) {
            removedAny = true;
        }
        return removedAny;
    }

    /**
     * Returns the highest-precedence {@code placeholders/*.yml} overlay that defines
     * the target key/setting, or {@code placeholders.yml} if no overlay shadows it.
     */
    private File resolveWriteTarget(Predicate<MappingNode> definesTarget) {
        for (File overlay : overlayFilesDescending()) {
            MappingNode root = peekMapping(overlay);
            if (root != null && definesTarget.test(root)) {
                return overlay;
            }
        }
        return file;
    }

    private List<File> overlayFilesDescending() {
        File overlayDir = new File(dataFolder, YamlFileLoader.PLACEHOLDERS_OVERLAY_DIR);
        if (!overlayDir.isDirectory()) return List.of();
        File[] files = overlayDir.listFiles((dir, name) -> {
            if (name == null || name.startsWith(".")) return false;
            String lower = name.toLowerCase(Locale.ROOT);
            return lower.endsWith(".yml") || lower.endsWith(".yaml");
        });
        if (files == null || files.length == 0) return List.of();
        // Reverse alphabetical order: last overlay loaded wins in loadMergedPlaceholders.
        Arrays.sort(files, Comparator.comparing((File f) -> f.getName().toLowerCase(Locale.ROOT)).reversed());
        List<File> out = new ArrayList<>(files.length);
        for (File f : files) {
            if (f.isFile()) out.add(f);
        }
        return out;
    }

    private static MappingNode peekMapping(File yamlFile) {
        try (InputStreamReader reader = new InputStreamReader(Files.newInputStream(yamlFile.toPath()), StandardCharsets.UTF_8)) {
            Node node = new Yaml(new LoaderOptions()).compose(reader);
            return node instanceof MappingNode mapping ? mapping : null;
        } catch (IOException | YAMLException ignored) {
            return null;
        }
    }

    private static boolean hasModuleKey(MappingNode root, String moduleId, String key) {
        MappingNode modulesNode = YamlNodeOps.getMappingIgnoreCase(root, "modules");
        if (modulesNode == null) return false;
        MappingNode moduleNode = YamlNodeOps.getMappingIgnoreCase(modulesNode, moduleId);
        return moduleNode != null && YamlNodeOps.hasIgnoreCase(moduleNode, key);
    }

    private static boolean hasModuleEntry(MappingNode root, String moduleId, String entryKey) {
        MappingNode modulesNode = YamlNodeOps.getMappingIgnoreCase(root, "modules");
        if (modulesNode == null) return false;
        MappingNode moduleNode = YamlNodeOps.getMappingIgnoreCase(modulesNode, moduleId);
        if (moduleNode == null) return false;
        MappingNode entriesNode = YamlNodeOps.getMappingIgnoreCase(moduleNode, "entries");
        return entriesNode != null && YamlNodeOps.hasIgnoreCase(entriesNode, entryKey);
    }
}
