package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.module.BooleanLabels;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;

import java.util.Set;

/**
 * Exposes configurable, localized player-context placeholders
 * ({@code player_status}, {@code player_locale}, {@code player_online},
 * {@code player_world}, {@code player_gamemode}).
 */
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public final class PlayerPlaceholderModule implements PlaceholderModule {

    private static final Set<String> KEYS = Set.of(
            "player_name",
            "player_display_name",
            "player_status",
            "player_locale",
            "player_online",
            "player_world",
            "player_gamemode"
    );

    private record Config(String onlineOverride, String offlineOverride) {}

    private final Provider<Messages> messagesProvider;

    private volatile Config config = new Config(null, null);

    @Override
    public String id() {
        return "player";
    }

    @Override
    public String descriptionKey() {
        return "module.description.player";
    }

    @Override
    public Set<String> exactKeys() {
        return KEYS;
    }

    @Override
    public CacheScope cacheScope(String key, boolean relational) {
        return "player_status".equals(key) ? CacheScope.PER_PLAYER_LOCALE : CacheScope.PER_PLAYER;
    }

    @Override
    public void configure(ConfigView cfg) {
        this.config = new Config(
                blankToNull(cfg.getString("formats.online", "")),
                blankToNull(cfg.getString("formats.offline", ""))
        );
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        Config cfg = this.config;
        Messages messages = messagesProvider.get();
        String locale = context.locale();
        return switch (key) {
            case "player_name" -> context.playerName() != null ? context.playerName() : "";
            case "player_display_name" -> {
                if (context.player() != null && context.player().displayName() != null) {
                    yield context.player().displayName();
                }
                yield context.playerName() != null ? context.playerName() : "";
            }
            case "player_online" -> BooleanLabels.format(context.online());
            case "player_status" -> context.online()
                    ? (cfg.onlineOverride() != null ? cfg.onlineOverride() : messages.raw(locale, "placeholder.status.online"))
                    : (cfg.offlineOverride() != null ? cfg.offlineOverride() : messages.raw(locale, "placeholder.status.offline"));
            case "player_locale" -> {
                if (context.player() != null && context.player().locale() != null && !context.player().locale().isBlank()) {
                    yield context.player().locale();
                }
                yield locale != null && !locale.isBlank() ? locale : messages.defaultLocale();
            }
            case "player_world" -> {
                String world = context.player() != null ? context.player().worldName() : null;
                yield world != null ? world : "";
            }
            case "player_gamemode" -> {
                String gm = context.player() != null ? context.player().gameMode() : null;
                yield gm != null ? gm : "";
            }
            default -> null;
        };
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
