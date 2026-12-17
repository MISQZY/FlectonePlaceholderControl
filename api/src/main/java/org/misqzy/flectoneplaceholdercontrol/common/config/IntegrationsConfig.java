package org.misqzy.flectoneplaceholdercontrol.common.config;

import lombok.Getter;
import lombok.experimental.Accessors;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Immutable snapshot of {@code integrations.yml} — mirrors FlectonePulse's
 * {@code integration.yml} and FlectoneGrowth's {@code integrations.yml}.
 *
 * <p>Provides a master {@code enabled} gate plus fine-grained toggles for
 * FlectonePulse features and every optional third-party plugin integration under
 * {@code integrations.<id>.enabled}. Every child toggle is automatically gated
 * on its parent's {@code enabled} flag so callers only check one method.</p>
 */
@Getter
@Accessors(fluent = true)
public final class IntegrationsConfig {

    private final boolean enabled;

    private final boolean flectonePulseEnabled;
    private final boolean flectonePulseColors;
    private final boolean flectonePulseMessageDispatch;
    private final boolean flectonePulseLifecycleSync;
    private final boolean flectonePulseNativeTags;

    private final Map<String, ConfigView> externalIntegrations;

    public IntegrationsConfig(ConfigView cfg) {
        this.enabled = cfg.getBoolean("enabled", true);

        this.flectonePulseEnabled = enabled && cfg.getBoolean("flectonepulse.enabled", true);
        this.flectonePulseColors = flectonePulseEnabled && cfg.getBoolean("flectonepulse.colors", true);
        this.flectonePulseMessageDispatch = flectonePulseEnabled && cfg.getBoolean("flectonepulse.message-dispatch", true);
        this.flectonePulseLifecycleSync = flectonePulseEnabled && cfg.getBoolean("flectonepulse.lifecycle-sync", true);
        this.flectonePulseNativeTags = flectonePulseEnabled && cfg.getBoolean("flectonepulse.native-tags", true);

        Map<String, ConfigView> external = new LinkedHashMap<>();
        ConfigView section = cfg.getSection("integrations");
        if (section != null) {
            for (String key : section.keys()) {
                ConfigView child = section.getDirectSection(key);
                if (child != null) {
                    external.put(key.toLowerCase(Locale.ROOT), child);
                }
            }
        }
        this.externalIntegrations = Map.copyOf(external);
    }

    /** Whether a third-party integration (e.g. {@code "luckperms"}, {@code "vault"}) is enabled in {@code integrations.yml}. */
    public boolean isExternalEnabled(String integrationId) {
        if (!enabled || integrationId == null || integrationId.isBlank()) return false;
        String key = integrationId.toLowerCase(Locale.ROOT);
        if ("flectonepulse".equals(key)) return flectonePulseEnabled;
        ConfigView section = externalIntegrations.get(key);
        return section == null || section.getBoolean("enabled", true);
    }

    /** Raw configuration section for an external integration, or {@link ConfigView#EMPTY} if absent. */
    public ConfigView externalSection(String integrationId) {
        if (integrationId == null || integrationId.isBlank()) return ConfigView.EMPTY;
        return externalIntegrations.getOrDefault(integrationId.toLowerCase(Locale.ROOT), ConfigView.EMPTY);
    }

    /** All third-party integration IDs explicitly listed under {@code integrations:}. */
    public Set<String> configuredExternalIds() {
        return externalIntegrations.keySet();
    }
}
