package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.module.BooleanLabels;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlatformPlayer;

import java.util.Locale;
import java.util.Set;

/**
 * In-game player telemetry placeholders: health, max health, food, XP level,
 * ping, coordinates, biome, localized 8-point compass direction, and main-hand item.
 */
@Singleton
public final class PlayerStatsPlaceholderModule implements PlaceholderModule {

    private static final String[] COMPASS_KEYS = {"s", "sw", "w", "nw", "n", "ne", "e", "se"};
    private static final String[] COMPASS_DEFAULT = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};

    private static final Set<String> KEYS = Set.of(
            "stat_health",
            "stat_max_health",
            "stat_food",
            "stat_xp_level",
            "stat_ping",
            "stat_x",
            "stat_y",
            "stat_z",
            "stat_biome",
            "stat_direction",
            "stat_hand"
    );

    private static final Set<String> RELATIONAL_KEYS = Set.of(
            "distance",
            "same_world"
    );

    private record Config(
            String numberFormat,
            String differentWorldValue,
            String emptyHandLabel,
            String trueLabel,
            String falseLabel
    ) {}

    private final Provider<Messages> messagesProvider;
    private volatile Config config = new Config("%.1f", "-1", "AIR", "", "");

    public PlayerStatsPlaceholderModule() {
        this(null);
    }

    @Inject
    public PlayerStatsPlaceholderModule(Provider<Messages> messagesProvider) {
        this.messagesProvider = messagesProvider;
    }

    @Override public String id() { return "player_stats"; }
    @Override public String descriptionKey() { return "module.description.player_stats"; }
    @Override public Set<String> exactKeys() { return KEYS; }
    @Override public Set<String> relationalKeys() { return RELATIONAL_KEYS; }

    @Override
    public CacheScope cacheScope(String key, boolean relational) {
        if (relational) return CacheScope.RELATIONAL;
        return "stat_direction".equals(key) ? CacheScope.PER_PLAYER_LOCALE : CacheScope.PER_PLAYER;
    }

    @Override
    public void configure(ConfigView cfg) {
        String fmt = cfg.getString("number-format", "%.1f");
        try {
            String.format(Locale.US, fmt, 10.0);
        } catch (IllegalArgumentException e) {
            fmt = "%.1f";
        }
        this.config = new Config(
                fmt,
                cfg.getString("different-world-value", "-1"),
                cfg.getString("empty-hand-label", "AIR"),
                cfg.getString("true-label", ""),
                cfg.getString("false-label", "")
        );
    }

    @Override
    public String resolveRelational(String key, PlaceholderContext context) {
        PlatformPlayer target = context.player();
        PlatformPlayer viewer = context.viewer();
        if (target == null || viewer == null) return "";

        Config cfg = this.config;
        String tw = target.worldName();
        String vw = viewer.worldName();
        boolean sameWorld = tw != null && !tw.isEmpty() && tw.equalsIgnoreCase(vw);

        return switch (key) {
            case "same_world" -> BooleanLabels.format(sameWorld, cfg.trueLabel(), cfg.falseLabel());
            case "distance" -> {
                if (!sameWorld) yield cfg.differentWorldValue();
                double dx = target.x() - viewer.x();
                double dy = target.y() - viewer.y();
                double dz = target.z() - viewer.z();
                double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
                yield String.format(Locale.US, cfg.numberFormat(), Double.isFinite(dist) ? dist : 0.0);
            }
            default -> null;
        };
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        PlatformPlayer p = context.player();
        if (p == null) return "";

        Config cfg = this.config;
        return switch (key) {
            case "stat_health" -> {
                double hp = p.health();
                yield String.format(Locale.US, cfg.numberFormat(), Double.isFinite(hp) ? Math.max(0.0, hp) : 0.0);
            }
            case "stat_max_health" -> {
                double max = p.maxHealth();
                yield String.format(Locale.US, cfg.numberFormat(), Double.isFinite(max) ? Math.max(0.0, max) : 0.0);
            }
            case "stat_food" -> String.valueOf(p.foodLevel());
            case "stat_xp_level" -> String.valueOf(p.xpLevel());
            case "stat_ping" -> String.valueOf(Math.max(0, p.ping()));
            case "stat_x" -> String.valueOf(p.blockX());
            case "stat_y" -> String.valueOf(p.blockY());
            case "stat_z" -> String.valueOf(p.blockZ());
            case "stat_biome" -> {
                String biome = p.biome();
                yield biome != null ? biome : "";
            }
            case "stat_direction" -> localizedCompass(p.yaw(), context.locale());
            case "stat_hand" -> {
                String hand = p.itemInHand();
                if (hand == null || hand.isEmpty() || "AIR".equalsIgnoreCase(hand)) {
                    yield cfg.emptyHandLabel();
                }
                yield hand;
            }
            default -> null;
        };
    }

    private String localizedCompass(float yaw, String locale) {
        int idx = compassIndex(yaw);
        Messages messages = messagesProvider != null ? messagesProvider.get() : null;
        if (messages != null) {
            String localized = messages.rawOrNull(locale, "placeholder.compass." + COMPASS_KEYS[idx]);
            if (localized != null && !localized.isEmpty()) return localized;
        }
        return COMPASS_DEFAULT[idx];
    }

    static String compassDirection(float yaw) {
        return COMPASS_DEFAULT[compassIndex(yaw)];
    }

    private static int compassIndex(float yaw) {
        float normalized = ((yaw % 360.0f) + 360.0f) % 360.0f;
        return Math.round(normalized / 45.0f) % 8;
    }
}
