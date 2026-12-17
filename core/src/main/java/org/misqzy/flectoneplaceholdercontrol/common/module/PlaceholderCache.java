package org.misqzy.flectoneplaceholdercontrol.common.module;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import com.github.benmanes.caffeine.cache.RemovalCause;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * High-performance, W-TinyLFU bounded TTL cache backed by Caffeine (matching
 * FlectonePulse's caching stack) with per-entry variable TTLs, monotonic
 * ticker, secondary per-UUID indexing for {@code O(k)} quit invalidation, and
 * generation stamping so stale pre-reload computations cannot write back.
 */
public final class PlaceholderCache {

    public static final int DEFAULT_MAX_ENTRIES = 8_192;
    private static final long MAX_TTL_MILLIS = 365L * 86_400_000L;

    public record CacheKey(
            String moduleId,
            String key,
            boolean relational,
            UUID playerUuid,
            UUID viewerUuid,
            String locale
    ) {}

    private record Entry(String value, long ttlNanos) {}

    private volatile int maxEntries;
    private final Cache<CacheKey, Entry> cache;
    private final ConcurrentHashMap<UUID, Set<CacheKey>> playerIndex = new ConcurrentHashMap<>();
    private final AtomicLong generation = new AtomicLong(0L);

    public PlaceholderCache() {
        this(() -> System.nanoTime() / 1_000_000L, DEFAULT_MAX_ENTRIES);
    }

    public PlaceholderCache(LongSupplier millisClock) {
        this(millisClock, DEFAULT_MAX_ENTRIES);
    }

    public PlaceholderCache(LongSupplier millisClock, int maxEntries) {
        this.maxEntries = Math.max(64, maxEntries);
        this.cache = Caffeine.newBuilder()
                .maximumSize(this.maxEntries)
                .ticker(() -> millisClock.getAsLong() * 1_000_000L)
                .expireAfter(new Expiry<CacheKey, Entry>() {
                    @Override
                    public long expireAfterCreate(CacheKey key, Entry value, long currentTime) {
                        return value.ttlNanos();
                    }

                    @Override
                    public long expireAfterUpdate(CacheKey key, Entry value, long currentTime, long currentDuration) {
                        return value.ttlNanos();
                    }

                    @Override
                    public long expireAfterRead(CacheKey key, Entry value, long currentTime, long currentDuration) {
                        return currentDuration;
                    }
                })
                .removalListener((CacheKey key, Entry value, RemovalCause cause) -> {
                    if (key != null && cause != RemovalCause.REPLACED) {
                        unindexKey(key);
                    }
                })
                .build();
    }

    public long generation() {
        return generation.get();
    }

    public int maxEntries() {
        return maxEntries;
    }

    /** Updates the maximum bounded cache size dynamically (applied on config reload). */
    public void setMaxEntries(int newMaxEntries) {
        int clamped = Math.max(64, newMaxEntries);
        this.maxEntries = clamped;
        cache.policy().eviction().ifPresent(eviction -> eviction.setMaximum(clamped));
    }

    /** Returns cached value (wrapped in {@link LookupResult}), or {@link LookupResult#MISS}. */
    public LookupResult get(CacheKey key) {
        Entry entry = cache.getIfPresent(key);
        if (entry == null) return LookupResult.MISS;
        return LookupResult.hit(entry.value());
    }

    public void put(CacheKey key, String value, long ttlMillis) {
        put(generation.get(), key, value, ttlMillis);
    }

    /**
     * Stores {@code value} only if {@code expectedGeneration} still matches the
     * current cache generation (preventing stale pre-reload write-backs).
     */
    public void put(long expectedGeneration, CacheKey key, String value, long ttlMillis) {
        if (ttlMillis <= 0L || expectedGeneration != generation.get()) return;
        long clampedMs = Math.min(ttlMillis, MAX_TTL_MILLIS);
        long ttlNanos = TimeUnit.MILLISECONDS.toNanos(clampedMs);
        cache.put(key, new Entry(value, ttlNanos));
        indexKey(key);
        if (expectedGeneration != generation.get()) {
            cache.invalidate(key);
            unindexKey(key);
        }
    }

    public void invalidatePlayer(UUID playerUuid) {
        if (playerUuid == null) return;
        Set<CacheKey> keys = playerIndex.remove(playerUuid);
        if (keys == null || keys.isEmpty()) return;
        cache.invalidateAll(keys);
        for (CacheKey key : keys) {
            UUID other = playerUuid.equals(key.playerUuid()) ? key.viewerUuid() : key.playerUuid();
            if (other != null && !other.equals(playerUuid)) {
                Set<CacheKey> otherSet = playerIndex.get(other);
                if (otherSet != null) {
                    otherSet.remove(key);
                    if (otherSet.isEmpty()) playerIndex.remove(other, otherSet);
                }
            }
        }
    }

    public void invalidateModule(String moduleId) {
        if (moduleId == null) return;
        cache.asMap().keySet().removeIf(k -> {
            if (moduleId.equals(k.moduleId())) {
                unindexKey(k);
                return true;
            }
            return false;
        });
    }

    public long clear() {
        long nextGen = generation.incrementAndGet();
        cache.invalidateAll();
        playerIndex.clear();
        return nextGen;
    }

    public int size() {
        cache.cleanUp();
        return (int) Math.min(Integer.MAX_VALUE, cache.estimatedSize());
    }

    private void indexKey(CacheKey key) {
        UUID p = key.playerUuid();
        if (p != null) {
            playerIndex.computeIfAbsent(p, k -> ConcurrentHashMap.newKeySet()).add(key);
        }
        UUID v = key.viewerUuid();
        if (v != null && !v.equals(p)) {
            playerIndex.computeIfAbsent(v, k -> ConcurrentHashMap.newKeySet()).add(key);
        }
    }

    private void unindexKey(CacheKey key) {
        UUID p = key.playerUuid();
        if (p != null) {
            Set<CacheKey> set = playerIndex.get(p);
            if (set != null) {
                set.remove(key);
                if (set.isEmpty()) playerIndex.remove(p, set);
            }
        }
        UUID v = key.viewerUuid();
        if (v != null && !v.equals(p)) {
            Set<CacheKey> set = playerIndex.get(v);
            if (set != null) {
                set.remove(key);
                if (set.isEmpty()) playerIndex.remove(v, set);
            }
        }
    }

    public record LookupResult(boolean hit, String value) {
        public static final LookupResult MISS = new LookupResult(false, null);

        public static LookupResult hit(String value) {
            return new LookupResult(true, value);
        }
    }
}
