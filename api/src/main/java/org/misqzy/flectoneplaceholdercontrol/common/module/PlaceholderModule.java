package org.misqzy.flectoneplaceholdercontrol.common.module;

import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;

import java.util.Set;
import java.util.UUID;

/**
 * Discrete, toggleable placeholder module — inspired by FlectonePulse's
 * {@code ModuleSimple}.
 */
public interface PlaceholderModule {

    /** Unique lowercase identifier matching {@code modules.<id>} in {@code placeholders.yml}. */
    String id();

    /** Localization key describing this module (shown in {@code /fpc modules}). */
    String descriptionKey();

    /** Default enabled state when {@code modules.<id>.enabled} is omitted. */
    default boolean defaultEnabled() {
        return true;
    }

    /**
     * Integration IDs (from {@code integrations.yml}, e.g. {@code "flectonepulse"},
     * {@code "luckperms"}, {@code "vault"}, {@code "miniplaceholders"}) that must be
     * active for this module to run.
     */
    default Set<String> requiredIntegrations() {
        return Set.of();
    }

    /** Exact standard placeholder keys handled by this module (lowercase). */
    default Set<String> exactKeys() {
        return Set.of();
    }

    /** Dynamic standard placeholder key prefixes handled by this module (lowercase). */
    default Set<String> keyPrefixes() {
        return Set.of();
    }

    /** Exact relational placeholder keys ({@code %rel_<id>_<key>%}) handled by this module (lowercase). */
    default Set<String> relationalKeys() {
        return Set.of();
    }

    /** Dynamic relational placeholder key prefixes handled by this module (lowercase). */
    default Set<String> relationalPrefixes() {
        return Set.of();
    }

    /** Human-readable standard placeholder patterns exposed in {@code /papi info} and {@code /fpc modules}. */
    default Set<String> documentedPlaceholders() {
        return exactKeys();
    }

    /** Re-reads module-specific settings from {@code modules.<id>} on bootstrap and reload. */
    default void configure(ConfigView config) {
    }

    /** Called when transitioning from disabled -> enabled. */
    default void onEnable() {
    }

    /** Called when transitioning from enabled -> disabled or on plugin shutdown. */
    default void onDisable() {
    }

    /** Called when placeholder caches are cleared globally or for this module. */
    default void onCacheClear() {
    }

    /** Called when cached data for a specific player is invalidated (quit or admin command). */
    default void onInvalidatePlayer(UUID playerUuid) {
    }

    /** Caching scope controlling which context dimensions form the cache key. */
    enum CacheScope {
        /** Shared across all players and locales (e.g. {@code server_tps}). */
        GLOBAL,
        /** Shared per locale across all players (e.g. localized server countdowns). */
        PER_LOCALE,
        /** Scoped per player UUID, independent of locale. */
        PER_PLAYER,
        /** Scoped per player UUID and locale (default for standard placeholders). */
        PER_PLAYER_LOCALE,
        /** Scoped per (player UUID, viewer UUID, locale) (default for relational placeholders). */
        RELATIONAL
    }

    /**
     * Declares the cache key scope for {@code key}. Modules returning server-wide
     * values can return {@link CacheScope#GLOBAL} or {@link CacheScope#PER_LOCALE}
     * to avoid duplicating identical entries for every online player.
     */
    default CacheScope cacheScope(String key, boolean relational) {
        return relational ? CacheScope.RELATIONAL : CacheScope.PER_PLAYER_LOCALE;
    }

    /**
     * Fast ownership check used for prefix modules before enforcing per-module
     * permissions so unrecognized keys under a shared prefix fall through cleanly
     * instead of returning {@code no-permission-value}.
     */
    default boolean handles(String key, boolean relational) {
        return true;
    }

    /**
     * Resolves standard placeholder {@code key} (already normalized to lowercase).
     * Return {@code null} if this module does not handle {@code key}.
     */
    String resolve(String key, PlaceholderContext context);

    /**
     * Resolves relational placeholder {@code key} ({@code %rel_<id>_<key>%}, lowercase).
     * Return {@code null} if this module does not handle {@code key}.
     */
    default String resolveRelational(String key, PlaceholderContext context) {
        return null;
    }
}
