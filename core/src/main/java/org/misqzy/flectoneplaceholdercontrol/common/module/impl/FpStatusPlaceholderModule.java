package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.integration.FlectonePulseBridge;
import org.misqzy.flectoneplaceholdercontrol.common.module.BooleanLabels;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;

import java.util.Set;

/**
 * FlectonePulse server/module status placeholders:
 * {@code fp_online_visible} (excludes vanished players),
 * {@code fp_maintenance}, {@code fp_maintenance_badge}, and
 * {@code fp_module_enabled_<ModuleName>}.
 */
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public final class FpStatusPlaceholderModule implements PlaceholderModule {

    private static final String MODULE_ENABLED_PREFIX = "fp_module_enabled_";

    private static final Set<String> EXACT_KEYS = Set.of(
            "fp_online_visible",
            "fp_maintenance",
            "fp_maintenance_badge"
    );

    private static final Set<String> DOCUMENTED = Set.of(
            "fp_online_visible",
            "fp_maintenance",
            "fp_maintenance_badge",
            "fp_module_enabled_<module>"
    );

    private final FlectonePulseBridge bridge;

    private volatile String maintenanceBadge = "[MAINTENANCE]";

    @Override public String id() { return "fp_status"; }
    @Override public String descriptionKey() { return "module.description.fp_status"; }
    @Override public Set<String> requiredIntegrations() { return Set.of("flectonepulse"); }
    @Override public Set<String> exactKeys() { return EXACT_KEYS; }
    @Override public Set<String> keyPrefixes() { return Set.of(MODULE_ENABLED_PREFIX); }
    @Override public Set<String> documentedPlaceholders() { return DOCUMENTED; }
    @Override public CacheScope cacheScope(String key, boolean relational) { return CacheScope.GLOBAL; }

    @Override
    public void configure(ConfigView config) {
        this.maintenanceBadge = config.getString("maintenance-badge", "[MAINTENANCE]");
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        if (key.startsWith(MODULE_ENABLED_PREFIX)) {
            String moduleName = key.substring(MODULE_ENABLED_PREFIX.length());
            if (moduleName.isEmpty()) return null;
            return BooleanLabels.format(bridge.isFpModuleEnabled(moduleName));
        }

        return switch (key) {
            case "fp_online_visible" -> String.valueOf(bridge.visibleOnlineCount());
            case "fp_maintenance" -> BooleanLabels.format(bridge.isMaintenance());
            case "fp_maintenance_badge" -> bridge.isMaintenance() ? maintenanceBadge : "";
            default -> null;
        };
    }
}
