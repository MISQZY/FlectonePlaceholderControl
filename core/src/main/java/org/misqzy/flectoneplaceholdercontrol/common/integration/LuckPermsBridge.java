package org.misqzy.flectoneplaceholdercontrol.common.integration;

import java.util.UUID;

/** Platform-agnostic read bridge for the optional LuckPerms integration. */
public interface LuckPermsBridge {

    LuckPermsBridge NO_OP = new LuckPermsBridge() {
        @Override public boolean isAvailable() { return false; }
        @Override public String primaryGroup(UUID uuid) { return ""; }
        @Override public String prefix(UUID uuid) { return ""; }
        @Override public String suffix(UUID uuid) { return ""; }
        @Override public int groupWeight(UUID uuid) { return 0; }
    };

    boolean isAvailable();

    String primaryGroup(UUID uuid);

    String prefix(UUID uuid);

    String suffix(UUID uuid);

    int groupWeight(UUID uuid);

    /** Returns the player's LuckPerms meta value for {@code key}, or {@code ""} if unset. */
    default String metaValue(UUID uuid, String key) {
        return "";
    }

    /** Returns {@code true} if the player inherits or directly belongs to {@code group}. */
    default boolean isInGroup(UUID uuid, String group) {
        return false;
    }

    /** Returns {@code true} if the player has permission {@code node} in LuckPerms. */
    default boolean hasPermission(UUID uuid, String node) {
        return false;
    }

    /** Returns comma-separated list of inherited group names for {@code uuid}. */
    default String groups(UUID uuid) {
        return "";
    }

    /**
     * Returns remaining milliseconds on the player's membership in {@code group}:
     * {@code -1} if permanent, {@code 0} if not in group, or {@code > 0} remaining ms.
     */
    default long groupExpiryMillis(UUID uuid, String group) {
        return 0L;
    }
}
