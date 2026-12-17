package org.misqzy.flectoneplaceholdercontrol.common.integration;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Platform-agnostic bridge to FlectonePulse's runtime state (bound by the
 * platform module).
 */
public interface FlectonePulseBridge {

    enum ColorScope {
        DEFAULT,
        SEE,
        OUT,
        MERGED
    }

    record ModerationEntry(boolean active, boolean permanent, long remainingMillis, String reason, String moderatorName) {
        public static final ModerationEntry NONE = new ModerationEntry(false, false, 0L, "", "");
    }

    record PlaytimeEntry(long firstMillis, long lastMillis, long totalMillis, int sessions) {
        public static final PlaytimeEntry EMPTY = new PlaytimeEntry(0L, 0L, 0L, 0);
    }

    FlectonePulseBridge NO_OP = new FlectonePulseBridge() {
        @Override public boolean isReady() { return false; }
        @Override public String serverId() { return ""; }
        @Override public Map<Integer, String> defaultColors() { return Map.of(); }
    };

    boolean isReady();

    String serverId();

    Map<Integer, String> defaultColors();

    default Map<Integer, String> playerColors(UUID playerUuid, ColorScope scope) { return defaultColors(); }

    default boolean isVanished(UUID playerUuid) { return false; }

    default boolean isIgnored(UUID viewerUuid, UUID targetUuid) { return false; }

    default boolean canSeeVanished(UUID viewerUuid, UUID targetUuid) { return true; }

    // Moderation
    default ModerationEntry activeMute(UUID playerUuid) { return ModerationEntry.NONE; }

    default ModerationEntry activeBan(UUID playerUuid) { return ModerationEntry.NONE; }

    default int activeWarnCount(UUID playerUuid) { return 0; }

    default String lastWarnReason(UUID playerUuid) { return ""; }

    // Social
    default int mailCount(UUID playerUuid) { return 0; }

    default int ignoreCount(UUID playerUuid) { return 0; }

    default String nickname(UUID playerUuid) { return ""; }

    default String chatName(UUID playerUuid) { return "default"; }

    default String fpLocale(UUID playerUuid) { return ""; }

    default boolean isAfk(UUID playerUuid) { return false; }

    default boolean isStream(UUID playerUuid) { return false; }

    // Playtime
    default PlaytimeEntry playtime(UUID playerUuid) { return PlaytimeEntry.EMPTY; }

    default Optional<Long> topOnlineMillis(int positionOneBased) { return Optional.empty(); }

    default Optional<String> topOnlineName(int positionOneBased) { return Optional.empty(); }

    // Status & modules
    default boolean isMaintenance() { return false; }

    default boolean isFpModuleEnabled(String moduleName) { return false; }

    default int visibleOnlineCount() { return 0; }
}
