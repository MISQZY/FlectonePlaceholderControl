package org.misqzy.flectoneplaceholdercontrol.bukkit;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.module.NativeTagProcessor;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.platform.ScheduledTask;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Scheduler;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages live ActionBar placeholder previews initiated by {@code /fpc watch}.
 * Automatically cleans up on player quit, stop command, or plugin shutdown.
 */
public final class PlaceholderWatchService {

    public static final long DEFAULT_INTERVAL_MS = 500L;
    public static final long MIN_INTERVAL_MS = 100L;
    public static final long MAX_INTERVAL_MS = 60_000L;

    private record ActiveWatch(String expression, ScheduledTask task) {}

    private final FlectonePlaceholderCore core;
    private final Scheduler scheduler;
    private final ConcurrentHashMap<UUID, ActiveWatch> watches = new ConcurrentHashMap<>();

    public PlaceholderWatchService(FlectonePlaceholderCore core, Scheduler scheduler) {
        this.core = core;
        this.scheduler = scheduler;
    }

    /** Starts (or replaces) a live ActionBar watch for {@code player}, returning the clamped interval in ms. */
    public long start(Player player, String expression, long intervalMs) {
        if (player == null || expression == null || expression.isBlank()) return DEFAULT_INTERVAL_MS;
        long clamped = Math.max(MIN_INTERVAL_MS, Math.min(MAX_INTERVAL_MS, intervalMs));
        UUID uuid = player.getUniqueId();
        stop(uuid);

        boolean keyOnly = isSimpleKey(expression);
        ScheduledTask task = scheduler.runSyncTimer(() -> tick(uuid, expression, keyOnly), 0L, clamped);
        watches.put(uuid, new ActiveWatch(expression, task));
        return clamped;
    }

    public boolean stop(UUID playerUuid) {
        if (playerUuid == null) return false;
        ActiveWatch existing = watches.remove(playerUuid);
        if (existing == null) return false;
        existing.task().cancel();
        Player player = Bukkit.getPlayer(playerUuid);
        if (player != null && player.isOnline()) {
            LegacyText.sendActionBar(player, Component.empty());
        }
        return true;
    }

    public boolean isWatching(UUID playerUuid) {
        return playerUuid != null && watches.containsKey(playerUuid);
    }

    public void stopAll() {
        for (UUID uuid : watches.keySet()) {
            ActiveWatch w = watches.remove(uuid);
            if (w != null) {
                w.task().cancel();
            }
        }
    }

    private void tick(UUID playerUuid, String expression, boolean keyOnly) {
        if (core.isShutdown()) {
            stop(playerUuid);
            return;
        }
        Player player = Bukkit.getPlayer(playerUuid);
        if (player == null || !player.isOnline()) {
            stop(playerUuid);
            return;
        }

        String locale = AddonMessages.resolveLocale(core, player);
        PlaceholderContext pCtx = PlaceholderContext.ofOnline(new BukkitPlayerAdapter(player), locale, keyOnly ? expression : "");
        String resolved;
        if (keyOnly) {
            resolved = core.moduleController().resolve(expression, pCtx);
            if (resolved == null) {
                resolved = "";
            }
        } else {
            String identifier = core.config().placeholderIdentifier();
            int passes = core.moduleController().maxNestedDepth();
            String withTags = NativeTagProcessor.process(
                    expression,
                    identifier,
                    key -> core.moduleController().resolve(key, PlaceholderContext.ofOnline(pCtx.player(), pCtx.locale(), key)),
                    null,
                    passes
            );
            resolved = core.moduleController().parseNested(pCtx, withTags);
            if (resolved != null && resolved.indexOf('<') >= 0 && resolved.indexOf('>') >= 0) {
                resolved = core.moduleController().parsePlatformTags(pCtx, resolved);
            }
            if (resolved == null) resolved = "";
        }

        Component bar = core.messages().deserializeRich(resolved);
        LegacyText.sendActionBar(player, bar);
    }

    private static boolean isSimpleKey(String expr) {
        for (int i = 0; i < expr.length(); i++) {
            char c = expr.charAt(i);
            if (Character.isWhitespace(c) || c == '%' || c == '{' || c == '}' || c == '<' || c == '>') {
                return false;
            }
        }
        return !expr.isEmpty();
    }
}
