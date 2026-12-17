package org.misqzy.flectoneplaceholdercontrol.common.integration;

import java.util.UUID;

/** Platform-agnostic read bridge for the optional MiniPlaceholders integration. */
public interface MiniPlaceholdersBridge {

    MiniPlaceholdersBridge NO_OP = new MiniPlaceholdersBridge() {
        @Override public boolean isAvailable() { return false; }
        @Override public String resolve(UUID playerUuid, String tagName) { return null; }
    };

    boolean isAvailable();

    /** Resolves a MiniPlaceholders tag (e.g. {@code "server_online"}) as plain/MiniMessage text, or {@code null}. */
    String resolve(UUID playerUuid, String tagName);
}
