package org.misqzy.flectoneplaceholdercontrol.api;

import org.misqzy.flectoneplaceholdercontrol.api.extension.ExtensionInfo;
import org.misqzy.flectoneplaceholdercontrol.common.integration.IntegrationStatus;
import org.misqzy.flectoneplaceholdercontrol.common.module.ModuleMetrics;
import org.misqzy.flectoneplaceholdercontrol.common.module.ModuleStatus;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Public service API for FlectonePlaceholderControl, exposed through Bukkit's
 * {@code ServicesManager} so third-party plugins can register custom
 * {@link PlaceholderModule}s, inspect module/integration states, and resolve
 * placeholders programmatically.
 */
public interface FlectonePlaceholderControlAPI {

    /**
     * Dynamically registers a custom {@link PlaceholderModule} and immediately
     * applies the current {@code placeholders.yml} and {@code integrations.yml}
     * configuration to it.
     *
     * @return {@code true} if registered, {@code false} if a module with the same ID already exists
     */
    boolean registerModule(PlaceholderModule module);

    /**
     * Unregisters a previously registered external module by ID, calling {@code onDisable()}
     * if it was active. Built-in modules cannot be unregistered via the public API.
     *
     * @return {@code true} if a module with {@code moduleId} was removed
     */
    boolean unregisterModule(String moduleId);

    boolean isModuleEnabled(String moduleId);

    ModuleStatus moduleStatus(String moduleId);

    Map<String, ModuleStatus> moduleStatuses();

    boolean isIntegrationActive(String integrationId);

    IntegrationStatus integrationStatus(String integrationId);

    Map<String, IntegrationStatus> integrationStatuses();

    /** All extension JARs discovered in the {@code extensions/} folder. */
    List<ExtensionInfo> extensions();

    /** Per-module profiler statistics (call counts, cache hit rate, latency). */
    Map<String, ModuleMetrics.Snapshot> moduleMetrics();

    String placeholderIdentifier();

    String resolve(String key, PlaceholderContext context);

    String resolveRelational(String key, PlaceholderContext context);

    /** Safely expands nested PlaceholderAPI placeholders respecting the configured recursion depth limit. */
    String parseNested(PlaceholderContext context, String input);

    /** Invalidates all cached placeholder entries for {@code playerUuid}. */
    void invalidatePlayer(UUID playerUuid);

    /** Invalidates all cached placeholder entries belonging to {@code moduleId}. */
    void invalidateModule(String moduleId);

    /** Clears the entire placeholder value cache. */
    void invalidateAllCaches();

    /** Returns a persistent global runtime variable value, or {@code null} if unset or expired. */
    String getGlobalVariable(String key);

    /** Sets a persistent global runtime variable with optional TTL ({@code <= 0} means no expiry). */
    void setGlobalVariable(String key, String value, long ttlMillis);

    /** Deletes a global runtime variable. Returns {@code true} if it existed. */
    boolean deleteGlobalVariable(String key);

    /** Returns a persistent per-player runtime variable value, or {@code null} if unset or expired. */
    String getPlayerVariable(UUID playerUuid, String key);

    /** Sets a persistent per-player runtime variable with optional TTL ({@code <= 0} means no expiry). */
    void setPlayerVariable(UUID playerUuid, String key, String value, long ttlMillis);

    /** Deletes a per-player runtime variable. Returns {@code true} if it existed. */
    boolean deletePlayerVariable(UUID playerUuid, String key);
}
