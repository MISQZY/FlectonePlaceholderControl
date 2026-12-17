package org.misqzy.flectoneplaceholdercontrol.common.config;

import lombok.Getter;
import lombok.experimental.Accessors;

import java.util.Locale;

/**
 * Immutable snapshot of {@code config.yml}. Rebuilt atomically on every reload.
 */
@Getter
@Accessors(fluent = true)
public final class CoreConfig {

    private final String version;
    private final String locale;
    private final boolean localeByPlayer;
    private final String primaryColor;
    private final String secondaryColor;
    private final String placeholderIdentifier;
    private final int rawMaxNestedPapiDepth;
    private final int maxNestedPapiDepth;
    private final long slowThresholdMillis;
    private final boolean extensionsEnabled;
    private final String extensionsDirectory;
    private final boolean updateCheckerEnabled;
    private final boolean debug;

    public CoreConfig(ConfigView cfg) {
        this.version = cfg.getString("version", "0.1.0").trim();
        this.locale = cfg.getString("locale", "en").trim().toLowerCase(Locale.ROOT);
        this.localeByPlayer = cfg.getBoolean("locale-by-player", false);
        this.primaryColor = cfg.getString("colors.primary", "<fcolor:1>");
        this.secondaryColor = cfg.getString("colors.secondary", "<fcolor:2>");
        String rawId = cfg.getString("placeholder.identifier", "fpc").trim().toLowerCase(Locale.ROOT);
        this.placeholderIdentifier = rawId.isEmpty() ? "fpc" : rawId;
        this.rawMaxNestedPapiDepth = cfg.getInt("placeholder.max-nested-depth", 3);
        this.maxNestedPapiDepth = Math.max(0, Math.min(8, this.rawMaxNestedPapiDepth));
        this.slowThresholdMillis = Math.max(0L, cfg.getLong("placeholder.slow-threshold-ms", 0L));
        this.extensionsEnabled = cfg.getBoolean("extensions.enabled", true);
        String rawDir = cfg.getString("extensions.directory", "extensions").trim();
        this.extensionsDirectory = rawDir.isEmpty() ? "extensions" : rawDir;
        this.updateCheckerEnabled = cfg.getBoolean("update-checker.enabled", true);
        this.debug = cfg.getBoolean("debug", false);
    }
}
