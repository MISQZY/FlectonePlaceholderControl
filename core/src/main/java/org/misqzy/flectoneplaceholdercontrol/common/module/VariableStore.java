package org.misqzy.flectoneplaceholdercontrol.common.module;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.misqzy.flectoneplaceholdercontrol.common.log.PluginLog;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe, persistent key/value runtime variable store supporting both
 * server-wide ({@code global}) and per-player ({@code players.<uuid>})
 * variables with optional TTL expiration and atomic YAML persistence
 * ({@code variables.yml}).
 */
@Singleton
public final class VariableStore {

    private static final String FILE_NAME = "variables.yml";
    private static final long TOP_CACHE_TTL_MS = 5_000L;

    public record VarEntry(String value, long expiresAtMillis) {
        public boolean isExpired(long nowMillis) {
            return expiresAtMillis > 0L && nowMillis >= expiresAtMillis;
        }
    }

    public record TopEntry(UUID playerUuid, double numericValue, String rawValue) {}

    private record CachedTop(long version, long computedAtMillis, List<TopEntry> entries) {}

    private final Platform platform;
    private final ConcurrentHashMap<String, VarEntry> globalVars = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, ConcurrentHashMap<String, VarEntry>> playerVars = new ConcurrentHashMap<>();
    private final AtomicLong playerVarsVersion = new AtomicLong();
    private final ConcurrentHashMap<String, CachedTop> topCache = new ConcurrentHashMap<>();
    private final AtomicBoolean savePending = new AtomicBoolean(false);
    private final Object ioLock = new Object();

    @Inject
    public VariableStore(Platform platform) {
        this.platform = platform;
        loadFromDisk();
    }

    public String getGlobal(String key) {
        if (key == null || key.isBlank()) return null;
        String norm = normalize(key);
        VarEntry entry = globalVars.get(norm);
        if (entry == null) return null;
        if (entry.isExpired(System.currentTimeMillis())) {
            globalVars.remove(norm, entry);
            scheduleSave();
            return null;
        }
        return entry.value();
    }

    public void setGlobal(String key, String value, long ttlMillis) {
        if (key == null || key.isBlank()) return;
        String norm = normalize(key);
        if (value == null) {
            if (globalVars.remove(norm) != null) scheduleSave();
            return;
        }
        long expiresAt = ttlMillis > 0L ? System.currentTimeMillis() + ttlMillis : 0L;
        globalVars.put(norm, new VarEntry(value, expiresAt));
        scheduleSave();
    }

    public boolean deleteGlobal(String key) {
        if (key == null || key.isBlank()) return false;
        boolean removed = globalVars.remove(normalize(key)) != null;
        if (removed) scheduleSave();
        return removed;
    }

    public double incrementGlobal(String key, double delta, long ttlMillis) {
        String norm = normalize(key);
        final double[] out = new double[1];
        long now = System.currentTimeMillis();
        globalVars.compute(norm, (k, existing) -> {
            double cur = 0.0;
            if (existing != null && !existing.isExpired(now)) {
                cur = PlaceholderInputUtil.parseLocaleNumber(existing.value()).orElse(0.0);
            }
            double next = cur + delta;
            out[0] = next;
            long expiresAt = ttlMillis > 0L ? now + ttlMillis : (existing != null && !existing.isExpired(now) ? existing.expiresAtMillis() : 0L);
            return new VarEntry(formatNumber(next), expiresAt);
        });
        scheduleSave();
        return out[0];
    }

    public boolean toggleGlobal(String key, long ttlMillis) {
        String norm = normalize(key);
        final boolean[] out = new boolean[1];
        long now = System.currentTimeMillis();
        globalVars.compute(norm, (k, existing) -> {
            boolean cur = existing != null && !existing.isExpired(now) && isTruthy(existing.value());
            boolean next = !cur;
            out[0] = next;
            long expiresAt = ttlMillis > 0L ? now + ttlMillis : (existing != null && !existing.isExpired(now) ? existing.expiresAtMillis() : 0L);
            return new VarEntry(String.valueOf(next), expiresAt);
        });
        scheduleSave();
        return out[0];
    }

    public int clearGlobal() {
        int count = globalVars.size();
        if (count > 0) {
            globalVars.clear();
            scheduleSave();
        }
        return count;
    }

    public Map<String, String> listGlobal() {
        long now = System.currentTimeMillis();
        Map<String, String> out = new TreeMap<>();
        globalVars.forEach((k, v) -> {
            if (!v.isExpired(now)) out.put(k, v.value());
        });
        return Collections.unmodifiableMap(out);
    }

    public Map<String, VarEntry> listGlobalEntries() {
        long now = System.currentTimeMillis();
        Map<String, VarEntry> out = new TreeMap<>();
        globalVars.forEach((k, v) -> {
            if (!v.isExpired(now)) out.put(k, v);
        });
        return Collections.unmodifiableMap(out);
    }

    public String getPlayer(UUID uuid, String key) {
        if (uuid == null || key == null || key.isBlank()) return null;
        ConcurrentHashMap<String, VarEntry> map = playerVars.get(uuid);
        if (map == null) return null;
        String norm = normalize(key);
        VarEntry entry = map.get(norm);
        if (entry == null) return null;
        if (entry.isExpired(System.currentTimeMillis())) {
            map.remove(norm, entry);
            if (map.isEmpty()) playerVars.remove(uuid, map);
            playerVarsVersion.incrementAndGet();
            scheduleSave();
            return null;
        }
        return entry.value();
    }

    public void setPlayer(UUID uuid, String key, String value, long ttlMillis) {
        if (uuid == null || key == null || key.isBlank()) return;
        String norm = normalize(key);
        if (value == null) {
            deletePlayer(uuid, norm);
            return;
        }
        long expiresAt = ttlMillis > 0L ? System.currentTimeMillis() + ttlMillis : 0L;
        playerVars.computeIfAbsent(uuid, u -> new ConcurrentHashMap<>())
                .put(norm, new VarEntry(value, expiresAt));
        playerVarsVersion.incrementAndGet();
        scheduleSave();
    }

    public boolean deletePlayer(UUID uuid, String key) {
        if (uuid == null || key == null || key.isBlank()) return false;
        ConcurrentHashMap<String, VarEntry> map = playerVars.get(uuid);
        if (map == null) return false;
        boolean removed = map.remove(normalize(key)) != null;
        if (map.isEmpty()) playerVars.remove(uuid, map);
        if (removed) {
            playerVarsVersion.incrementAndGet();
            scheduleSave();
        }
        return removed;
    }

    public double incrementPlayer(UUID uuid, String key, double delta, long ttlMillis) {
        String norm = normalize(key);
        final double[] out = new double[1];
        long now = System.currentTimeMillis();
        playerVars.computeIfAbsent(uuid, u -> new ConcurrentHashMap<>())
                .compute(norm, (k, existing) -> {
                    double cur = 0.0;
                    if (existing != null && !existing.isExpired(now)) {
                        cur = PlaceholderInputUtil.parseLocaleNumber(existing.value()).orElse(0.0);
                    }
                    double next = cur + delta;
                    out[0] = next;
                    long expiresAt = ttlMillis > 0L ? now + ttlMillis : (existing != null && !existing.isExpired(now) ? existing.expiresAtMillis() : 0L);
                    return new VarEntry(formatNumber(next), expiresAt);
                });
        playerVarsVersion.incrementAndGet();
        scheduleSave();
        return out[0];
    }

    public boolean togglePlayer(UUID uuid, String key, long ttlMillis) {
        if (uuid == null || key == null || key.isBlank()) return false;
        String norm = normalize(key);
        final boolean[] out = new boolean[1];
        long now = System.currentTimeMillis();
        playerVars.computeIfAbsent(uuid, u -> new ConcurrentHashMap<>())
                .compute(norm, (k, existing) -> {
                    boolean cur = existing != null && !existing.isExpired(now) && isTruthy(existing.value());
                    boolean next = !cur;
                    out[0] = next;
                    long expiresAt = ttlMillis > 0L ? now + ttlMillis : (existing != null && !existing.isExpired(now) ? existing.expiresAtMillis() : 0L);
                    return new VarEntry(String.valueOf(next), expiresAt);
                });
        playerVarsVersion.incrementAndGet();
        scheduleSave();
        return out[0];
    }

    public int clearPlayer(UUID uuid) {
        if (uuid == null) return 0;
        ConcurrentHashMap<String, VarEntry> removed = playerVars.remove(uuid);
        int count = removed != null ? removed.size() : 0;
        if (count > 0) {
            playerVarsVersion.incrementAndGet();
            scheduleSave();
        }
        return count;
    }

    /**
     * Returns the 1-based {@code position}-th highest numeric player entry for {@code key},
     * using a lightweight versioned leaderboard cache invalidated on every player-variable mutation.
     */
    public TopEntry topPlayer(String key, int position) {
        if (key == null || key.isBlank() || position < 1) return null;
        String norm = normalize(key);
        long ver = playerVarsVersion.get();
        long now = System.currentTimeMillis();

        CachedTop cached = topCache.get(norm);
        if (cached == null || cached.version() != ver || (now - cached.computedAtMillis()) >= TOP_CACHE_TTL_MS) {
            List<TopEntry> computed = computeTop(norm, now);
            cached = new CachedTop(ver, now, computed);
            if (topCache.size() > 256) {
                topCache.clear();
            }
            topCache.put(norm, cached);
        }
        List<TopEntry> list = cached.entries();
        return position <= list.size() ? list.get(position - 1) : null;
    }

    private List<TopEntry> computeTop(String normKey, long now) {
        List<TopEntry> entries = new ArrayList<>();
        for (Map.Entry<UUID, ConcurrentHashMap<String, VarEntry>> pe : playerVars.entrySet()) {
            VarEntry var = pe.getValue().get(normKey);
            if (var == null || var.isExpired(now)) continue;
            OptionalDouble num = PlaceholderInputUtil.parseLocaleNumber(var.value());
            if (num.isPresent() && Double.isFinite(num.getAsDouble())) {
                entries.add(new TopEntry(pe.getKey(), num.getAsDouble(), var.value()));
            }
        }
        entries.sort(Comparator.comparingDouble(TopEntry::numericValue).reversed()
                .thenComparing(e -> e.playerUuid().toString()));
        return List.copyOf(entries);
    }

    public Map<String, String> listPlayer(UUID uuid) {
        if (uuid == null) return Map.of();
        ConcurrentHashMap<String, VarEntry> map = playerVars.get(uuid);
        if (map == null) return Map.of();
        long now = System.currentTimeMillis();
        Map<String, String> out = new TreeMap<>();
        map.forEach((k, v) -> {
            if (!v.isExpired(now)) out.put(k, v.value());
        });
        return Collections.unmodifiableMap(out);
    }

    public Map<String, VarEntry> listPlayerEntries(UUID uuid) {
        if (uuid == null) return Map.of();
        ConcurrentHashMap<String, VarEntry> map = playerVars.get(uuid);
        if (map == null) return Map.of();
        long now = System.currentTimeMillis();
        Map<String, VarEntry> out = new TreeMap<>();
        map.forEach((k, v) -> {
            if (!v.isExpired(now)) out.put(k, v);
        });
        return Collections.unmodifiableMap(out);
    }

    /** Parses human-friendly TTL specs like {@code 30s}, {@code 10m}, {@code 2h}, {@code 7d}, or plain ms. */
    public static long parseTtlMillis(String raw) {
        return parseTtlMillisStrict(raw).orElse(0L);
    }

    /**
     * Strictly parses a TTL spec. Blank / {@code "0"} / {@code "none"} / {@code "permanent"}
     * return {@code OptionalLong.of(0L)}; malformed inputs return {@code OptionalLong.empty()}.
     */
    public static OptionalLong parseTtlMillisStrict(String raw) {
        if (raw == null || raw.isBlank()) return OptionalLong.of(0L);
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if ("0".equals(s) || "none".equals(s) || "permanent".equals(s) || "never".equals(s)) {
            return OptionalLong.of(0L);
        }
        long multiplier = 1L;
        if (s.endsWith("ms")) {
            s = s.substring(0, s.length() - 2);
        } else if (s.endsWith("s")) {
            multiplier = 1_000L;
            s = s.substring(0, s.length() - 1);
        } else if (s.endsWith("m")) {
            multiplier = 60_000L;
            s = s.substring(0, s.length() - 1);
        } else if (s.endsWith("h")) {
            multiplier = 3_600_000L;
            s = s.substring(0, s.length() - 1);
        } else if (s.endsWith("d")) {
            multiplier = 86_400_000L;
            s = s.substring(0, s.length() - 1);
        }
        try {
            long val = Long.parseLong(s.trim());
            if (val < 0L) return OptionalLong.empty();
            return OptionalLong.of(val == 0L ? 0L : Math.multiplyExact(val, multiplier));
        } catch (NumberFormatException | ArithmeticException e) {
            return OptionalLong.empty();
        }
    }

    /** Reloads {@code variables.yml} from disk (flushing any unsaved in-memory mutations first). */
    public void reloadFromDisk() {
        flushSync();
        if (platform == null || platform.dataFolder() == null) return;
        File file = new File(platform.dataFolder(), FILE_NAME);
        if (!file.isFile()) return;
        synchronized (ioLock) {
            globalVars.clear();
            playerVars.clear();
            topCache.clear();
            playerVarsVersion.incrementAndGet();
            loadFromDiskLocked(file);
        }
    }

    /** Flushes any pending variable updates synchronously (called on plugin shutdown). */
    public void flushSync() {
        if (savePending.getAndSet(false)) {
            writeToDisk();
        }
    }

    private void scheduleSave() {
        if (!savePending.compareAndSet(false, true)) return;
        if (platform != null && platform.scheduler() != null) {
            // Debounce bursts (250ms) and persist asynchronously while serializing snapshots under ioLock.
            platform.scheduler().runSyncLater(() -> platform.scheduler().runAsync(() -> {
                while (savePending.getAndSet(false)) {
                    writeToDisk();
                }
            }), 250L);
        } else {
            while (savePending.getAndSet(false)) {
                writeToDisk();
            }
        }
    }

    private void loadFromDisk() {
        if (platform == null || platform.dataFolder() == null) return;
        File file = new File(platform.dataFolder(), FILE_NAME);
        if (!file.isFile()) return;

        synchronized (ioLock) {
            loadFromDiskLocked(file);
        }
    }

    private void loadFromDiskLocked(File file) {
        try (InputStreamReader reader = new InputStreamReader(Files.newInputStream(file.toPath()), StandardCharsets.UTF_8)) {
            LoaderOptions opts = new LoaderOptions();
            Object loaded = new Yaml(new SafeConstructor(opts)).load(reader);
            if (!(loaded instanceof Map<?, ?> root)) return;

            long now = System.currentTimeMillis();
            Object g = root.get("global");
            if (g instanceof Map<?, ?> gMap) {
                readEntries(gMap, globalVars, now);
            }
            Object p = root.get("players");
            if (p instanceof Map<?, ?> pMap) {
                for (Map.Entry<?, ?> pe : pMap.entrySet()) {
                    if (pe.getKey() == null || !(pe.getValue() instanceof Map<?, ?> perPlayer)) continue;
                    try {
                        UUID uuid = UUID.fromString(String.valueOf(pe.getKey()));
                        ConcurrentHashMap<String, VarEntry> dest = new ConcurrentHashMap<>();
                        readEntries(perPlayer, dest, now);
                        if (!dest.isEmpty()) playerVars.put(uuid, dest);
                    } catch (IllegalArgumentException ignored) {
                        // Skip invalid UUID keys
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            PluginLog.warn(platform.logger(), "Load variables.yml", e);
        }
    }

    private static void readEntries(Map<?, ?> source, ConcurrentHashMap<String, VarEntry> dest, long now) {
        for (Map.Entry<?, ?> e : source.entrySet()) {
            if (e.getKey() == null || e.getValue() == null) continue;
            String key = normalize(String.valueOf(e.getKey()));
            if (e.getValue() instanceof Map<?, ?> nested) {
                Object valObj = nested.get("value");
                Object expObj = nested.get("expires");
                long exp = expObj instanceof Number n ? n.longValue() : 0L;
                if (valObj != null && (exp <= 0L || now < exp)) {
                    dest.put(key, new VarEntry(String.valueOf(valObj), exp));
                }
            } else {
                dest.put(key, new VarEntry(String.valueOf(e.getValue()), 0L));
            }
        }
    }

    private void writeToDisk() {
        if (platform == null || platform.dataFolder() == null) return;
        File dir = platform.dataFolder();
        File file = new File(dir, FILE_NAME);

        // Build snapshot INSIDE ioLock so earlier async writers can never overwrite fresher state.
        synchronized (ioLock) {
            long now = System.currentTimeMillis();
            Map<String, Object> root = new LinkedHashMap<>();
            Map<String, Object> globalOut = new TreeMap<>();
            globalVars.forEach((k, v) -> {
                if (!v.isExpired(now)) globalOut.put(k, serializeEntry(v));
            });
            root.put("global", globalOut);

            Map<String, Object> playersOut = new TreeMap<>();
            playerVars.forEach((uuid, map) -> {
                Map<String, Object> pOut = new TreeMap<>();
                map.forEach((k, v) -> {
                    if (!v.isExpired(now)) pOut.put(k, serializeEntry(v));
                });
                if (!pOut.isEmpty()) playersOut.put(uuid.toString(), pOut);
            });
            root.put("players", playersOut);

            Path tmp = null;
            try {
                Files.createDirectories(dir.toPath());
                tmp = Files.createTempFile(dir.toPath(), FILE_NAME + ".", ".tmp");
                DumperOptions dumper = new DumperOptions();
                dumper.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
                dumper.setSplitLines(false);
                dumper.setWidth(Integer.MAX_VALUE);
                Yaml yaml = new Yaml(dumper);
                try (OutputStreamWriter out = new OutputStreamWriter(Files.newOutputStream(tmp), StandardCharsets.UTF_8)) {
                    yaml.dump(root, out);
                }
                try {
                    Files.move(tmp, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(tmp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                PluginLog.warn(platform.logger(), "Save variables.yml", e);
                if (tmp != null) {
                    try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
                }
            }
        }
    }

    private static Object serializeEntry(VarEntry entry) {
        if (entry.expiresAtMillis() <= 0L) return entry.value();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("value", entry.value());
        m.put("expires", entry.expiresAtMillis());
        return m;
    }

    private static boolean isTruthy(String raw) {
        if (raw == null || raw.isBlank()) return false;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        return "true".equals(s) || "1".equals(s) || "yes".equals(s) || "on".equals(s);
    }

    private static String normalize(String key) {
        return key.trim().toLowerCase(Locale.ROOT);
    }

    private static String formatNumber(double val) {
        if (Math.rint(val) == val && Math.abs(val) < 1e15) {
            return String.valueOf((long) val);
        }
        return java.math.BigDecimal.valueOf(val).stripTrailingZeros().toPlainString();
    }
}
