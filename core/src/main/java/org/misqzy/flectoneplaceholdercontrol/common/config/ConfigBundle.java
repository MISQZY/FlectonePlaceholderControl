package org.misqzy.flectoneplaceholdercontrol.common.config;

import java.util.Map;
import java.util.function.Supplier;

/**
 * Grouped parsed configuration resources consumed by {@code FlectonePlaceholderCore}
 * during bootstrap and hot reload.
 */
public record ConfigBundle(
        ConfigView mainConfig,
        ConfigView placeholdersConfig,
        ConfigView integrationsConfig,
        ConfigView commandsConfig,
        Map<String, ConfigView> messagesByLocale,
        Supplier<Map<Integer, String>> fcolors
) {
    /** Convenience constructor when no custom {@code commands.yml} is supplied (e.g. unit tests). */
    public ConfigBundle(ConfigView mainConfig,
                        ConfigView placeholdersConfig,
                        ConfigView integrationsConfig,
                        Map<String, ConfigView> messagesByLocale,
                        Supplier<Map<Integer, String>> fcolors) {
        this(mainConfig, placeholdersConfig, integrationsConfig, ConfigView.EMPTY, messagesByLocale, fcolors);
    }
}
