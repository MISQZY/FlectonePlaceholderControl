package org.misqzy.flectoneplaceholdercontrol.common.config;

import lombok.Getter;
import lombok.experimental.Accessors;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Immutable snapshot of {@code placeholders.yml}.
 */
@Getter
@Accessors(fluent = true)
public final class PlaceholdersConfig {

    private final boolean enabled;
    private final String fallbackValue;
    private final int cacheMaxEntries;
    private final String booleanTrueLabel;
    private final String booleanFalseLabel;
    private final Map<String, ConfigView> modules;

    public PlaceholdersConfig(ConfigView cfg) {
        this.enabled = cfg.getBoolean("enabled", true);
        this.fallbackValue = cfg.getString("fallback-value", "");
        this.cacheMaxEntries = Math.max(64, cfg.getInt("cache-max-entries", 8_192));
        this.booleanTrueLabel = cfg.getString("boolean-labels.true", "true");
        this.booleanFalseLabel = cfg.getString("boolean-labels.false", "false");

        Map<String, ConfigView> parsed = new LinkedHashMap<>();
        ConfigView modulesSection = cfg.getSection("modules");
        if (modulesSection != null) {
            for (String key : modulesSection.keys()) {
                ConfigView section = modulesSection.getDirectSection(key);
                if (section != null) {
                    parsed.put(key.toLowerCase(Locale.ROOT), section);
                }
            }
        }
        this.modules = Map.copyOf(parsed);
    }

    public ConfigView moduleSection(String moduleId) {
        if (moduleId == null || moduleId.isBlank()) return ConfigView.EMPTY;
        return modules.getOrDefault(moduleId.toLowerCase(Locale.ROOT), ConfigView.EMPTY);
    }

    public boolean isModuleEnabled(String moduleId, boolean defaultEnabled) {
        return moduleSection(moduleId).getBoolean("enabled", defaultEnabled);
    }

    /** Optional per-module TTL cache in milliseconds ({@code 0} = disabled). */
    public long cacheTtlMillis(String moduleId) {
        return Math.max(0L, moduleSection(moduleId).getLong("cache-ttl-ms", 0L));
    }

    /** Whether outputs of this module should pass through nested PlaceholderAPI parsing. */
    public boolean parsePapi(String moduleId) {
        return moduleSection(moduleId).getBoolean("parse-papi", false);
    }

    /** Optional permission required for a player to resolve placeholders from this module. */
    public String modulePermission(String moduleId) {
        return moduleSection(moduleId).getString("permission", "").trim();
    }

    /** Optional permission required on the viewer for relational placeholders from this module. */
    public String moduleViewerPermission(String moduleId) {
        return moduleSection(moduleId).getString("viewer-permission", "").trim();
    }

    /** Value returned when a player lacks {@link #modulePermission(String)}. */
    public String moduleNoPermissionValue(String moduleId) {
        return moduleSection(moduleId).getString("no-permission-value", "");
    }

    public Set<String> disabledPlaceholders(String moduleId) {
        ConfigView section = moduleSection(moduleId);
        Set<String> disabled = new LinkedHashSet<>();
        for (String entry : section.getStringList("disabled-placeholders")) {
            if (entry != null && !entry.isBlank()) {
                disabled.add(entry.trim().toLowerCase(Locale.ROOT));
            }
        }
        return Set.copyOf(disabled);
    }
}
