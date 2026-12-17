package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.integration.FlectonePulseBridge;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.lang.TimeFormatter;
import org.misqzy.flectoneplaceholdercontrol.common.module.BooleanLabels;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;

import java.util.Set;

/**
 * FlectonePulse moderation placeholders (mutes, bans, warns) not exposed by
 * FlectonePulse's built-in PlaceholderAPI expansion.
 */
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public final class FpModerationPlaceholderModule implements PlaceholderModule {

    private static final Set<String> KEYS = Set.of(
            "fp_is_muted",
            "fp_mute_reason",
            "fp_mute_remaining",
            "fp_mute_moderator",
            "fp_is_banned",
            "fp_ban_reason",
            "fp_ban_remaining",
            "fp_ban_moderator",
            "fp_warns_count",
            "fp_last_warn_reason"
    );

    private record Config(String permanentLabelOverride, String noneLabel) {}

    private final FlectonePulseBridge bridge;
    private final Provider<Messages> messagesProvider;

    private volatile Config config = new Config("", "");

    @Override public String id() { return "fp_moderation"; }
    @Override public String descriptionKey() { return "module.description.fp_moderation"; }
    @Override public Set<String> requiredIntegrations() { return Set.of("flectonepulse"); }
    @Override public Set<String> exactKeys() { return KEYS; }

    @Override
    public CacheScope cacheScope(String key, boolean relational) {
        if ("fp_mute_remaining".equals(key) || "fp_ban_remaining".equals(key)) {
            return CacheScope.PER_PLAYER_LOCALE;
        }
        return CacheScope.PER_PLAYER;
    }

    @Override
    public void configure(ConfigView cfg) {
        this.config = new Config(
                cfg.getString("permanent-label", ""),
                cfg.getString("none-label", "")
        );
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        if (context.playerUuid() == null) return null;
        Config cfg = this.config;

        return switch (key) {
            case "fp_is_muted" -> {
                FlectonePulseBridge.ModerationEntry mute = bridge.activeMute(context.playerUuid());
                yield BooleanLabels.format(mute != null && mute.active());
            }
            case "fp_mute_reason" -> reasonOrNone(bridge.activeMute(context.playerUuid()), cfg.noneLabel());
            case "fp_mute_remaining" -> formatRemaining(bridge.activeMute(context.playerUuid()), context.locale(), cfg);
            case "fp_mute_moderator" -> moderatorOrNone(bridge.activeMute(context.playerUuid()), cfg.noneLabel());
            case "fp_is_banned" -> {
                FlectonePulseBridge.ModerationEntry ban = bridge.activeBan(context.playerUuid());
                yield BooleanLabels.format(ban != null && ban.active());
            }
            case "fp_ban_reason" -> reasonOrNone(bridge.activeBan(context.playerUuid()), cfg.noneLabel());
            case "fp_ban_remaining" -> formatRemaining(bridge.activeBan(context.playerUuid()), context.locale(), cfg);
            case "fp_ban_moderator" -> moderatorOrNone(bridge.activeBan(context.playerUuid()), cfg.noneLabel());
            case "fp_warns_count" -> String.valueOf(bridge.activeWarnCount(context.playerUuid()));
            case "fp_last_warn_reason" -> {
                String reason = bridge.lastWarnReason(context.playerUuid());
                yield reason != null && !reason.isEmpty() ? reason : cfg.noneLabel();
            }
            default -> null;
        };
    }

    private static String reasonOrNone(FlectonePulseBridge.ModerationEntry entry, String noneLabel) {
        return entry != null && entry.active() && entry.reason() != null && !entry.reason().isEmpty()
                ? entry.reason() : noneLabel;
    }

    private static String moderatorOrNone(FlectonePulseBridge.ModerationEntry entry, String noneLabel) {
        return entry != null && entry.active() && entry.moderatorName() != null && !entry.moderatorName().isEmpty()
                ? entry.moderatorName() : noneLabel;
    }

    private String formatRemaining(FlectonePulseBridge.ModerationEntry entry, String locale, Config cfg) {
        if (entry == null || !entry.active()) return cfg.noneLabel();
        if (entry.permanent()) {
            if (!cfg.permanentLabelOverride().isBlank()) return cfg.permanentLabelOverride();
            return messagesProvider.get().raw(locale, "placeholder.permanent");
        }
        long remainingMs = Math.max(0L, entry.remainingMillis());
        long remainingSeconds = remainingMs == 0L ? 0L : (remainingMs + 999L) / 1000L;
        return TimeFormatter.formatDurationSeconds(remainingSeconds, messagesProvider.get(), locale);
    }
}
