package org.misqzy.flectoneplaceholdercontrol.common.integration;

import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;

import java.util.UUID;

/**
 * Contract for any optional third-party plugin integration controlled via
 * {@code integrations.yml} (inspired by FlectonePulse's {@code FIntegration}).
 *
 * <p>Implementations must keep third-party classes guarded against
 * {@link LinkageError} when the target plugin is absent or binary-incompatible.</p>
 */
public interface ExternalIntegration {

    /** Lowercase key under {@code integrations.<id>} in {@code integrations.yml}. */
    String id();

    /** Target server plugin name checked via {@code Platform#isPluginEnabled(String)}. */
    String pluginName();

    /** Called when enabled in config and the target plugin is present; returns {@code true} on success. */
    boolean hook(ConfigView config);

    /**
     * Called on reload/resync when this integration is already hooked and remains enabled.
     * Defaults to {@link #unhook()} followed by {@link #hook(ConfigView)}; implementations
     * may override to refresh configuration without dropping live handles or caches.
     */
    default boolean reload(ConfigView config) {
        unhook();
        return hook(config);
    }

    /** Called when disabled via reload or plugin shutdown. */
    void unhook();

    /** Whether this integration is currently hooked and operational. */
    boolean isHooked();

    /** Called when placeholder caches are cleared globally (e.g. {@code /fpc cache clear} or {@code /papi reload}). */
    default void onCacheClear() {
    }

    /** Called when cached data for a specific player is invalidated. */
    default void onInvalidatePlayer(UUID playerUuid) {
    }
}
