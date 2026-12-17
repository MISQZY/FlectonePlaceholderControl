package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.integration.FlectonePulseBridge;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.lang.TimeFormatter;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Raw and formatted FlectonePulse playtime placeholders:
 * {@code fp_playtime_seconds}, {@code fp_playtime_hours},
 * {@code fp_playtime_formatted}, {@code fp_playtime_sessions},
 * {@code fp_first_join}, {@code fp_last_join}, and {@code fp_toponline_time_<position>}.
 */
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public final class FpPlaytimePlaceholderModule implements PlaceholderModule {

    private static final String TOP_TIME_PREFIX = "fp_toponline_time_";
    private static final String TOP_NAME_PREFIX = "fp_toponline_name_";

    private static final Set<String> EXACT_KEYS = Set.of(
            "fp_playtime_seconds",
            "fp_playtime_hours",
            "fp_playtime_formatted",
            "fp_playtime_sessions",
            "fp_first_join",
            "fp_last_join"
    );

    private static final Set<String> PREFIXES = Set.of(TOP_TIME_PREFIX, TOP_NAME_PREFIX);

    private static final Set<String> DOCUMENTED = Set.of(
            "fp_playtime_seconds",
            "fp_playtime_hours",
            "fp_playtime_formatted",
            "fp_playtime_sessions",
            "fp_first_join",
            "fp_last_join",
            "fp_toponline_time_<position>",
            "fp_toponline_name_<position>"
    );

    private record Config(DateTimeFormatter dateFormatter, ZoneId zoneId, int maxTopPosition) {}

    private final FlectonePulseBridge bridge;
    private final Provider<Messages> messagesProvider;
    private final Platform platform;

    private volatile Config config = new Config(
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT),
            ZoneId.systemDefault(),
            100
    );

    @Override public String id() { return "fp_playtime"; }
    @Override public String descriptionKey() { return "module.description.fp_playtime"; }
    @Override public Set<String> requiredIntegrations() { return Set.of("flectonepulse"); }
    @Override public Set<String> exactKeys() { return EXACT_KEYS; }
    @Override public Set<String> keyPrefixes() { return PREFIXES; }
    @Override public Set<String> documentedPlaceholders() { return DOCUMENTED; }

    @Override
    public CacheScope cacheScope(String key, boolean relational) {
        if (key != null && key.startsWith(TOP_NAME_PREFIX)) return CacheScope.GLOBAL;
        if (key != null && key.startsWith(TOP_TIME_PREFIX)) return CacheScope.PER_LOCALE;
        if ("fp_playtime_formatted".equals(key)) return CacheScope.PER_PLAYER_LOCALE;
        return CacheScope.PER_PLAYER;
    }

    @Override
    public boolean handles(String key, boolean relational) {
        if (relational || key == null) return false;
        if (EXACT_KEYS.contains(key)) return true;
        if (key.startsWith(TOP_TIME_PREFIX)) {
            int pos = parseTopPosition(key.substring(TOP_TIME_PREFIX.length()), config.maxTopPosition());
            return pos > 0;
        }
        if (key.startsWith(TOP_NAME_PREFIX)) {
            int pos = parseTopPosition(key.substring(TOP_NAME_PREFIX.length()), config.maxTopPosition());
            return pos > 0;
        }
        return false;
    }

    @Override
    public void configure(ConfigView cfg) {
        String pattern = cfg.getString("date-format", "yyyy-MM-dd HH:mm");
        DateTimeFormatter df;
        try {
            df = DateTimeFormatter.ofPattern(pattern, Locale.ROOT);
        } catch (IllegalArgumentException e) {
            if (platform != null && platform.logger() != null) {
                platform.logger().warning("Invalid modules.fp_playtime.date-format '" + pattern + "'; using default.");
            }
            df = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT);
        }
        String tz = cfg.getString("timezone", "").trim();
        ZoneId zone = ZoneId.systemDefault();
        if (!tz.isEmpty()) {
            try {
                zone = ZoneId.of(tz);
            } catch (RuntimeException e) {
                if (platform != null && platform.logger() != null) {
                    platform.logger().warning("Invalid modules.fp_playtime.timezone '" + tz + "'; using system default.");
                }
            }
        }
        int maxTop = Math.max(1, Math.min(1000, cfg.getInt("max-top-position", 100)));
        this.config = new Config(df, zone, maxTop);
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        Config cfg = this.config;
        if (key.startsWith(TOP_TIME_PREFIX)) {
            int pos = parseTopPosition(key.substring(TOP_TIME_PREFIX.length()), cfg.maxTopPosition());
            if (pos <= 0) return null;
            Optional<Long> millis = bridge.topOnlineMillis(pos);
            return millis.map(ms -> TimeFormatter.formatDurationSeconds(Math.max(0L, ms) / 1000L, messagesProvider.get(), context.locale()))
                    .orElse("");
        }
        if (key.startsWith(TOP_NAME_PREFIX)) {
            int pos = parseTopPosition(key.substring(TOP_NAME_PREFIX.length()), cfg.maxTopPosition());
            if (pos <= 0) return null;
            return bridge.topOnlineName(pos).orElse("");
        }

        if (context.playerUuid() == null) return null;
        FlectonePulseBridge.PlaytimeEntry pt = bridge.playtime(context.playerUuid());
        if (pt == null) return null;
        long totalMs = Math.max(0L, pt.totalMillis());

        return switch (key) {
            case "fp_playtime_seconds" -> String.valueOf(totalMs / 1000L);
            case "fp_playtime_hours" -> String.format(Locale.US, "%.1f", totalMs / 3_600_000.0);
            case "fp_playtime_formatted" -> TimeFormatter.formatDurationSeconds(totalMs / 1000L, messagesProvider.get(), context.locale());
            case "fp_playtime_sessions" -> String.valueOf(Math.max(0, pt.sessions()));
            case "fp_first_join" -> pt.firstMillis() > 0L
                    ? cfg.dateFormatter().format(Instant.ofEpochMilli(pt.firstMillis()).atZone(cfg.zoneId()))
                    : "";
            case "fp_last_join" -> pt.lastMillis() > 0L
                    ? cfg.dateFormatter().format(Instant.ofEpochMilli(pt.lastMillis()).atZone(cfg.zoneId()))
                    : "";
            default -> null;
        };
    }

    private static int parseTopPosition(String raw, int maxPosition) {
        if (raw == null || raw.isEmpty() || raw.length() > 4 || raw.charAt(0) == '0') return -1;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < '0' || c > '9') return -1;
        }
        int pos = Integer.parseInt(raw);
        return (pos >= 1 && pos <= maxPosition) ? pos : -1;
    }
}
