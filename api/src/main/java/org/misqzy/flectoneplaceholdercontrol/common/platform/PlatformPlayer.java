package org.misqzy.flectoneplaceholdercontrol.common.platform;

import java.util.UUID;

/** Platform-agnostic view of an online player. */
public interface PlatformPlayer {

    UUID uuid();

    String name();

    /** Player display name (plain text), defaulting to {@link #name()}. */
    default String displayName() { return name(); }

    /** Raw client locale (e.g. {@code "ru_ru"}), or {@code null} if unavailable. */
    String locale();

    boolean isOnline();

    boolean hasPermission(String permission);

    default String worldName() { return ""; }

    default String gameMode() { return ""; }

    default double health() { return 20.0; }

    default double maxHealth() { return 20.0; }

    default int foodLevel() { return 20; }

    default int xpLevel() { return 0; }

    default int ping() { return 0; }

    default int blockX() { return 0; }

    default int blockY() { return 0; }

    default int blockZ() { return 0; }

    default double x() { return blockX(); }

    default double y() { return blockY(); }

    default double z() { return blockZ(); }

    default float yaw() { return 0.0f; }

    default String biome() { return ""; }

    default String itemInHand() { return "AIR"; }
}
