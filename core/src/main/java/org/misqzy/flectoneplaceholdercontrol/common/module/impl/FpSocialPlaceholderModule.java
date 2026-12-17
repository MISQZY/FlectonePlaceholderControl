package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.integration.FlectonePulseBridge;
import org.misqzy.flectoneplaceholdercontrol.common.module.BooleanLabels;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;

import java.util.Set;

/**
 * FlectonePulse social placeholders: mail inbox count, ignore list count,
 * custom nickname, selected chat, locale, AFK/stream boolean & badges.
 */
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public final class FpSocialPlaceholderModule implements PlaceholderModule {

    private static final Set<String> KEYS = Set.of(
            "fp_mail_count",
            "fp_ignore_count",
            "fp_nickname",
            "fp_chat_name",
            "fp_locale",
            "fp_is_afk",
            "fp_afk_badge",
            "fp_is_stream",
            "fp_stream_badge"
    );

    private record Config(String afkBadge, String streamBadge) {}

    private final FlectonePulseBridge bridge;

    private volatile Config config = new Config("[AFK]", "[LIVE]");

    @Override public String id() { return "fp_social"; }
    @Override public String descriptionKey() { return "module.description.fp_social"; }
    @Override public Set<String> requiredIntegrations() { return Set.of("flectonepulse"); }
    @Override public Set<String> exactKeys() { return KEYS; }
    @Override public CacheScope cacheScope(String key, boolean relational) { return CacheScope.PER_PLAYER; }

    @Override
    public void configure(ConfigView cfg) {
        this.config = new Config(
                cfg.getString("badges.afk", "[AFK]"),
                cfg.getString("badges.stream", "[LIVE]")
        );
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        if (context.playerUuid() == null) return null;
        Config cfg = this.config;

        return switch (key) {
            case "fp_mail_count" -> String.valueOf(bridge.mailCount(context.playerUuid()));
            case "fp_ignore_count" -> String.valueOf(bridge.ignoreCount(context.playerUuid()));
            case "fp_nickname" -> {
                String nick = bridge.nickname(context.playerUuid());
                yield nick != null && !nick.isEmpty() ? nick : (context.playerName() != null ? context.playerName() : "");
            }
            case "fp_chat_name" -> {
                String chat = bridge.chatName(context.playerUuid());
                yield chat != null && !chat.isEmpty() ? chat : "default";
            }
            case "fp_locale" -> {
                String fpLoc = bridge.fpLocale(context.playerUuid());
                yield fpLoc != null ? fpLoc : "";
            }
            case "fp_is_afk" -> BooleanLabels.format(bridge.isAfk(context.playerUuid()));
            case "fp_afk_badge" -> bridge.isAfk(context.playerUuid()) ? cfg.afkBadge() : "";
            case "fp_is_stream" -> BooleanLabels.format(bridge.isStream(context.playerUuid()));
            case "fp_stream_badge" -> bridge.isStream(context.playerUuid()) ? cfg.streamBadge() : "";
            default -> null;
        };
    }
}
