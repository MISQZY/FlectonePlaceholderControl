package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.lang.TimeFormatter;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;

import java.util.Locale;
import java.util.Set;

/**
 * Exposes configurable server telemetry placeholders:
 * {@code server_online}, {@code server_max}, {@code server_tps},
 * {@code server_tps_5m}, {@code server_tps_15m}, {@code server_mspt},
 * {@code server_ram_used}, {@code server_ram_max}, {@code server_ram_percent},
 * {@code server_uptime}, {@code server_status}, and {@code server_world_online_<world>}.
 */
@Singleton
public final class ServerPlaceholderModule implements PlaceholderModule {

    private static final String WORLD_ONLINE_PREFIX = "server_world_online_";

    private static final Set<String> KEYS = Set.of(
            "server_online",
            "server_max",
            "server_tps",
            "server_tps_5m",
            "server_tps_15m",
            "server_mspt",
            "server_ram_used",
            "server_ram_max",
            "server_ram_percent",
            "server_uptime",
            "server_status"
    );

    private static final Set<String> DOCUMENTED = Set.of(
            "server_online",
            "server_max",
            "server_tps",
            "server_tps_5m",
            "server_tps_15m",
            "server_mspt",
            "server_ram_used",
            "server_ram_max",
            "server_ram_percent",
            "server_uptime",
            "server_status",
            "server_world_online_<world>"
    );

    private record Config(String statusOnline, String tpsFormat, String msptFormat, String msptUnavailable, String ramPercentFormat) {}

    private final Platform platform;
    private final Provider<Messages> messagesProvider;

    private volatile Config config = new Config("", "%.1f", "%.1f", "", "%.0f");

    public ServerPlaceholderModule(Platform platform) {
        this(platform, null);
    }

    @Inject
    public ServerPlaceholderModule(Platform platform, Provider<Messages> messagesProvider) {
        this.platform = platform;
        this.messagesProvider = messagesProvider;
    }

    @Override
    public String id() {
        return "server";
    }

    @Override
    public String descriptionKey() {
        return "module.description.server";
    }

    @Override
    public Set<String> exactKeys() {
        return KEYS;
    }

    @Override
    public Set<String> keyPrefixes() {
        return Set.of(WORLD_ONLINE_PREFIX);
    }

    @Override
    public Set<String> documentedPlaceholders() {
        return DOCUMENTED;
    }

    @Override
    public CacheScope cacheScope(String key, boolean relational) {
        if ("server_uptime".equals(key) || "server_status".equals(key) || "server_mspt".equals(key)) {
            return CacheScope.PER_LOCALE;
        }
        return CacheScope.GLOBAL;
    }

    @Override
    public void configure(ConfigView cfg) {
        String status = cfg.getString("status-label", "");
        String tpsFmt = validateFormat(cfg.getString("tps-format", "%.1f"), "%.1f", "tps-format");
        String msptFmt = validateFormat(cfg.getString("mspt-format", "%.1f"), "%.1f", "mspt-format");
        String msptUnavailable = cfg.getString("mspt-unavailable", "");
        String ramPctFmt = validateFormat(cfg.getString("ram-percent-format", "%.0f"), "%.0f", "ram-percent-format");
        this.config = new Config(status, tpsFmt, msptFmt, msptUnavailable, ramPctFmt);
    }

    private String validateFormat(String fmt, String fallback, String field) {
        try {
            String.format(Locale.US, fmt, 20.0);
            return fmt;
        } catch (IllegalArgumentException e) {
            if (platform.logger() != null) {
                platform.logger().warning("Invalid modules.server." + field + " '" + fmt + "'; falling back to '" + fallback + "'.");
            }
            return fallback;
        }
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        Config cfg = this.config;
        if (key.startsWith(WORLD_ONLINE_PREFIX)) {
            String source = (context.rawParams() != null && context.rawParams().equalsIgnoreCase(key))
                    ? context.rawParams()
                    : key;
            String worldName = source.substring(WORLD_ONLINE_PREFIX.length());
            if (worldName.isEmpty()) return null;
            int count = platform.worldOnlinePlayers(worldName);
            return String.valueOf(Math.max(0, count));
        }

        return switch (key) {
            case "server_online" -> String.valueOf(platform.onlinePlayers());
            case "server_max" -> String.valueOf(platform.maxPlayers());
            case "server_tps" -> formatTps(platform.tps(), cfg.tpsFormat());
            case "server_tps_5m" -> formatTps(platform.tps5m(), cfg.tpsFormat());
            case "server_tps_15m" -> formatTps(platform.tps15m(), cfg.tpsFormat());
            case "server_mspt" -> {
                double mspt = platform.mspt();
                if (Double.isFinite(mspt) && mspt >= 0.0) {
                    yield String.format(Locale.US, cfg.msptFormat(), mspt);
                }
                if (!cfg.msptUnavailable().isEmpty()) yield cfg.msptUnavailable();
                Messages messages = messagesProvider != null ? messagesProvider.get() : null;
                String loc = messages != null ? messages.rawOrNull(context.locale(), "placeholder.unavailable") : null;
                yield loc != null ? loc : "N/A";
            }
            case "server_ram_used" -> {
                Runtime rt = Runtime.getRuntime();
                long usedMb = Math.max(0L, rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L);
                yield String.valueOf(usedMb);
            }
            case "server_ram_max" -> {
                long maxMb = Math.max(0L, Runtime.getRuntime().maxMemory()) / (1024L * 1024L);
                yield String.valueOf(maxMb);
            }
            case "server_ram_percent" -> {
                Runtime rt = Runtime.getRuntime();
                long used = Math.max(0L, rt.totalMemory() - rt.freeMemory());
                long max = Math.max(1L, rt.maxMemory());
                double pct = Math.min(100.0, (used * 100.0) / max);
                yield String.format(Locale.US, cfg.ramPercentFormat(), pct);
            }
            case "server_uptime" -> {
                long secs = Math.max(0L, platform.uptimeMillis()) / 1000L;
                Messages messages = messagesProvider != null ? messagesProvider.get() : null;
                yield TimeFormatter.formatDurationSeconds(secs, messages, context.locale());
            }
            case "server_status" -> {
                if (!cfg.statusOnline().isEmpty()) yield cfg.statusOnline();
                Messages messages = messagesProvider != null ? messagesProvider.get() : null;
                String loc = messages != null ? messages.rawOrNull(context.locale(), "placeholder.status.online") : null;
                yield loc != null ? loc : "Online";
            }
            default -> null;
        };
    }

    private static String formatTps(double tps, String tpsFormat) {
        double safe = Double.isFinite(tps) ? Math.max(0.0, tps) : 0.0;
        return String.format(Locale.US, tpsFormat, safe);
    }
}
