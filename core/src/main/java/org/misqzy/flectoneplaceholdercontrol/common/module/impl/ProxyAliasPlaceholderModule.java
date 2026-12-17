package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderInputUtil;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderPipeline;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Governance & proxy/alias placeholder module: wraps third-party PlaceholderAPI
 * placeholders into short, permission-guarded {@code %fpc_<alias>%} (or relational
 * {@code %rel_fpc_<alias>%}) with:
 * <ul>
 *   <li>Parameterized aliases ({@code $1}, {@code $2}, ..., {@code $args})</li>
 *   <li>Post-resolution {@code pipeline: [...]} transformations</li>
 *   <li>Per-alias {@code cache-ttl-ms} and Stale-While-Revalidate ({@code stale-while-revalidate: true})</li>
 *   <li>Slow/failing expansion Circuit Breaker ({@code max-latency-ms}, {@code failure-threshold}, {@code open-duration-ms})</li>
 *   <li>Automatic fallback and {@code format-when-non-empty} wrapping</li>
 * </ul>
 */
@Singleton
public final class ProxyAliasPlaceholderModule implements PlaceholderModule {

    private static final Pattern PARAM_TOKEN = Pattern.compile("\\$(?:args|[1-9])");

    private record AliasDef(
            String key,
            String target,
            String fallback,
            String permission,
            String noPermissionValue,
            String formatWhenNonEmpty,
            PlaceholderPipeline pipeline,
            boolean parameterized,
            boolean relational,
            long cacheTtlMillis,
            boolean staleWhileRevalidate,
            long maxLatencyNanos,
            int failureThreshold,
            long openDurationNanos,
            BreakerState breaker
    ) {}

    private static final class BreakerState {
        final AtomicInteger consecutiveFailures = new AtomicInteger();
        volatile long openUntilNanos;
    }

    private record AliasCacheKey(String alias, String args, boolean relational, UUID playerUuid, UUID viewerUuid, String locale) {}

    private record CachedValue(String value, long freshUntilNanos, long hardExpireNanos) {}

    private record Snapshot(
            Map<String, AliasDef> exactStandard,
            Map<String, AliasDef> prefixStandard,
            Map<String, AliasDef> exactRelational,
            Map<String, AliasDef> prefixRelational,
            Set<String> documented
    ) {
        static final Snapshot EMPTY = new Snapshot(Map.of(), Map.of(), Map.of(), Map.of(), Set.of());
    }

    private final Provider<PlaceholderModuleController> controllerProvider;
    private final Platform platform;
    private final Provider<Messages> messagesProvider;

    private volatile Snapshot snapshot = Snapshot.EMPTY;

    private final Cache<AliasCacheKey, CachedValue> aliasCache = Caffeine.newBuilder()
            .maximumSize(4_096)
            .expireAfterAccess(10, TimeUnit.MINUTES)
            .build();

    private final Set<AliasCacheKey> inFlightRefreshes = ConcurrentHashMap.newKeySet();

    public ProxyAliasPlaceholderModule(Provider<PlaceholderModuleController> controllerProvider, Platform platform) {
        this(controllerProvider, platform, null);
    }

    @Inject
    public ProxyAliasPlaceholderModule(Provider<PlaceholderModuleController> controllerProvider,
                                       Platform platform,
                                       Provider<Messages> messagesProvider) {
        this.controllerProvider = controllerProvider;
        this.platform = platform;
        this.messagesProvider = messagesProvider;
    }

    @Override public String id() { return "proxy"; }
    @Override public String descriptionKey() { return "module.description.proxy"; }
    @Override public Set<String> exactKeys() { return snapshot.exactStandard().keySet(); }
    @Override public Set<String> keyPrefixes() { return snapshot.prefixStandard().keySet(); }
    @Override public Set<String> relationalKeys() { return snapshot.exactRelational().keySet(); }
    @Override public Set<String> relationalPrefixes() { return snapshot.prefixRelational().keySet(); }
    @Override public Set<String> documentedPlaceholders() { return snapshot.documented(); }

    @Override
    public CacheScope cacheScope(String key, boolean relational) {
        return relational ? CacheScope.RELATIONAL : CacheScope.PER_PLAYER_LOCALE;
    }

    @Override
    public boolean handles(String key, boolean relational) {
        if (key == null) return false;
        Snapshot snap = this.snapshot;
        if (relational) {
            if (snap.exactRelational().containsKey(key)) return true;
            for (String prefix : snap.prefixRelational().keySet()) {
                if (key.startsWith(prefix)) return true;
            }
            return false;
        }
        if (snap.exactStandard().containsKey(key)) return true;
        for (String prefix : snap.prefixStandard().keySet()) {
            if (key.startsWith(prefix)) return true;
        }
        return false;
    }

    @Override
    public void configure(ConfigView config) {
        aliasCache.invalidateAll();
        inFlightRefreshes.clear();

        if (config.getBoolean("parse-papi", false) && platform != null && platform.logger() != null) {
            platform.logger().warning("modules.proxy.parse-papi is enabled; proxy already resolves target placeholders, so double-parsing may re-evaluate untrusted output.");
        }

        Map<String, AliasDef> exactStd = new LinkedHashMap<>();
        Map<String, AliasDef> prefixStd = new LinkedHashMap<>();
        Map<String, AliasDef> exactRel = new LinkedHashMap<>();
        Map<String, AliasDef> prefixRel = new LinkedHashMap<>();
        Set<String> documented = new LinkedHashSet<>();

        ConfigView section = config.getSection("entries");
        if (section != null) {
            for (String key : section.keys()) {
                ConfigView entry = section.getDirectSection(key);
                if (entry == null) continue;
                String target = entry.getString("target", "").trim();
                if (target.isEmpty()) continue;

                String normKey = key.toLowerCase(Locale.ROOT);
                boolean parameterized = PARAM_TOKEN.matcher(target).find();
                boolean relational = entry.getBoolean("relational", false);
                long cacheTtlMs = Math.max(0L, entry.getLong("cache-ttl-ms", 0L));
                boolean swr = entry.getBoolean("stale-while-revalidate", false) && cacheTtlMs > 0L;
                long maxLatencyMs = Math.max(0L, entry.getLong("max-latency-ms", 0L));
                int failureThreshold = Math.max(1, entry.getInt("failure-threshold", 3));
                long openDurationMs = Math.max(1_000L, entry.getLong("open-duration-ms", 10_000L));

                PlaceholderPipeline pipeline = PlaceholderPipeline.compile(
                        entry.getStringList("pipeline"),
                        platform != null ? platform.logger() : null,
                        "modules.proxy.entries." + normKey
                );

                AliasDef def = new AliasDef(
                        normKey,
                        target,
                        entry.getString("fallback", ""),
                        entry.getString("permission", "").trim(),
                        entry.getString("no-permission-value", ""),
                        entry.getString("format-when-non-empty", ""),
                        pipeline,
                        parameterized,
                        relational,
                        cacheTtlMs,
                        swr,
                        TimeUnit.MILLISECONDS.toNanos(maxLatencyMs),
                        failureThreshold,
                        TimeUnit.MILLISECONDS.toNanos(openDurationMs),
                        new BreakerState()
                );

                if (relational) {
                    if (parameterized) {
                        prefixRel.put(normKey + "_", def);
                    } else {
                        exactRel.put(normKey, def);
                    }
                } else {
                    if (parameterized) {
                        prefixStd.put(normKey + "_", def);
                        documented.add(normKey + "_<args>");
                    } else {
                        exactStd.put(normKey, def);
                        documented.add(normKey);
                    }
                }
            }
        }
        this.snapshot = new Snapshot(
                Collections.unmodifiableMap(exactStd),
                Collections.unmodifiableMap(prefixStd),
                Collections.unmodifiableMap(exactRel),
                Collections.unmodifiableMap(prefixRel),
                Collections.unmodifiableSet(documented)
        );
    }

    @Override
    public void onDisable() {
        onCacheClear();
    }

    @Override
    public void onCacheClear() {
        aliasCache.invalidateAll();
        inFlightRefreshes.clear();
    }

    @Override
    public void onInvalidatePlayer(UUID playerUuid) {
        if (playerUuid == null) return;
        aliasCache.asMap().keySet().removeIf(k ->
                playerUuid.equals(k.playerUuid()) || playerUuid.equals(k.viewerUuid()));
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        return resolveInternal(key, context, false);
    }

    @Override
    public String resolveRelational(String key, PlaceholderContext context) {
        return resolveInternal(key, context, true);
    }

    private String resolveInternal(String key, PlaceholderContext context, boolean relational) {
        Snapshot snap = this.snapshot;
        AliasDef def = (relational ? snap.exactRelational() : snap.exactStandard()).get(key);
        String rawArgs = "";

        if (def == null) {
            Map<String, AliasDef> prefixMap = relational ? snap.prefixRelational() : snap.prefixStandard();
            String bestPrefix = null;
            for (Map.Entry<String, AliasDef> e : prefixMap.entrySet()) {
                if (key.startsWith(e.getKey()) && (bestPrefix == null || e.getKey().length() > bestPrefix.length())) {
                    bestPrefix = e.getKey();
                    def = e.getValue();
                }
            }
            if (def == null) return null;
            String source = (context.rawParams() != null && context.rawParams().equalsIgnoreCase(key))
                    ? context.rawParams()
                    : key;
            rawArgs = source.substring(bestPrefix.length());
        }

        if (!def.permission().isEmpty()) {
            var subject = relational && context.viewer() != null ? context.viewer() : context.player();
            if (subject == null || !subject.hasPermission(def.permission())) {
                return def.noPermissionValue();
            }
        }

        long nowNanos = System.nanoTime();
        AliasCacheKey cacheKey = def.cacheTtlMillis() > 0L
                ? new AliasCacheKey(def.key(), rawArgs, relational, context.playerUuid(), context.viewerUuid(), context.locale())
                : null;

        CachedValue cached = cacheKey != null ? aliasCache.getIfPresent(cacheKey) : null;

        // Check circuit breaker first (never leak another player's value: only use per-context cache or fallback).
        if (def.maxLatencyNanos() > 0L && nowNanos < def.breaker().openUntilNanos) {
            return cached != null ? cached.value() : def.fallback();
        }

        // Per-alias cache hit or SWR serve-stale + async refresh
        if (cached != null) {
            if (nowNanos < cached.freshUntilNanos()) {
                return cached.value();
            }
            if (def.staleWhileRevalidate() && nowNanos < cached.hardExpireNanos()) {
                triggerAsyncRefresh(def, rawArgs, context, cacheKey);
                return cached.value();
            }
        }

        String computed = evaluate(def, rawArgs, context);
        storeCached(def, cacheKey, computed, System.nanoTime());
        return computed;
    }

    private void triggerAsyncRefresh(AliasDef def, String rawArgs, PlaceholderContext context, AliasCacheKey cacheKey) {
        if (!inFlightRefreshes.add(cacheKey)) return;
        Runnable task = () -> {
            try {
                String refreshed = evaluate(def, rawArgs, context);
                storeCached(def, cacheKey, refreshed, System.nanoTime());
            } finally {
                inFlightRefreshes.remove(cacheKey);
            }
        };
        if (platform != null && platform.scheduler() != null) {
            platform.scheduler().runAsync(task);
        } else {
            task.run();
        }
    }

    private void storeCached(AliasDef def, AliasCacheKey cacheKey, String value, long nowNanos) {
        if (cacheKey == null || def.cacheTtlMillis() <= 0L) return;
        long ttlNanos = TimeUnit.MILLISECONDS.toNanos(def.cacheTtlMillis());
        long hardNanos = def.staleWhileRevalidate()
                ? Math.max(ttlNanos * 10L, TimeUnit.SECONDS.toNanos(60L))
                : ttlNanos;
        aliasCache.put(cacheKey, new CachedValue(value, nowNanos + ttlNanos, nowNanos + hardNanos));
    }

    private String evaluate(AliasDef def, String rawArgs, PlaceholderContext context) {
        String target = def.parameterized() ? substituteArgs(def.target(), rawArgs) : def.target();
        PlaceholderModuleController controller = controllerProvider.get();

        long started = System.nanoTime();
        String parsed;
        boolean failed = false;
        try {
            parsed = PlaceholderInputUtil.resolveNestedInput(controller, context, target);
        } catch (RuntimeException | LinkageError e) {
            failed = true;
            parsed = null;
        }
        long elapsed = System.nanoTime() - started;

        if (def.maxLatencyNanos() > 0L) {
            if (failed || elapsed > def.maxLatencyNanos()) {
                int failures = def.breaker().consecutiveFailures.incrementAndGet();
                if (failures >= def.failureThreshold()) {
                    def.breaker().openUntilNanos = System.nanoTime() + def.openDurationNanos();
                    def.breaker().consecutiveFailures.set(0);
                    if (platform != null && platform.logger() != null) {
                        platform.logger().warning("Proxy circuit breaker OPEN for '" + def.key()
                                + "' (last latency: " + TimeUnit.NANOSECONDS.toMillis(elapsed) + "ms).");
                    }
                }
            } else {
                def.breaker().consecutiveFailures.set(0);
            }
        }

        if (failed || parsed == null || parsed.isBlank() || parsed.equals(target)) {
            return def.fallback();
        }

        String result = parsed;
        if (!def.pipeline().isEmpty()) {
            Messages messages = messagesProvider != null ? messagesProvider.get() : null;
            result = def.pipeline().apply(result, context.locale(), messages);
        }
        if (result == null || result.isBlank()) {
            return def.fallback();
        }
        if (!def.formatWhenNonEmpty().isEmpty()) {
            result = def.formatWhenNonEmpty().replace("%value%", result);
        }
        return result;
    }

    static String substituteArgs(String template, String rawArgs) {
        String safeArgs = rawArgs != null ? rawArgs : "";
        java.util.List<String> parts = safeArgs.isEmpty()
                ? java.util.List.of()
                : PlaceholderInputUtil.splitAtDepthZero(safeArgs, '_', 0);
        Matcher m = PARAM_TOKEN.matcher(template);
        StringBuilder sb = new StringBuilder(template.length() + safeArgs.length());
        while (m.find()) {
            String token = m.group();
            String repl;
            if ("$args".equals(token)) {
                repl = safeArgs;
            } else {
                int idx = (token.charAt(1) - '1');
                repl = idx >= 0 && idx < parts.size() ? parts.get(idx) : "";
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(repl));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
