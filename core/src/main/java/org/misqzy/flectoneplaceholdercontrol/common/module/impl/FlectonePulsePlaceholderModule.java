package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.integration.FlectonePulseBridge;
import org.misqzy.flectoneplaceholdercontrol.common.module.BooleanLabels;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;

import java.util.Map;
import java.util.Set;

/**
 * Exposes FlectonePulse-backed standard and relational placeholders:
 * <ul>
 *   <li>{@code fp_ready}, {@code fp_server_id}, {@code fp_vanished}</li>
 *   <li>{@code fp_fcolor_<n>} (merged per-player + default palette)</li>
 *   <li>{@code fp_fcolor_see_<n>} (player SEE palette + default fallback)</li>
 *   <li>{@code fp_fcolor_out_<n>} (player OUT palette + default fallback)</li>
 *   <li>Relational {@code %rel_<id>_fp_ignored%} and {@code %rel_<id>_fp_can_see%}</li>
 * </ul>
 * Automatically gated off when {@code flectonepulse.enabled: false} in {@code integrations.yml}.
 */
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public final class FlectonePulsePlaceholderModule implements PlaceholderModule {

    private static final String FCOLOR_SEE_PREFIX = "fp_fcolor_see_";
    private static final String FCOLOR_OUT_PREFIX = "fp_fcolor_out_";
    private static final String FCOLOR_PREFIX = "fp_fcolor_";

    private static final Set<String> EXACT_KEYS = Set.of("fp_ready", "fp_server_id", "fp_vanished");
    private static final Set<String> PREFIXES = Set.of(FCOLOR_SEE_PREFIX, FCOLOR_OUT_PREFIX, FCOLOR_PREFIX);
    private static final Set<String> RELATIONAL_KEYS = Set.of("fp_ignored", "fp_can_see");
    private static final Set<String> DOCUMENTED = Set.of(
            "fp_ready",
            "fp_server_id",
            "fp_vanished",
            "fp_fcolor_<number>",
            "fp_fcolor_see_<number>",
            "fp_fcolor_out_<number>"
    );

    private final FlectonePulseBridge bridge;

    private volatile String fallbackServerId = "";

    @Override
    public String id() {
        return "flectonepulse";
    }

    @Override
    public String descriptionKey() {
        return "module.description.flectonepulse";
    }

    @Override
    public Set<String> requiredIntegrations() {
        return Set.of("flectonepulse");
    }

    @Override
    public Set<String> exactKeys() {
        return EXACT_KEYS;
    }

    @Override
    public Set<String> keyPrefixes() {
        return PREFIXES;
    }

    @Override
    public Set<String> relationalKeys() {
        return RELATIONAL_KEYS;
    }

    @Override
    public Set<String> documentedPlaceholders() {
        return DOCUMENTED;
    }

    @Override
    public CacheScope cacheScope(String key, boolean relational) {
        if (relational) return CacheScope.RELATIONAL;
        if ("fp_ready".equals(key) || "fp_server_id".equals(key)) return CacheScope.GLOBAL;
        return CacheScope.PER_PLAYER;
    }

    @Override
    public boolean handles(String key, boolean relational) {
        if (relational) return RELATIONAL_KEYS.contains(key);
        if (EXACT_KEYS.contains(key)) return true;
        if (key == null) return false;
        if (key.startsWith(FCOLOR_SEE_PREFIX)) return parsePositiveInt(key.substring(FCOLOR_SEE_PREFIX.length())) > 0;
        if (key.startsWith(FCOLOR_OUT_PREFIX)) return parsePositiveInt(key.substring(FCOLOR_OUT_PREFIX.length())) > 0;
        if (key.startsWith(FCOLOR_PREFIX)) return parsePositiveInt(key.substring(FCOLOR_PREFIX.length())) > 0;
        return false;
    }

    @Override
    public void configure(ConfigView config) {
        this.fallbackServerId = config.getString("fallback-server-id", "");
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        if ("fp_ready".equals(key)) {
            return BooleanLabels.format(bridge.isReady());
        }
        if ("fp_server_id".equals(key)) {
            String serverId = bridge.serverId();
            return (serverId != null && !serverId.isBlank()) ? serverId : fallbackServerId;
        }
        if ("fp_vanished".equals(key)) {
            return BooleanLabels.format(context.playerUuid() != null && bridge.isVanished(context.playerUuid()));
        }
        if (key.startsWith(FCOLOR_SEE_PREFIX)) {
            return resolveColor(context, key.substring(FCOLOR_SEE_PREFIX.length()), FlectonePulseBridge.ColorScope.SEE);
        }
        if (key.startsWith(FCOLOR_OUT_PREFIX)) {
            return resolveColor(context, key.substring(FCOLOR_OUT_PREFIX.length()), FlectonePulseBridge.ColorScope.OUT);
        }
        if (key.startsWith(FCOLOR_PREFIX)) {
            return resolveColor(context, key.substring(FCOLOR_PREFIX.length()), FlectonePulseBridge.ColorScope.MERGED);
        }
        return null;
    }

    @Override
    public String resolveRelational(String key, PlaceholderContext context) {
        if (context.viewerUuid() == null || context.playerUuid() == null) return null;
        return switch (key) {
            case "fp_ignored" -> BooleanLabels.format(bridge.isIgnored(context.viewerUuid(), context.playerUuid()));
            case "fp_can_see" -> BooleanLabels.format(bridge.canSeeVanished(context.viewerUuid(), context.playerUuid()));
            default -> null;
        };
    }

    private String resolveColor(PlaceholderContext context, String rawIndex, FlectonePulseBridge.ColorScope scope) {
        int index = parsePositiveInt(rawIndex);
        if (index <= 0) return null;
        Map<Integer, String> palette = context.playerUuid() != null
                ? bridge.playerColors(context.playerUuid(), scope)
                : bridge.defaultColors();
        return palette.getOrDefault(index, "");
    }

    private static int parsePositiveInt(String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > 9) return -1;
        if (raw.charAt(0) == '0') return -1;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < '0' || c > '9') return -1;
        }
        return Integer.parseInt(raw);
    }
}
