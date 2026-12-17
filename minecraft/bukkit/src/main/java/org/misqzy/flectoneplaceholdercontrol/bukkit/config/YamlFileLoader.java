package org.misqzy.flectoneplaceholdercontrol.bukkit.config;

import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.config.YamlConfigView;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/** Loads YAML files on disk into platform-agnostic {@link ConfigView}s. */
public final class YamlFileLoader {

    public static final String PLACEHOLDERS_OVERLAY_DIR = "placeholders";

    private YamlFileLoader() {}

    public static ConfigView load(File file) {
        return new YamlConfigView(loadRawMap(file));
    }

    /**
     * Loads {@code placeholders.yml} and deep-merges any {@code *.yml} / {@code *.yaml}
     * overlay files found in {@code placeholders/} in alphabetical filename order.
     * Malformed overlay files are logged and skipped without aborting load/reload.
     */
    public static ConfigView loadMergedPlaceholders(File dataFolder, Logger logger) {
        Map<String, Object> merged = deepCopyMap(loadRawMap(new File(dataFolder, "placeholders.yml")));
        File overlayDir = new File(dataFolder, PLACEHOLDERS_OVERLAY_DIR);
        if (!overlayDir.isDirectory()) {
            return new YamlConfigView(merged);
        }

        File[] files = overlayDir.listFiles((dir, name) -> {
            if (name == null || name.startsWith(".")) return false;
            String lower = name.toLowerCase(Locale.ROOT);
            return lower.endsWith(".yml") || lower.endsWith(".yaml");
        });
        if (files == null || files.length == 0) {
            return new YamlConfigView(merged);
        }
        Arrays.sort(files, Comparator.comparing(f -> f.getName().toLowerCase(Locale.ROOT)));

        for (File overlay : files) {
            if (!overlay.isFile()) continue;
            try {
                Map<?, ?> extra = loadRawMap(overlay);
                deepMerge(merged, extra);
            } catch (RuntimeException e) {
                if (logger != null) {
                    logger.warning("Skipping invalid placeholder overlay '" + PLACEHOLDERS_OVERLAY_DIR + "/"
                            + overlay.getName() + "': " + e.getMessage());
                }
            }
        }
        return new YamlConfigView(merged);
    }

    public static int countPlaceholderOverlays(File dataFolder) {
        File overlayDir = new File(dataFolder, PLACEHOLDERS_OVERLAY_DIR);
        if (!overlayDir.isDirectory()) return 0;
        File[] files = overlayDir.listFiles((dir, name) -> {
            if (name == null || name.startsWith(".")) return false;
            String lower = name.toLowerCase(Locale.ROOT);
            return lower.endsWith(".yml") || lower.endsWith(".yaml");
        });
        return files != null ? files.length : 0;
    }

    /**
     * Checks every {@code *.yml} / {@code *.yaml} overlay in {@code placeholders/} for YAML parse
     * errors, returning a map of {@code "placeholders/<file>"} to error detail (empty when all valid).
     */
    public static Map<String, String> validatePlaceholderOverlays(File dataFolder) {
        Map<String, String> errors = new LinkedHashMap<>();
        File overlayDir = new File(dataFolder, PLACEHOLDERS_OVERLAY_DIR);
        if (!overlayDir.isDirectory()) return errors;
        File[] files = overlayDir.listFiles((dir, name) -> {
            if (name == null || name.startsWith(".")) return false;
            String lower = name.toLowerCase(Locale.ROOT);
            return lower.endsWith(".yml") || lower.endsWith(".yaml");
        });
        if (files == null || files.length == 0) return errors;
        Arrays.sort(files, Comparator.comparing(f -> f.getName().toLowerCase(Locale.ROOT)));
        for (File overlay : files) {
            if (!overlay.isFile()) continue;
            try {
                loadRawMap(overlay);
            } catch (RuntimeException e) {
                errors.put(PLACEHOLDERS_OVERLAY_DIR + "/" + overlay.getName(),
                        e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            }
        }
        return errors;
    }

    private static Map<?, ?> loadRawMap(File file) {
        if (!file.isFile()) {
            throw new IllegalStateException("Required resource is missing, expected it at: " + file);
        }
        try (InputStreamReader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            Object loaded = new Yaml(new SafeConstructor(new LoaderOptions())).load(reader);
            return loaded instanceof Map<?, ?> map ? map : Map.of();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load YAML file: " + file, e);
        } catch (YAMLException e) {
            throw new IllegalStateException("Failed to parse YAML file (syntax error): " + file + " - " + e.getMessage(), e);
        }
    }

    @SuppressWarnings("unchecked")
    private static void deepMerge(Map<String, Object> target, Map<?, ?> overlay) {
        for (Map.Entry<?, ?> entry : overlay.entrySet()) {
            if (entry.getKey() == null) continue;
            String key = String.valueOf(entry.getKey());
            Object val = entry.getValue();
            Object existing = target.get(key);
            if (val instanceof Map<?, ?> overlayChild && existing instanceof Map<?, ?> existingChild) {
                Map<String, Object> mutableChild = existingChild instanceof LinkedHashMap<?, ?>
                        ? (Map<String, Object>) existingChild
                        : deepCopyMap(existingChild);
                deepMerge(mutableChild, overlayChild);
                target.put(key, mutableChild);
            } else if (val instanceof Map<?, ?> overlayChild) {
                target.put(key, deepCopyMap(overlayChild));
            } else {
                target.put(key, val);
            }
        }
    }

    private static Map<String, Object> deepCopyMap(Map<?, ?> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (entry.getKey() == null) continue;
            String key = String.valueOf(entry.getKey());
            Object val = entry.getValue();
            copy.put(key, val instanceof Map<?, ?> child ? deepCopyMap(child) : val);
        }
        return copy;
    }
}
