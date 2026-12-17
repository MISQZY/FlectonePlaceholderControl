package org.misqzy.flectoneplaceholdercontrol.common.integration;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import org.misqzy.flectoneplaceholdercontrol.common.config.CoreConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.IntegrationsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.log.PluginLog;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Manages lifecycle ({@code hook}/{@code unhook}) and status of all registered
 * {@link ExternalIntegration}s based on {@code integrations.yml} and runtime
 * plugin availability. Supports live toggling on {@code /fpc reload}.
 */
@Singleton
public final class IntegrationRegistry {

    private final Platform platform;
    private final Provider<CoreConfig> coreConfigProvider;
    private final Map<String, ExternalIntegration> integrations;
    private volatile Map<String, IntegrationStatus> statuses = Map.of();
    private volatile IntegrationsConfig lastConfig;

    @Inject
    public IntegrationRegistry(Platform platform,
                               Provider<CoreConfig> coreConfigProvider,
                               Set<ExternalIntegration> externalIntegrations) {
        this.platform = platform;
        this.coreConfigProvider = coreConfigProvider;
        Map<String, ExternalIntegration> byId = new LinkedHashMap<>();
        for (ExternalIntegration integration : externalIntegrations) {
            String id = integration.id().toLowerCase(Locale.ROOT);
            if (byId.containsKey(id)) {
                throw new IllegalStateException("Duplicate ExternalIntegration id registered: " + id);
            }
            byId.put(id, integration);
        }
        this.integrations = Collections.unmodifiableMap(byId);
    }

    /** Convenience constructor for unit tests without a Guice {@link CoreConfig} provider. */
    public IntegrationRegistry(Platform platform, Set<ExternalIntegration> externalIntegrations) {
        this(platform, null, externalIntegrations);
    }

    /** Evaluates every registered integration against {@code config}, hooking or unhooking as needed. */
    public synchronized void applyConfig(IntegrationsConfig config) {
        this.lastConfig = config;
        Map<String, IntegrationStatus> nextStatuses = new LinkedHashMap<>();

        nextStatuses.put("flectonepulse", evaluateFlectonePulseStatus(config));

        for (Map.Entry<String, ExternalIntegration> entry : integrations.entrySet()) {
            String id = entry.getKey();
            ExternalIntegration integration = entry.getValue();

            if (!config.enabled()) {
                safeUnhook(integration);
                nextStatuses.put(id, IntegrationStatus.DISABLED_BY_MASTER);
                continue;
            }

            if (!config.isExternalEnabled(id)) {
                safeUnhook(integration);
                nextStatuses.put(id, IntegrationStatus.DISABLED_BY_CONFIG);
                continue;
            }

            if (!platform.isPluginEnabled(integration.pluginName())) {
                safeUnhook(integration);
                nextStatuses.put(id, IntegrationStatus.PLUGIN_MISSING);
                continue;
            }

            boolean hooked = safeHook(integration, config);
            IntegrationStatus status = hooked ? IntegrationStatus.ACTIVE : IntegrationStatus.UNAVAILABLE;
            nextStatuses.put(id, status);
            debug("Integration '" + id + "' evaluated -> " + status);
        }

        this.statuses = Collections.unmodifiableMap(nextStatuses);
    }

    private IntegrationStatus evaluateFlectonePulseStatus(IntegrationsConfig config) {
        if (config != null) {
            if (!config.enabled()) return IntegrationStatus.DISABLED_BY_MASTER;
            if (!config.flectonePulseEnabled()) return IntegrationStatus.DISABLED_BY_CONFIG;
        }
        return platform.isPluginEnabled("FlectonePulse")
                ? IntegrationStatus.ACTIVE
                : IntegrationStatus.PLUGIN_MISSING;
    }

    private void debug(String message) {
        CoreConfig cfg = coreConfigProvider != null ? coreConfigProvider.get() : null;
        if (cfg != null && cfg.debug()) {
            platform.logger().info("[DEBUG] " + message);
        }
    }

    public synchronized void shutdown() {
        for (ExternalIntegration integration : integrations.values()) {
            safeUnhook(integration);
        }
        this.statuses = Map.of();
    }

    public void invalidateAllCaches() {
        for (ExternalIntegration integration : integrations.values()) {
            try {
                integration.onCacheClear();
            } catch (RuntimeException | LinkageError ignored) {
                // Best-effort cache cleanup
            }
        }
    }

    public void invalidatePlayer(UUID playerUuid) {
        if (playerUuid == null) return;
        for (ExternalIntegration integration : integrations.values()) {
            try {
                integration.onInvalidatePlayer(playerUuid);
            } catch (RuntimeException | LinkageError ignored) {
                // Best-effort cache cleanup
            }
        }
    }

    public boolean isActive(String integrationId, IntegrationsConfig config) {
        if (integrationId == null || integrationId.isBlank()) return false;
        String key = integrationId.toLowerCase(Locale.ROOT);
        if ("flectonepulse".equals(key)) {
            return config != null && config.flectonePulseEnabled() && platform.isPluginEnabled("FlectonePulse");
        }
        return statuses.get(key) == IntegrationStatus.ACTIVE;
    }

    public IntegrationStatus statusOf(String integrationId) {
        if (integrationId == null || integrationId.isBlank()) return IntegrationStatus.PLUGIN_MISSING;
        String key = integrationId.toLowerCase(Locale.ROOT);
        if ("flectonepulse".equals(key)) {
            IntegrationsConfig cfg = lastConfig;
            if (cfg != null) {
                if (!cfg.enabled()) return IntegrationStatus.DISABLED_BY_MASTER;
                if (!cfg.flectonePulseEnabled()) return IntegrationStatus.DISABLED_BY_CONFIG;
            }
            return platform.isPluginEnabled("FlectonePulse")
                    ? IntegrationStatus.ACTIVE
                    : IntegrationStatus.PLUGIN_MISSING;
        }
        return statuses.getOrDefault(key, IntegrationStatus.PLUGIN_MISSING);
    }

    public Map<String, IntegrationStatus> statuses() {
        return statuses;
    }

    public Map<String, ExternalIntegration> all() {
        return integrations;
    }

    private boolean safeHook(ExternalIntegration integration, IntegrationsConfig config) {
        try {
            if (integration.isHooked()) {
                return integration.reload(config.externalSection(integration.id()));
            }
            return integration.hook(config.externalSection(integration.id()));
        } catch (RuntimeException | LinkageError e) {
            PluginLog.warn(platform.logger(), "Integration hook (" + integration.id() + ")", e);
            return false;
        }
    }

    private void safeUnhook(ExternalIntegration integration) {
        if (!integration.isHooked()) return;
        try {
            integration.unhook();
        } catch (RuntimeException | LinkageError e) {
            PluginLog.warn(platform.logger(), "Integration unhook (" + integration.id() + ")", e);
        }
    }
}
