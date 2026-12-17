package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.common.integration.MiniPlaceholdersBridge;
import org.misqzy.flectoneplaceholdercontrol.common.module.BooleanLabels;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;

import java.util.Set;

/**
 * MiniPlaceholders bridge module ({@code mp_ready}, {@code mp_<tag>}).
 * Automatically gated on {@code integrations.miniplaceholders.enabled} in {@code integrations.yml}.
 */
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public final class MiniPlaceholdersPlaceholderModule implements PlaceholderModule {

    private static final String PREFIX = "mp_";

    private final MiniPlaceholdersBridge bridge;

    @Override
    public String id() {
        return "miniplaceholders";
    }

    @Override
    public String descriptionKey() {
        return "module.description.miniplaceholders";
    }

    @Override
    public Set<String> requiredIntegrations() {
        return Set.of("miniplaceholders");
    }

    @Override
    public Set<String> exactKeys() {
        return Set.of("mp_ready");
    }

    @Override
    public Set<String> keyPrefixes() {
        return Set.of(PREFIX);
    }

    @Override
    public Set<String> documentedPlaceholders() {
        return Set.of("mp_ready", "mp_<tag>");
    }

    @Override
    public CacheScope cacheScope(String key, boolean relational) {
        return "mp_ready".equals(key) ? CacheScope.GLOBAL : CacheScope.PER_PLAYER;
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        if ("mp_ready".equals(key)) {
            return BooleanLabels.format(bridge.isAvailable());
        }
        if (key.startsWith(PREFIX)) {
            String source = (context.rawParams() != null && context.rawParams().equalsIgnoreCase(key))
                    ? context.rawParams()
                    : key;
            String tag = source.substring(PREFIX.length());
            if (tag.isEmpty() || !bridge.isAvailable()) return null;
            return bridge.resolve(context.playerUuid(), tag);
        }
        return null;
    }
}
