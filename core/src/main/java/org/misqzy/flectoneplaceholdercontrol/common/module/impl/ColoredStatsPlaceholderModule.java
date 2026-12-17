package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;

import java.util.Locale;
import java.util.Set;

/**
 * Threshold-colored status placeholders for scoreboards, tablists, and chat:
 * {@code color_ping}, {@code color_tps}, {@code color_health}, {@code color_food}.
 */
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public final class ColoredStatsPlaceholderModule implements PlaceholderModule {

    private static final Set<String> KEYS = Set.of(
            "color_ping",
            "color_tps",
            "color_health",
            "color_food"
    );

    private record Config(
            String goodColor,
            String mediumColor,
            String badColor,
            String resetTag,
            String decimalFormat,
            int pingGoodMax,
            int pingMediumMax,
            double tpsGoodMin,
            double tpsMediumMin,
            double healthGoodRatio,
            double healthMediumRatio,
            int foodGoodMin,
            int foodMediumMin
    ) {}

    private final Platform platform;

    private volatile Config config = new Config(
            "<green>", "<yellow>", "<red>", "", "%.1f",
            60, 150,
            19.0, 16.0,
            0.6, 0.3,
            14, 7
    );

    @Override public String id() { return "colored_stats"; }
    @Override public String descriptionKey() { return "module.description.colored_stats"; }
    @Override public Set<String> exactKeys() { return KEYS; }

    @Override
    public CacheScope cacheScope(String key, boolean relational) {
        return "color_tps".equals(key) ? CacheScope.GLOBAL : CacheScope.PER_PLAYER;
    }

    @Override
    public void configure(ConfigView cfg) {
        int pingGood = cfg.getInt("thresholds.ping.good-max", 60);
        int pingMed = cfg.getInt("thresholds.ping.medium-max", 150);
        if (pingGood > pingMed && platform.logger() != null) {
            platform.logger().warning("modules.colored_stats: thresholds.ping.good-max (" + pingGood
                    + ") > medium-max (" + pingMed + ").");
        }
        double tpsGood = cfg.getDouble("thresholds.tps.good-min", 19.0);
        double tpsMed = cfg.getDouble("thresholds.tps.medium-min", 16.0);
        if (tpsGood < tpsMed && platform.logger() != null) {
            platform.logger().warning("modules.colored_stats: thresholds.tps.good-min (" + tpsGood
                    + ") < medium-min (" + tpsMed + ").");
        }
        double hpGood = cfg.getDouble("thresholds.health.good-ratio", 0.6);
        double hpMed = cfg.getDouble("thresholds.health.medium-ratio", 0.3);
        if (hpGood < hpMed && platform.logger() != null) {
            platform.logger().warning("modules.colored_stats: thresholds.health.good-ratio (" + hpGood
                    + ") < medium-ratio (" + hpMed + ").");
        }
        int foodGood = cfg.getInt("thresholds.food.good-min", 14);
        int foodMed = cfg.getInt("thresholds.food.medium-min", 7);
        if (foodGood < foodMed && platform.logger() != null) {
            platform.logger().warning("modules.colored_stats: thresholds.food.good-min (" + foodGood
                    + ") < medium-min (" + foodMed + ").");
        }
        String fmt = cfg.getString("decimal-format", "%.1f");
        try {
            String.format(Locale.US, fmt, 20.0);
        } catch (IllegalArgumentException e) {
            fmt = "%.1f";
        }
        this.config = new Config(
                cfg.getString("colors.good", "<green>"),
                cfg.getString("colors.medium", "<yellow>"),
                cfg.getString("colors.bad", "<red>"),
                cfg.getString("reset-tag", ""),
                fmt,
                pingGood,
                pingMed,
                tpsGood,
                tpsMed,
                hpGood,
                hpMed,
                foodGood,
                foodMed
        );
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        Config cfg = this.config;
        if ("color_tps".equals(key)) {
            double rawTps = platform.tps();
            double tps = Double.isFinite(rawTps) ? Math.max(0.0, rawTps) : 0.0;
            String color = tps >= cfg.tpsGoodMin() ? cfg.goodColor()
                    : (tps >= cfg.tpsMediumMin() ? cfg.mediumColor() : cfg.badColor());
            return color + String.format(Locale.US, cfg.decimalFormat(), tps) + cfg.resetTag();
        }

        if (context.player() == null) return "";

        return switch (key) {
            case "color_ping" -> {
                int ping = Math.max(0, context.player().ping());
                String color = ping <= cfg.pingGoodMax() ? cfg.goodColor()
                        : (ping <= cfg.pingMediumMax() ? cfg.mediumColor() : cfg.badColor());
                yield color + ping + cfg.resetTag();
            }
            case "color_health" -> {
                double rawHp = context.player().health();
                double hp = Double.isFinite(rawHp) ? Math.max(0.0, rawHp) : 0.0;
                double rawMax = context.player().maxHealth();
                double max = Double.isFinite(rawMax) && rawMax > 0.0 ? rawMax : 1.0;
                double ratio = hp / max;
                String color = ratio >= cfg.healthGoodRatio() ? cfg.goodColor()
                        : (ratio >= cfg.healthMediumRatio() ? cfg.mediumColor() : cfg.badColor());
                yield color + String.format(Locale.US, cfg.decimalFormat(), hp) + cfg.resetTag();
            }
            case "color_food" -> {
                int food = Math.max(0, context.player().foodLevel());
                String color = food >= cfg.foodGoodMin() ? cfg.goodColor()
                        : (food >= cfg.foodMediumMin() ? cfg.mediumColor() : cfg.badColor());
                yield color + food + cfg.resetTag();
            }
            default -> null;
        };
    }
}
