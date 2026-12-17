package org.misqzy.flectoneplaceholdercontrol.common.platform;

import java.util.UUID;

/** Platform-agnostic lookup of currently online players. */
public interface PlayerLookup {

    PlatformPlayer findOnline(UUID uuid);

    PlatformPlayer findOnlineByName(String name);

    /** Best-effort player name lookup for online or cached offline players (may return {@code null}). */
    default String resolveName(UUID uuid) {
        if (uuid == null) return null;
        PlatformPlayer online = findOnline(uuid);
        return online != null ? online.name() : null;
    }
}
