package org.misqzy.flectoneplaceholdercontrol.bukkit.integration.external;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.cacheddata.CachedMetaData;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.InheritanceNode;
import net.luckperms.api.query.QueryOptions;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.integration.LuckPermsBridge;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Real LuckPerms integration controlled via {@code integrations.yml}
 * ({@code integrations.luckperms.enabled}) and implementing {@link LuckPermsBridge}.
 *
 * <p>Online players are read directly from LuckPerms' in-memory user cache using
 * contextual {@link QueryOptions}; offline players are served from a bounded
 * Caffeine async cache populated via {@code UserManager#loadUser(UUID)} so
 * PlaceholderAPI calls never block the main server thread.</p>
 */
@Singleton
public final class LuckPermsIntegration extends AbstractPluginIntegration implements LuckPermsBridge {

    private static final long OFFLINE_CACHE_TTL_MILLIS = 10_000L;
    private static final int OFFLINE_CACHE_MAX_ENTRIES = 2_048;

    private record CachedMeta(
            String group,
            String groupsCsv,
            Set<String> inheritedGroups,
            Map<String, Long> groupExpiriesEpochMs,
            String prefix,
            String suffix,
            int weight,
            Map<String, String> meta,
            long fetchedAtMillis
    ) {
        static final CachedMeta EMPTY = new CachedMeta("", "", Set.of(), Map.of(), "", "", 0, Map.of(), 0L);
    }

    private final Provider<PlaceholderModuleController> controllerProvider;

    private volatile Object apiRef;
    private final Cache<UUID, CachedMeta> offlineCache = Caffeine.newBuilder()
            .maximumSize(OFFLINE_CACHE_MAX_ENTRIES)
            .expireAfterWrite(10, TimeUnit.MINUTES)
            .build();
    private final Set<UUID> loadsInFlight = ConcurrentHashMap.newKeySet();
    private final AtomicLong hookGeneration = new AtomicLong();

    @Inject
    public LuckPermsIntegration(Provider<PlaceholderModuleController> controllerProvider) {
        this.controllerProvider = controllerProvider;
    }

    @Override
    public String id() {
        return "luckperms";
    }

    @Override
    public String pluginName() {
        return "LuckPerms";
    }

    public int offlineCacheSize() {
        offlineCache.cleanUp();
        return (int) Math.min(Integer.MAX_VALUE, offlineCache.estimatedSize());
    }

    @Override
    protected boolean onHook(ConfigView config) {
        try {
            Object api = Live.acquire();
            if (api == null) return false;
            this.apiRef = api;
            return true;
        } catch (RuntimeException | LinkageError e) {
            this.apiRef = null;
            return false;
        }
    }

    @Override
    public boolean reload(ConfigView config) {
        this.offlineCache.invalidateAll();
        if (isAvailable()) {
            return true;
        }
        return super.reload(config);
    }

    @Override
    public void onCacheClear() {
        this.offlineCache.invalidateAll();
    }

    @Override
    public void onInvalidatePlayer(UUID playerUuid) {
        if (playerUuid != null) {
            this.offlineCache.invalidate(playerUuid);
        }
    }

    @Override
    protected void onUnhook() {
        hookGeneration.incrementAndGet();
        this.apiRef = null;
        this.offlineCache.invalidateAll();
        this.loadsInFlight.clear();
    }

    @Override
    public boolean isAvailable() {
        return isHooked() && apiRef != null;
    }

    @Override
    public String primaryGroup(UUID uuid) {
        return resolveMeta(uuid).group();
    }

    @Override
    public String groups(UUID uuid) {
        return resolveMeta(uuid).groupsCsv();
    }

    @Override
    public String prefix(UUID uuid) {
        return resolveMeta(uuid).prefix();
    }

    @Override
    public String suffix(UUID uuid) {
        return resolveMeta(uuid).suffix();
    }

    @Override
    public int groupWeight(UUID uuid) {
        return resolveMeta(uuid).weight();
    }

    @Override
    public boolean isInGroup(UUID uuid, String group) {
        if (group == null || group.isBlank() || uuid == null) return false;
        return resolveMeta(uuid).inheritedGroups().contains(group.trim().toLowerCase(Locale.ROOT));
    }

    @Override
    public boolean hasPermission(UUID uuid, String node) {
        if (node == null || node.isBlank() || uuid == null) return false;
        Object api = apiRef;
        if (!isHooked() || api == null) return false;
        try {
            Boolean live = Live.readLoadedHasPermission(api, uuid, node);
            if (live != null) return live;
        } catch (RuntimeException | LinkageError ignored) {
            return false;
        }
        return false;
    }

    @Override
    public long groupExpiryMillis(UUID uuid, String group) {
        if (group == null || group.isBlank() || uuid == null) return 0L;
        String norm = group.trim().toLowerCase(Locale.ROOT);
        CachedMeta meta = resolveMeta(uuid);
        Long expiry = meta.groupExpiriesEpochMs().get(norm);
        if (expiry == null) {
            return meta.group().equalsIgnoreCase(norm) ? -1L : 0L;
        }
        if (expiry < 0L) return -1L;
        long remaining = expiry - System.currentTimeMillis();
        return remaining > 0L ? remaining : 0L;
    }

    @Override
    public String metaValue(UUID uuid, String key) {
        if (key == null || key.isEmpty()) return "";
        Object api = apiRef;
        if (!isHooked() || api == null || uuid == null) return "";
        try {
            String liveVal = Live.readLoadedMetaValue(api, uuid, key);
            if (liveVal != null) return liveVal;
        } catch (RuntimeException | LinkageError ignored) {
            return "";
        }
        CachedMeta cached = resolveMeta(uuid);
        return cached.meta().getOrDefault(key, "");
    }

    private CachedMeta resolveMeta(UUID uuid) {
        Object api = apiRef;
        if (!isHooked() || api == null || uuid == null) return CachedMeta.EMPTY;

        try {
            CachedMeta loaded = Live.readLoadedUser(api, uuid);
            if (loaded != null) {
                return loaded;
            }
        } catch (RuntimeException | LinkageError e) {
            return CachedMeta.EMPTY;
        }

        // Offline player: non-blocking cache lookup + deduplicated async refresh.
        long now = System.currentTimeMillis();
        CachedMeta cached = offlineCache.getIfPresent(uuid);
        if (cached != null && now - cached.fetchedAtMillis() < OFFLINE_CACHE_TTL_MILLIS) {
            return cached;
        }
        triggerOfflineLoad(api, uuid);
        return cached != null ? cached : CachedMeta.EMPTY;
    }

    private void triggerOfflineLoad(Object api, UUID uuid) {
        long gen = hookGeneration.get();
        if (!loadsInFlight.add(uuid)) return;
        try {
            Live.loadOfflineAsync(api, uuid, meta -> {
                if (!isHooked() || hookGeneration.get() != gen) return;
                long now = System.currentTimeMillis();
                offlineCache.put(uuid, meta != null
                        ? meta
                        : new CachedMeta("", "", Set.of(), Map.of(), "", "", 0, Map.of(), now));
                // Evict stale initial empty values from PlaceholderCache immediately once loaded.
                PlaceholderModuleController ctrl = controllerProvider != null ? controllerProvider.get() : null;
                if (ctrl != null) {
                    ctrl.invalidatePlayer(uuid);
                }
            }, () -> {
                if (hookGeneration.get() == gen) {
                    loadsInFlight.remove(uuid);
                }
            });
        } catch (RuntimeException | LinkageError e) {
            if (hookGeneration.get() == gen) {
                loadsInFlight.remove(uuid);
            }
        }
    }

    private static final class Live {
        private Live() {}

        static LuckPerms acquire() {
            return LuckPermsProvider.get();
        }

        static CachedMeta readLoadedUser(Object rawApi, UUID uuid) {
            LuckPerms lp = (LuckPerms) rawApi;
            User user = lp.getUserManager().getUser(uuid);
            return user != null ? extract(lp, user) : null;
        }

        static String readLoadedMetaValue(Object rawApi, UUID uuid, String key) {
            LuckPerms lp = (LuckPerms) rawApi;
            User user = lp.getUserManager().getUser(uuid);
            if (user == null) return null;
            QueryOptions opts = lp.getContextManager().getQueryOptions(user)
                    .orElseGet(lp.getContextManager()::getStaticQueryOptions);
            String val = user.getCachedData().getMetaData(opts).getMetaValue(key);
            return val != null ? val : "";
        }

        static Boolean readLoadedHasPermission(Object rawApi, UUID uuid, String node) {
            LuckPerms lp = (LuckPerms) rawApi;
            User user = lp.getUserManager().getUser(uuid);
            if (user == null) return null;
            QueryOptions opts = lp.getContextManager().getQueryOptions(user)
                    .orElseGet(lp.getContextManager()::getStaticQueryOptions);
            return user.getCachedData().getPermissionData(opts).checkPermission(node).asBoolean();
        }

        static void loadOfflineAsync(Object rawApi,
                                     UUID uuid,
                                     java.util.function.Consumer<CachedMeta> onResult,
                                     Runnable onFinally) {
            LuckPerms lp = (LuckPerms) rawApi;
            lp.getUserManager().loadUser(uuid).whenComplete((user, error) -> {
                try {
                    if (error == null && user != null) {
                        onResult.accept(extract(lp, user));
                    } else {
                        onResult.accept(null);
                    }
                } finally {
                    onFinally.run();
                }
            });
        }

        private static CachedMeta extract(LuckPerms lp, User user) {
            String primaryGroup = user.getPrimaryGroup();
            String groupName = primaryGroup != null ? primaryGroup : "";
            QueryOptions opts = lp.getContextManager().getQueryOptions(user)
                    .orElseGet(lp.getContextManager()::getStaticQueryOptions);
            CachedMetaData metaData = user.getCachedData().getMetaData(opts);
            String prefix = metaData.getPrefix();
            String suffix = metaData.getSuffix();
            Group group = !groupName.isEmpty() ? lp.getGroupManager().getGroup(groupName) : null;
            int weight = group != null ? group.getWeight().orElse(0) : 0;

            Set<String> inherited = new LinkedHashSet<>();
            List<String> displayGroups = new ArrayList<>();
            Collection<Group> groups = user.getInheritedGroups(opts);
            if (groups != null) {
                for (Group g : groups) {
                    if (g != null && g.getName() != null) {
                        displayGroups.add(g.getName());
                        inherited.add(g.getName().toLowerCase(Locale.ROOT));
                    }
                }
            }
            if (!groupName.isEmpty() && inherited.add(groupName.toLowerCase(Locale.ROOT))) {
                displayGroups.add(groupName);
            }

            Map<String, Long> expiries = new HashMap<>();
            for (InheritanceNode node : user.getNodes(NodeType.INHERITANCE)) {
                if (!node.getValue()) continue;
                String g = node.getGroupName().toLowerCase(Locale.ROOT);
                if (!node.hasExpiry()) {
                    expiries.put(g, -1L);
                } else {
                    Instant exp = node.getExpiry();
                    if (exp != null) {
                        long ms = exp.toEpochMilli();
                        Long prev = expiries.get(g);
                        if (prev == null || (prev >= 0L && ms > prev)) {
                            expiries.put(g, ms);
                        }
                    }
                }
            }

            Map<String, String> flatMeta = new HashMap<>();
            for (var entry : metaData.getMeta().entrySet()) {
                if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                    flatMeta.put(entry.getKey(), entry.getValue().getFirst());
                }
            }
            return new CachedMeta(
                    groupName,
                    String.join(", ", displayGroups),
                    Set.copyOf(inherited),
                    Map.copyOf(expiries),
                    prefix != null ? prefix : "",
                    suffix != null ? suffix : "",
                    weight,
                    Map.copyOf(flatMeta),
                    System.currentTimeMillis()
            );
        }
    }
}
