package org.misqzy.flectoneplaceholdercontrol.common.module;

import org.misqzy.flectoneplaceholdercontrol.common.platform.PlatformPlayer;

import java.util.UUID;

/**
 * Platform-agnostic invocation context passed to {@link PlaceholderModule#resolve}
 * and {@link PlaceholderModule#resolveRelational}.
 */
public record PlaceholderContext(
        PlatformPlayer player,
        UUID playerUuid,
        String playerName,
        boolean online,
        String locale,
        String rawParams,
        PlatformPlayer viewer,
        UUID viewerUuid
) {
    public PlaceholderContext(PlatformPlayer player, UUID playerUuid, String playerName,
                              boolean online, String locale, String rawParams) {
        this(player, playerUuid, playerName, online, locale, rawParams, null, null);
    }

    public boolean isRelational() {
        return viewer != null || viewerUuid != null;
    }

    public static PlaceholderContext ofOnline(PlatformPlayer player, String locale, String rawParams) {
        if (player == null) {
            return anonymous(locale, rawParams);
        }
        return new PlaceholderContext(player, player.uuid(), player.name(), player.isOnline(), locale, rawParams, null, null);
    }

    public static PlaceholderContext ofOffline(UUID uuid, String name, String locale, String rawParams) {
        return new PlaceholderContext(null, uuid, name, false, locale, rawParams, null, null);
    }

    public static PlaceholderContext ofRelational(PlatformPlayer target, PlatformPlayer viewer, String locale, String rawParams) {
        return new PlaceholderContext(
                target,
                target != null ? target.uuid() : null,
                target != null ? target.name() : null,
                target != null && target.isOnline(),
                locale,
                rawParams,
                viewer,
                viewer != null ? viewer.uuid() : null
        );
    }

    public static PlaceholderContext anonymous(String locale, String rawParams) {
        return new PlaceholderContext(null, null, null, false, locale, rawParams, null, null);
    }
}
