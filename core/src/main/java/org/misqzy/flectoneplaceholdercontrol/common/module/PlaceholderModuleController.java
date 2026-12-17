package org.misqzy.flectoneplaceholdercontrol.common.module;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import org.misqzy.flectoneplaceholdercontrol.common.config.CoreConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.IntegrationsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.PlaceholdersConfig;
import org.misqzy.flectoneplaceholdercontrol.common.integration.IntegrationRegistry;
import org.misqzy.flectoneplaceholdercontrol.common.log.PluginLog;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lifecycle manager, TTL cache coordinator, nested-PAPI guard, and lock-free
 * dispatcher for all {@link PlaceholderModule}s (both standard and relational).
 */
@Singleton
public final class PlaceholderModuleController {

    private static final long SLOW_LOG_COOLDOWN_NANOS = 10_000_000_000L;

    private final Platform platform;
    private final Provider<CoreConfig> coreConfigProvider;
    private final NestedPapiGuard nestedPapiGuard;
    private final PlaceholderCache cache = new PlaceholderCache();
    private final ModuleMetrics metrics = new ModuleMetrics();
    private final ConcurrentHashMap<String, Long> slowLogTimestamps = new ConcurrentHashMap<>();

    private final Set<String> builtinModuleIds = new HashSet<>();
    private final Map<String, PlaceholderModule> modules = new LinkedHashMap<>();
    private final Map<String, Boolean> runningStates = new LinkedHashMap<>();

    private PlaceholdersConfig lastPlaceholdersConfig;
    private IntegrationsConfig lastIntegrationsConfig;
    private IntegrationRegistry lastIntegrationRegistry;

    private volatile DispatchSnapshot snapshot = DispatchSnapshot.EMPTY;

    /** Diagnostic trace produced by {@link #trace(String, PlaceholderContext, boolean, boolean)}. */
    public record TraceResult(
            String key,
            boolean relational,
            String moduleId,
            String matchType,
            boolean cacheHit,
            boolean permissionDenied,
            boolean disabled,
            boolean error,
            long elapsedNanos,
            String value
    ) {}

    @Inject
    public PlaceholderModuleController(Platform platform,
                                       Provider<CoreConfig> coreConfigProvider,
                                       NestedPlaceholderParser nestedParser,
                                       Set<PlaceholderModule> registeredModules) {
        this.platform = platform;
        this.coreConfigProvider = coreConfigProvider;
        this.nestedPapiGuard = new NestedPapiGuard(platform, coreConfigProvider, nestedParser);

        for (PlaceholderModule module : registeredModules) {
            String id = module.id().toLowerCase(Locale.ROOT);
            if (modules.containsKey(id)) {
                throw new IllegalStateException("Duplicate PlaceholderModule id registered: " + id);
            }
            modules.put(id, module);
            runningStates.put(id, false);
            builtinModuleIds.add(id);
        }
    }

    /** Dynamically registers an external module at runtime and immediately applies current config. */
    public synchronized boolean registerModule(PlaceholderModule module) {
        return registerModule(module, true);
    }

    /** Dynamically registers an external module, optionally deferring {@link #resync()}. */
    public synchronized boolean registerModule(PlaceholderModule module, boolean resync) {
        if (module == null || module.id() == null || module.id().isBlank()) return false;
        String id = module.id().toLowerCase(Locale.ROOT);
        if (modules.containsKey(id)) return false;

        modules.put(id, module);
        runningStates.put(id, false);
        if (resync) resync();
        return true;
    }

    /** Batch-registers multiple modules and performs a single {@link #resync()} if requested. */
    public synchronized List<String> registerModules(Collection<PlaceholderModule> toRegister, boolean resync) {
        if (toRegister == null || toRegister.isEmpty()) return List.of();
        List<String> registered = new ArrayList<>();
        for (PlaceholderModule module : toRegister) {
            if (module == null || module.id() == null || module.id().isBlank()) continue;
            String id = module.id().toLowerCase(Locale.ROOT);
            if (modules.containsKey(id)) continue;
            modules.put(id, module);
            runningStates.put(id, false);
            registered.add(id);
        }
        if (resync && !registered.isEmpty()) {
            resync();
        }
        return registered;
    }

    /** Dynamically unregisters a module at runtime, shutting it down cleanly if active. */
    public synchronized boolean unregisterModule(String moduleId) {
        return unregisterModule(moduleId, true);
    }

    /** Unregisters an external module only; refuses to unregister built-in modules. */
    public synchronized boolean unregisterExternalModule(String moduleId) {
        if (moduleId == null || moduleId.isBlank()) return false;
        String id = moduleId.toLowerCase(Locale.ROOT);
        if (builtinModuleIds.contains(id)) return false;
        return unregisterModule(id, true);
    }

    /** Unregisters a module, optionally deferring {@link #resync()}. */
    public synchronized boolean unregisterModule(String moduleId, boolean resync) {
        if (moduleId == null || moduleId.isBlank()) return false;
        String id = moduleId.toLowerCase(Locale.ROOT);
        PlaceholderModule removed = modules.remove(id);
        if (removed == null) return false;

        boolean wasRunning = Boolean.TRUE.equals(runningStates.remove(id));
        if (resync) {
            resync();
        }
        if (wasRunning) {
            safeDisable(removed);
        }
        cache.invalidateModule(id);
        metrics.remove(id);
        return true;
    }

    /** Batch-unregisters modules, performing at most one {@link #resync()} if requested. */
    public synchronized void unregisterModules(Collection<String> moduleIds, boolean resync) {
        if (moduleIds == null || moduleIds.isEmpty()) return;
        List<PlaceholderModule> toDisable = new ArrayList<>();
        List<String> removedIds = new ArrayList<>();
        for (String rawId : moduleIds) {
            if (rawId == null || rawId.isBlank()) continue;
            String id = rawId.toLowerCase(Locale.ROOT);
            PlaceholderModule removed = modules.remove(id);
            if (removed == null) continue;
            removedIds.add(id);
            if (Boolean.TRUE.equals(runningStates.remove(id))) {
                toDisable.add(removed);
            }
        }
        if (removedIds.isEmpty()) return;
        if (resync) {
            resync();
        }
        for (PlaceholderModule module : toDisable) {
            safeDisable(module);
        }
        for (String id : removedIds) {
            cache.invalidateModule(id);
            metrics.remove(id);
        }
    }

    /** Re-applies the last loaded configs (e.g. after FlectonePulse reloads or dynamic module registration). */
    public synchronized void resync() {
        if (lastPlaceholdersConfig == null || lastIntegrationsConfig == null || lastIntegrationRegistry == null) {
            return;
        }
        applyConfig(lastPlaceholdersConfig, lastIntegrationsConfig, lastIntegrationRegistry);
    }

    /** Re-evaluates all modules against freshly loaded configs and atomically swaps the dispatch table. */
    public synchronized void applyConfig(PlaceholdersConfig placeholdersConfig,
                                         IntegrationsConfig integrationsConfig,
                                         IntegrationRegistry integrationRegistry) {
        this.lastPlaceholdersConfig = placeholdersConfig;
        this.lastIntegrationsConfig = integrationsConfig;
        this.lastIntegrationRegistry = integrationRegistry;
        this.cache.setMaxEntries(placeholdersConfig.cacheMaxEntries());
        BooleanLabels.setDefaults(placeholdersConfig.booleanTrueLabel(), placeholdersConfig.booleanFalseLabel());
        // Bump generation immediately so in-flight threads reading the previous snapshot cannot populate cache.
        this.cache.clear();

        Map<String, ModuleStatus> statuses = new LinkedHashMap<>();
        Map<String, ActiveModule> exactLookup = new LinkedHashMap<>();
        Map<String, String> disabledExactOwners = new LinkedHashMap<>();
        List<PrefixEntry> prefixLookup = new ArrayList<>();
        Map<String, ActiveModule> relationalExactLookup = new LinkedHashMap<>();
        Map<String, String> disabledRelationalExactOwners = new LinkedHashMap<>();
        List<PrefixEntry> relationalPrefixLookup = new ArrayList<>();
        Set<String> documented = new LinkedHashSet<>();
        Set<String> documentedRelational = new LinkedHashSet<>();

        for (Map.Entry<String, PlaceholderModule> entry : modules.entrySet()) {
            String id = entry.getKey();
            PlaceholderModule module = entry.getValue();
            ModuleStatus status = evaluateStatus(module, placeholdersConfig, integrationsConfig, integrationRegistry);
            statuses.put(id, status);
            debug("Module '" + id + "' evaluated -> " + status);

            boolean wasRunning = Boolean.TRUE.equals(runningStates.get(id));
            boolean shouldRun = status == ModuleStatus.ENABLED;

            if (!shouldRun) {
                if (wasRunning) {
                    safeDisable(module);
                    runningStates.put(id, false);
                }
                continue;
            }

            try {
                module.configure(placeholdersConfig.moduleSection(id));
                if (!wasRunning) {
                    module.onEnable();
                    runningStates.put(id, true);
                }
            } catch (RuntimeException | LinkageError e) {
                PluginLog.error(platform.logger(), "Placeholder module init (" + id + ")", e);
                if (wasRunning) {
                    safeDisable(module);
                    runningStates.put(id, false);
                }
                statuses.put(id, ModuleStatus.FAILED);
                continue;
            }

            Set<String> disabledKeys = placeholdersConfig.disabledPlaceholders(id);
            long ttlMillis = placeholdersConfig.cacheTtlMillis(id);
            boolean parsePapi = placeholdersConfig.parsePapi(id);
            String permission = placeholdersConfig.modulePermission(id);
            String viewerPermission = placeholdersConfig.moduleViewerPermission(id);
            String noPermValue = placeholdersConfig.moduleNoPermissionValue(id);
            ActiveModule active = ActiveModule.of(
                    id, module, disabledKeys, ttlMillis, parsePapi, permission, viewerPermission, noPermValue
            );

            for (String key : module.exactKeys()) {
                String normalized = key.toLowerCase(Locale.ROOT);
                if (active.isDisabledKey(normalized)) {
                    disabledExactOwners.putIfAbsent(normalized, id);
                } else {
                    ActiveModule previous = exactLookup.put(normalized, active);
                    if (previous != null && !previous.moduleId().equals(id)) {
                        platform.logger().warning("Placeholder key '" + normalized + "' from module '" + id
                                + "' overrides previous module '" + previous.moduleId() + "'.");
                    }
                }
            }
            for (String prefix : module.keyPrefixes()) {
                String normalized = prefix.toLowerCase(Locale.ROOT);
                if (!active.isDisabledPrefix(normalized)) {
                    prefixLookup.add(new PrefixEntry(normalized, active));
                }
            }
            for (String relKey : module.relationalKeys()) {
                String normalized = relKey.toLowerCase(Locale.ROOT);
                if (active.isDisabledKey(normalized)) {
                    disabledRelationalExactOwners.putIfAbsent(normalized, id);
                } else {
                    ActiveModule previous = relationalExactLookup.put(normalized, active);
                    if (previous != null && !previous.moduleId().equals(id)) {
                        platform.logger().warning("Relational placeholder key '" + normalized + "' from module '" + id
                                + "' overrides previous module '" + previous.moduleId() + "'.");
                    }
                }
            }
            for (String relPrefix : module.relationalPrefixes()) {
                String normalized = relPrefix.toLowerCase(Locale.ROOT);
                if (!active.isDisabledPrefix(normalized)) {
                    relationalPrefixLookup.add(new PrefixEntry(normalized, active));
                    documentedRelational.add(normalized + "<args>");
                }
            }
            for (String docKey : module.documentedPlaceholders()) {
                String normalized = docKey.toLowerCase(Locale.ROOT);
                if (!active.isDisabledKey(normalized)) {
                    documented.add(docKey);
                }
            }
            for (String relDocKey : module.relationalKeys()) {
                String normalized = relDocKey.toLowerCase(Locale.ROOT);
                if (!active.isDisabledKey(normalized)) {
                    documentedRelational.add(relDocKey);
                }
            }
        }

        prefixLookup.sort((a, b) -> Integer.compare(b.prefix().length(), a.prefix().length()));
        relationalPrefixLookup.sort((a, b) -> Integer.compare(b.prefix().length(), a.prefix().length()));

        // Advance generation right before swapping snapshot so any straggler writes from old snapshot are rejected.
        long nextGeneration = this.cache.clear();
        this.snapshot = new DispatchSnapshot(
                nextGeneration,
                placeholdersConfig.enabled(),
                placeholdersConfig.fallbackValue(),
                Collections.unmodifiableMap(statuses),
                Collections.unmodifiableMap(exactLookup),
                Collections.unmodifiableMap(disabledExactOwners),
                List.copyOf(prefixLookup),
                Collections.unmodifiableMap(relationalExactLookup),
                Collections.unmodifiableMap(disabledRelationalExactOwners),
                List.copyOf(relationalPrefixLookup),
                Collections.unmodifiableSet(documented),
                Collections.unmodifiableSet(documentedRelational)
        );
    }

    public synchronized void shutdown() {
        // Stop accepting new dispatches and invalidate cache BEFORE disabling modules.
        this.snapshot = DispatchSnapshot.EMPTY;
        this.cache.clear();
        for (Map.Entry<String, PlaceholderModule> entry : modules.entrySet()) {
            String id = entry.getKey();
            if (Boolean.TRUE.equals(runningStates.get(id))) {
                safeDisable(entry.getValue());
                runningStates.put(id, false);
            }
        }
    }

    /** Clears all cached placeholder entries associated with {@code playerUuid}. */
    public void invalidatePlayer(UUID playerUuid) {
        if (playerUuid == null) return;
        cache.invalidatePlayer(playerUuid);
        for (PlaceholderModule module : List.copyOf(modules.values())) {
            try {
                module.onInvalidatePlayer(playerUuid);
            } catch (RuntimeException | LinkageError ignored) {
                // Best-effort
            }
        }
        IntegrationRegistry reg = this.lastIntegrationRegistry;
        if (reg != null) reg.invalidatePlayer(playerUuid);
    }

    /** Clears all cached placeholder entries belonging to {@code moduleId}. */
    public void invalidateModule(String moduleId) {
        if (moduleId != null && !moduleId.isBlank()) {
            String norm = moduleId.toLowerCase(Locale.ROOT);
            cache.invalidateModule(norm);
            PlaceholderModule module = modules.get(norm);
            if (module != null) {
                try {
                    module.onCacheClear();
                } catch (RuntimeException | LinkageError ignored) {
                    // Best-effort
                }
            }
        }
    }

    /** Clears the entire placeholder cache (including module-internal and integration caches). */
    public void invalidateAllCaches() {
        cache.clear();
        for (PlaceholderModule module : List.copyOf(modules.values())) {
            try {
                module.onCacheClear();
            } catch (RuntimeException | LinkageError ignored) {
                // Best-effort
            }
        }
        IntegrationRegistry reg = this.lastIntegrationRegistry;
        if (reg != null) reg.invalidateAllCaches();
    }

    public int cacheSize() {
        return cache.size();
    }

    public int cacheMaxEntries() {
        return cache.maxEntries();
    }

    /** Per-module resolution performance metrics snapshot. */
    public Map<String, ModuleMetrics.Snapshot> metrics() {
        return metrics.snapshotAll();
    }

    public ModuleMetrics.Snapshot metricsOf(String moduleId) {
        if (moduleId == null || moduleId.isBlank()) {
            return new ModuleMetrics.Snapshot("", 0, 0, 0, 0.0, 0.0, 0.0);
        }
        return metrics.snapshotOf(moduleId.toLowerCase(Locale.ROOT));
    }

    public void resetMetrics() {
        metrics.reset();
    }

    /**
     * Resolves nested external placeholders safely using the configured recursion
     * depth limit ({@code placeholder.max-nested-depth}) and per-request expansion budget.
     */
    public String parseNested(PlaceholderContext context, String input) {
        return nestedPapiGuard.parse(context, input);
    }

    /**
     * Resolves nested platform/FlectonePulse tags (e.g. {@code <display_name>})
     * safely under the same recursion depth and output budget as PAPI expansion.
     */
    public String parsePlatformTags(PlaceholderContext context, String input) {
        return nestedPapiGuard.parsePlatformTags(context, input);
    }

    /**
     * Resolves nested native {@code <<identifier>:key>} and {@code <rel_<identifier>:key>}
     * tags inside dynamic module inputs under the recursion depth guard.
     */
    public String resolveNestedNativeTags(PlaceholderContext context, String input) {
        if (input == null || input.isEmpty() || context == null) return input;
        if (input.indexOf('<') < 0 || input.indexOf(':') < 0) return input;
        String identifier = placeholderIdentifier();
        int passes = Math.max(1, maxNestedDepth());
        return nestedPapiGuard.runGuarded(input, () -> NativeTagProcessor.process(
                input,
                identifier,
                key -> resolve(key, withRawParams(context, key)),
                context.isRelational() ? key -> resolveRelational(key, withRawParams(context, key)) : null,
                passes
        ));
    }

    public String placeholderIdentifier() {
        CoreConfig cfg = coreConfigProvider != null ? coreConfigProvider.get() : null;
        return cfg != null ? cfg.placeholderIdentifier() : "fpc";
    }

    public int maxNestedDepth() {
        CoreConfig cfg = coreConfigProvider != null ? coreConfigProvider.get() : null;
        return cfg != null ? cfg.maxNestedPapiDepth() : 3;
    }

    private static PlaceholderContext withRawParams(PlaceholderContext context, String key) {
        if (context.isRelational()) {
            return PlaceholderContext.ofRelational(context.player(), context.viewer(), context.locale(), key);
        }
        if (context.player() != null) {
            return PlaceholderContext.ofOnline(context.player(), context.locale(), key);
        }
        if (context.playerUuid() != null) {
            return PlaceholderContext.ofOffline(context.playerUuid(), context.playerName(), context.locale(), key);
        }
        return PlaceholderContext.anonymous(context.locale(), key);
    }

    /** Resolves standard {@code %<identifier>_<rawParams>%} lock-free. */
    public String resolve(String rawParams, PlaceholderContext context) {
        return dispatch(rawParams, context, false);
    }

    /** Resolves relational {@code %rel_<identifier>_<rawParams>%} lock-free. */
    public String resolveRelational(String rawParams, PlaceholderContext context) {
        return dispatch(rawParams, context, true);
    }

    /**
     * Resolves a placeholder while returning full diagnostic metadata (matched module,
     * match type, cache hit/miss, permission check, latency) for {@code /fpc trace}.
     */
    public TraceResult trace(String rawParams, PlaceholderContext context, boolean relational, boolean bypassCache) {
        long totalStart = System.nanoTime();
        DispatchSnapshot current = this.snapshot;
        if (!current.masterEnabled() || rawParams == null || rawParams.isBlank() || context == null) {
            return new TraceResult(
                    rawParams != null ? rawParams : "", relational, null, "NONE",
                    false, false, !current.masterEnabled(), false, System.nanoTime() - totalStart, null
            );
        }

        String key = rawParams.toLowerCase(Locale.ROOT);
        Map<String, ActiveModule> exactMap = relational ? current.relationalExactLookup() : current.exactLookup();
        List<PrefixEntry> prefixes = relational ? current.relationalPrefixLookup() : current.prefixLookup();

        ActiveModule exact = exactMap.get(key);
        if (exact != null) {
            return traceResolve(current, exact, key, key, "EXACT", context, relational, bypassCache, true);
        }

        Map<String, String> disabledOwners = relational
                ? current.disabledRelationalExactOwners()
                : current.disabledExactOwners();
        String disabledOwner = disabledOwners.get(key);
        if (disabledOwner != null) {
            return new TraceResult(
                    key, relational, disabledOwner, "DISABLED",
                    false, false, true, false, System.nanoTime() - totalStart, null
            );
        }

        for (PrefixEntry prefix : prefixes) {
            if (key.startsWith(prefix.prefix())) {
                if (prefix.active().isDisabledKey(key)) {
                    return new TraceResult(
                            key, relational, prefix.active().moduleId(), "DISABLED",
                            false, false, true, false, System.nanoTime() - totalStart, null
                    );
                }
                if (!prefix.active().module().handles(key, relational)) {
                    continue;
                }
                TraceResult res = traceResolve(current, prefix.active(), key, rawParams, "PREFIX:" + prefix.prefix(), context, relational, bypassCache, false);
                if (res.value() != null || res.permissionDenied() || res.error()) {
                    return res;
                }
            }
        }

        return new TraceResult(
                key, relational, null, "UNMATCHED",
                false, false, false, false, System.nanoTime() - totalStart, null
        );
    }

    private TraceResult traceResolve(DispatchSnapshot current, ActiveModule active, String key, String cacheKeyText,
                                     String matchType, PlaceholderContext context, boolean relational,
                                     boolean bypassCache, boolean isExact) {
        long started = System.nanoTime();
        String moduleId = active.moduleId();

        if (active.isDisabledKey(key)) {
            return new TraceResult(key, relational, moduleId, "DISABLED", false, false, true, false, System.nanoTime() - started, null);
        }

        if (!hasRequiredPermission(active, context, relational)) {
            return new TraceResult(key, relational, moduleId, matchType, false, true, false, false, System.nanoTime() - started, active.noPermissionValue());
        }

        if (!bypassCache && active.cacheTtlMillis() > 0L) {
            PlaceholderCache.CacheKey cacheKey = buildCacheKey(active, key, cacheKeyText, context, relational);
            PlaceholderCache.LookupResult cached = cache.get(cacheKey);
            if (cached.hit()) {
                String val = cached.value() != null ? cached.value() : (isExact ? current.fallbackValue() : null);
                return new TraceResult(key, relational, moduleId, matchType, true, false, false, false, System.nanoTime() - started, val);
            }
        }

        String resolved;
        try {
            resolved = relational
                    ? active.module().resolveRelational(key, context)
                    : active.module().resolve(key, context);
        } catch (RuntimeException | LinkageError e) {
            return new TraceResult(key, relational, moduleId, matchType, false, false, false, true, System.nanoTime() - started, current.fallbackValue());
        }

        if (resolved != null && active.parsePapi()) {
            resolved = parseNested(context, resolved);
        }

        String finalValue = resolved != null ? resolved : (isExact ? current.fallbackValue() : null);
        return new TraceResult(key, relational, moduleId, matchType, false, false, false, false, System.nanoTime() - started, finalValue);
    }

    private String dispatch(String rawParams, PlaceholderContext context, boolean relational) {
        DispatchSnapshot current = this.snapshot;
        if (!current.masterEnabled() || rawParams == null || rawParams.isBlank() || context == null) {
            return null;
        }

        String key = rawParams.toLowerCase(Locale.ROOT);
        Map<String, ActiveModule> exactMap = relational ? current.relationalExactLookup() : current.exactLookup();
        List<PrefixEntry> prefixes = relational ? current.relationalPrefixLookup() : current.prefixLookup();

        ActiveModule exact = exactMap.get(key);
        if (exact != null) {
            String resolved = invokeResolve(current, exact, key, key, context, relational, true);
            return resolved != null ? resolved : current.fallbackValue();
        }

        for (PrefixEntry prefix : prefixes) {
            if (key.startsWith(prefix.prefix())) {
                if (prefix.active().isDisabledKey(key)) {
                    return null;
                }
                if (!prefix.active().module().handles(key, relational)) {
                    continue;
                }
                // Preserve original rawParams casing in cache key so case-sensitive dynamic placeholders never collide.
                String value = invokeResolve(current, prefix.active(), key, rawParams, context, relational, false);
                if (value != null) {
                    return value;
                }
            }
        }
        return null;
    }

    public boolean isModuleEnabled(String moduleId) {
        return statusOf(moduleId) == ModuleStatus.ENABLED;
    }

    public ModuleStatus statusOf(String moduleId) {
        if (moduleId == null || moduleId.isBlank()) return ModuleStatus.DISABLED_BY_CONFIG;
        return snapshot.statuses().getOrDefault(moduleId.toLowerCase(Locale.ROOT), ModuleStatus.DISABLED_BY_CONFIG);
    }

    public Map<String, ModuleStatus> statuses() {
        return snapshot.statuses();
    }

    public synchronized Map<String, PlaceholderModule> allModules() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(modules));
    }

    public List<String> formattedPlaceholders(String identifier) {
        String stdPrefix = "%" + identifier + "_";
        String relPrefix = "%rel_" + identifier + "_";
        DispatchSnapshot current = this.snapshot;
        List<String> out = new ArrayList<>(current.documentedPlaceholders().size() + current.documentedRelationalPlaceholders().size());
        for (String key : current.documentedPlaceholders()) {
            out.add(stdPrefix + key + "%");
        }
        for (String relKey : current.documentedRelationalPlaceholders()) {
            out.add(relPrefix + relKey + "%");
        }
        return List.copyOf(out);
    }

    private ModuleStatus evaluateStatus(PlaceholderModule module,
                                        PlaceholdersConfig placeholdersConfig,
                                        IntegrationsConfig integrationsConfig,
                                        IntegrationRegistry integrationRegistry) {
        if (!placeholdersConfig.enabled()) {
            return ModuleStatus.DISABLED_BY_MASTER;
        }
        if (!placeholdersConfig.isModuleEnabled(module.id(), module.defaultEnabled())) {
            return ModuleStatus.DISABLED_BY_CONFIG;
        }
        for (String requiredIntegration : module.requiredIntegrations()) {
            if (!integrationRegistry.isActive(requiredIntegration, integrationsConfig)) {
                return ModuleStatus.DISABLED_BY_INTEGRATION;
            }
        }
        return ModuleStatus.ENABLED;
    }

    private static boolean hasRequiredPermission(ActiveModule active, PlaceholderContext context, boolean relational) {
        if (relational && !active.viewerPermission().isEmpty()) {
            if (context.viewer() == null || !context.viewer().hasPermission(active.viewerPermission())) {
                return false;
            }
        }
        if (!active.permission().isEmpty()) {
            var subject = relational && active.viewerPermission().isEmpty() && context.viewer() != null
                    ? context.viewer()
                    : context.player();
            if (subject == null || !subject.hasPermission(active.permission())) {
                return false;
            }
        }
        return true;
    }

    private static PlaceholderCache.CacheKey buildCacheKey(ActiveModule active,
                                                           String key,
                                                           String cacheKeyText,
                                                           PlaceholderContext context,
                                                           boolean relational) {
        PlaceholderModule.CacheScope scope = active.module().cacheScope(key, relational);
        return switch (scope) {
            case GLOBAL -> new PlaceholderCache.CacheKey(active.moduleId(), cacheKeyText, relational, null, null, null);
            case PER_LOCALE -> new PlaceholderCache.CacheKey(active.moduleId(), cacheKeyText, relational, null, null, context.locale());
            case PER_PLAYER -> new PlaceholderCache.CacheKey(active.moduleId(), cacheKeyText, relational, context.playerUuid(), null, null);
            case PER_PLAYER_LOCALE -> new PlaceholderCache.CacheKey(active.moduleId(), cacheKeyText, relational, context.playerUuid(), null, context.locale());
            case RELATIONAL -> new PlaceholderCache.CacheKey(active.moduleId(), cacheKeyText, relational, context.playerUuid(), context.viewerUuid(), context.locale());
        };
    }

    private String invokeResolve(DispatchSnapshot current, ActiveModule active, String key, String cacheKeyText,
                                 PlaceholderContext context, boolean relational, boolean isExact) {
        if (active.isDisabledKey(key)) return null;

        long startedNanos = System.nanoTime();
        String moduleId = active.moduleId();

        if (!hasRequiredPermission(active, context, relational)) {
            long elapsed = System.nanoTime() - startedNanos;
            metrics.record(moduleId, false, false, elapsed);
            metrics.recordKey(moduleId, key, relational, false, false, elapsed);
            return active.noPermissionValue();
        }

        PlaceholderCache.CacheKey cacheKey = null;
        if (active.cacheTtlMillis() > 0L) {
            cacheKey = buildCacheKey(active, key, cacheKeyText, context, relational);
            PlaceholderCache.LookupResult cached = cache.get(cacheKey);
            if (cached.hit()) {
                long elapsed = System.nanoTime() - startedNanos;
                metrics.record(moduleId, true, false, elapsed);
                metrics.recordKey(moduleId, key, relational, true, false, elapsed);
                debug("Cache HIT [" + moduleId + ":" + key + "] -> " + cached.value());
                return cached.value();
            }
        }

        String resolved;
        try {
            resolved = relational
                    ? active.module().resolveRelational(key, context)
                    : active.module().resolve(key, context);
        } catch (RuntimeException | LinkageError e) {
            long elapsed = System.nanoTime() - startedNanos;
            metrics.record(moduleId, false, true, elapsed);
            metrics.recordKey(moduleId, key, relational, false, true, elapsed);
            PluginLog.warn(platform.logger(), "Placeholder resolve (" + moduleId + ":" + key + ")", e);
            return current.fallbackValue();
        }

        boolean nestedCacheable = true;
        if (resolved != null && active.parsePapi()) {
            NestedPapiGuard.ParseOutcome outcome = nestedPapiGuard.parseTrackingCacheability(context, resolved);
            resolved = outcome.value();
            nestedCacheable = outcome.cacheable();
        }

        // Only cache non-null results or exact-key nulls (never cache unknown prefix misses),
        // and never cache truncated nested expansions.
        if (cacheKey != null && nestedCacheable && (resolved != null || isExact)) {
            cache.put(current.cacheGeneration(), cacheKey, resolved, active.cacheTtlMillis());
        }
        long elapsed = System.nanoTime() - startedNanos;
        metrics.record(moduleId, false, false, elapsed);
        metrics.recordKey(moduleId, key, relational, false, false, elapsed);
        maybeLogSlow(moduleId, key, relational, elapsed);
        debug("Resolved [" + moduleId + ":" + key + (relational ? " (rel)" : "") + "] -> " + resolved);
        return resolved;
    }

    /** Returns up to {@code limit} slowest tracked placeholder keys (0 = all tracked). */
    public List<ModuleMetrics.KeySnapshot> slowestKeys(int limit) {
        return metrics.slowestKeys(limit);
    }

    private void maybeLogSlow(String moduleId, String key, boolean relational, long elapsedNanos) {
        CoreConfig cfg = coreConfigProvider != null ? coreConfigProvider.get() : null;
        if (cfg == null) return;
        long thresholdMs = cfg.slowThresholdMillis();
        if (thresholdMs <= 0L || elapsedNanos < thresholdMs * 1_000_000L) return;

        long now = System.nanoTime();
        String throttleKey = moduleId + ":" + key;
        if (slowLogTimestamps.size() > 256) {
            slowLogTimestamps.clear();
        }
        Long prev = slowLogTimestamps.get(throttleKey);
        if (prev != null && (now - prev) < SLOW_LOG_COOLDOWN_NANOS) {
            return;
        }
        slowLogTimestamps.put(throttleKey, now);
        platform.logger().warning("Slow placeholder [" + moduleId + ":" + (relational ? "rel_" : "") + key + "] took "
                + String.format(Locale.US, "%.2f", elapsedNanos / 1_000_000.0)
                + "ms (threshold: " + thresholdMs + "ms)");
    }

    private void debug(String message) {
        CoreConfig cfg = coreConfigProvider != null ? coreConfigProvider.get() : null;
        if (cfg != null && cfg.debug()) {
            platform.logger().info("[DEBUG] " + message);
        }
    }

    private void safeDisable(PlaceholderModule module) {
        try {
            module.onDisable();
        } catch (RuntimeException | LinkageError e) {
            PluginLog.warn(platform.logger(), "Placeholder module disable (" + module.id() + ")", e);
        }
    }

    private record ActiveModule(
            String moduleId,
            PlaceholderModule module,
            Set<String> disabledExact,
            List<String> disabledPrefixes,
            long cacheTtlMillis,
            boolean parsePapi,
            String permission,
            String viewerPermission,
            String noPermissionValue
    ) {
        static ActiveModule of(String moduleId,
                               PlaceholderModule module,
                               Set<String> disabledEntries,
                               long cacheTtlMillis,
                               boolean parsePapi,
                               String permission,
                               String viewerPermission,
                               String noPermissionValue) {
            Set<String> exact = new LinkedHashSet<>();
            List<String> prefixes = new ArrayList<>();
            for (String raw : disabledEntries) {
                if (raw.endsWith("*")) {
                    String prefix = raw.substring(0, raw.length() - 1);
                    if (!prefix.isEmpty()) prefixes.add(prefix);
                } else {
                    exact.add(raw);
                    if (raw.endsWith("_")) {
                        prefixes.add(raw);
                    }
                }
            }
            return new ActiveModule(
                    moduleId,
                    module,
                    Set.copyOf(exact),
                    List.copyOf(prefixes),
                    cacheTtlMillis,
                    parsePapi,
                    permission,
                    viewerPermission,
                    noPermissionValue
            );
        }

        boolean isDisabledKey(String key) {
            if (disabledExact.contains(key)) return true;
            for (String prefix : disabledPrefixes) {
                if (key.startsWith(prefix)) return true;
            }
            return false;
        }

        boolean isDisabledPrefix(String prefix) {
            if (disabledExact.contains(prefix)) return true;
            for (String disabledPrefix : disabledPrefixes) {
                if (prefix.equals(disabledPrefix) || prefix.startsWith(disabledPrefix)) return true;
            }
            return false;
        }
    }

    private record PrefixEntry(String prefix, ActiveModule active) {}

    private record DispatchSnapshot(
            long cacheGeneration,
            boolean masterEnabled,
            String fallbackValue,
            Map<String, ModuleStatus> statuses,
            Map<String, ActiveModule> exactLookup,
            Map<String, String> disabledExactOwners,
            List<PrefixEntry> prefixLookup,
            Map<String, ActiveModule> relationalExactLookup,
            Map<String, String> disabledRelationalExactOwners,
            List<PrefixEntry> relationalPrefixLookup,
            Set<String> documentedPlaceholders,
            Set<String> documentedRelationalPlaceholders
    ) {
        static final DispatchSnapshot EMPTY = new DispatchSnapshot(
                -1L, false, "", Map.of(), Map.of(), Map.of(), List.of(), Map.of(), Map.of(), List.of(), Set.of(), Set.of()
        );
    }
}
