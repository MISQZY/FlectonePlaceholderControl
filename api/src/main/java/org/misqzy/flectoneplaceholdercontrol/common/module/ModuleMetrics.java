package org.misqzy.flectoneplaceholdercontrol.common.module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * Low-overhead, lock-free per-module and per-key resolution profiler tracking
 * total calls, cache hits, errors, average latency, and peak latency in microseconds.
 */
public final class ModuleMetrics {

    private static final int MAX_TRACKED_KEYS = 2048;

    public record Snapshot(
            String moduleId,
            long calls,
            long cacheHits,
            long errors,
            double avgMicros,
            double maxMicros,
            double hitRatePercent
    ) {}

    public record KeySnapshot(
            String key,
            String moduleId,
            boolean relational,
            long calls,
            long cacheHits,
            long errors,
            double avgMicros,
            double maxMicros
    ) {}

    private static final class Counter {
        final LongAdder calls = new LongAdder();
        final LongAdder cacheHits = new LongAdder();
        final LongAdder errors = new LongAdder();
        final LongAdder totalNanos = new LongAdder();
        final AtomicLong maxNanos = new AtomicLong();

        void record(boolean cacheHit, boolean error, long elapsedNanos) {
            long clamped = Math.max(0L, elapsedNanos);
            calls.increment();
            if (cacheHit) cacheHits.increment();
            if (error) errors.increment();
            totalNanos.add(clamped);
            maxNanos.accumulateAndGet(clamped, Math::max);
        }

        Snapshot snapshot(String moduleId) {
            long c = calls.sum();
            long hits = Math.min(cacheHits.sum(), c);
            long errs = errors.sum();
            long total = totalNanos.sum();
            long max = maxNanos.get();
            double avgUs = c > 0 ? (total / (double) c) / 1_000.0 : 0.0;
            double maxUs = max / 1_000.0;
            double hitRate = c > 0 ? Math.min(100.0, Math.max(0.0, (hits * 100.0) / c)) : 0.0;
            return new Snapshot(moduleId, c, hits, errs, avgUs, maxUs, hitRate);
        }

        KeySnapshot keySnapshot(String key, String moduleId, boolean relational) {
            long c = calls.sum();
            long hits = Math.min(cacheHits.sum(), c);
            long errs = errors.sum();
            long total = totalNanos.sum();
            long max = maxNanos.get();
            double avgUs = c > 0 ? (total / (double) c) / 1_000.0 : 0.0;
            double maxUs = max / 1_000.0;
            return new KeySnapshot(key, moduleId, relational, c, hits, errs, avgUs, maxUs);
        }
    }

    private record KeyId(String moduleId, String key, boolean relational) {}

    private final Map<String, Counter> counters = new ConcurrentHashMap<>();
    private final Map<KeyId, Counter> keyCounters = new ConcurrentHashMap<>();

    public void record(String moduleId, boolean cacheHit, boolean error, long elapsedNanos) {
        if (moduleId == null) return;
        String id = moduleId.toLowerCase(Locale.ROOT);
        counters.computeIfAbsent(id, k -> new Counter()).record(cacheHit, error, elapsedNanos);
    }

    public void recordKey(String moduleId, String key, boolean relational,
                          boolean cacheHit, boolean error, long elapsedNanos) {
        if (moduleId == null || key == null || key.isEmpty()) return;
        String normModule = moduleId.toLowerCase(Locale.ROOT);
        String normKey = key.length() > 96 ? key.substring(0, 96) : key;
        KeyId id = new KeyId(normModule, normKey, relational);
        Counter existing = keyCounters.get(id);
        if (existing != null) {
            existing.record(cacheHit, error, elapsedNanos);
            return;
        }
        if (keyCounters.size() >= MAX_TRACKED_KEYS) {
            return;
        }
        keyCounters.computeIfAbsent(id, k -> new Counter()).record(cacheHit, error, elapsedNanos);
    }

    public Snapshot snapshotOf(String moduleId) {
        if (moduleId == null) return new Snapshot("", 0, 0, 0, 0.0, 0.0, 0.0);
        String id = moduleId.toLowerCase(Locale.ROOT);
        Counter counter = counters.get(id);
        return counter != null ? counter.snapshot(id) : new Snapshot(id, 0, 0, 0, 0.0, 0.0, 0.0);
    }

    public void remove(String moduleId) {
        if (moduleId != null) {
            String id = moduleId.toLowerCase(Locale.ROOT);
            counters.remove(id);
            keyCounters.keySet().removeIf(k -> k.moduleId().equals(id));
        }
    }

    public Map<String, Snapshot> snapshotAll() {
        // Materialize immutable snapshots BEFORE sorting so concurrent LongAdder increments
        // cannot violate TimSort's comparator consistency contract.
        List<Snapshot> snapshots = new ArrayList<>(counters.size());
        for (Map.Entry<String, Counter> e : counters.entrySet()) {
            snapshots.add(e.getValue().snapshot(e.getKey()));
        }
        snapshots.sort((a, b) -> Long.compare(b.calls(), a.calls()));

        Map<String, Snapshot> out = new LinkedHashMap<>(snapshots.size());
        for (Snapshot s : snapshots) {
            out.put(s.moduleId(), s);
        }
        return Collections.unmodifiableMap(out);
    }

    /** Returns up to {@code limit} slowest resolved placeholder keys ordered by peak latency descending. */
    public List<KeySnapshot> slowestKeys(int limit) {
        if (keyCounters.isEmpty()) return List.of();
        List<KeySnapshot> list = new ArrayList<>(keyCounters.size());
        for (Map.Entry<KeyId, Counter> e : keyCounters.entrySet()) {
            KeyId id = e.getKey();
            list.add(e.getValue().keySnapshot(id.key(), id.moduleId(), id.relational()));
        }
        list.sort(Comparator.comparingDouble(KeySnapshot::maxMicros).reversed()
                .thenComparing(Comparator.comparingDouble(KeySnapshot::avgMicros).reversed())
                .thenComparing(Comparator.comparingLong(KeySnapshot::calls).reversed()));
        if (limit > 0 && list.size() > limit) {
            return List.copyOf(list.subList(0, limit));
        }
        return List.copyOf(list);
    }

    public void reset() {
        counters.clear();
        keyCounters.clear();
    }
}
