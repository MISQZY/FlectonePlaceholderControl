package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.integration.LuckPermsBridge;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.lang.TimeFormatter;
import org.misqzy.flectoneplaceholdercontrol.common.module.BooleanLabels;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;

import java.util.Set;

/**
 * LuckPerms-backed placeholders:
 * {@code lp_group}, {@code lp_groups}, {@code lp_prefix}, {@code lp_suffix},
 * {@code lp_weight}, {@code lp_meta_<key>}, {@code lp_in_group_<group>},
 * {@code lp_has_perm_<node>}, and {@code lp_group_expiry_<group>}.
 * Automatically gated on {@code integrations.luckperms.enabled} in {@code integrations.yml}.
 */
@Singleton
public final class LuckPermsPlaceholderModule implements PlaceholderModule {

    private static final String META_PREFIX = "lp_meta_";
    private static final String IN_GROUP_PREFIX = "lp_in_group_";
    private static final String HAS_PERM_PREFIX = "lp_has_perm_";
    private static final String GROUP_EXPIRY_PREFIX = "lp_group_expiry_";

    private static final Set<String> KEYS = Set.of(
            "lp_group",
            "lp_groups",
            "lp_prefix",
            "lp_suffix",
            "lp_weight"
    );

    private static final Set<String> PREFIXES = Set.of(
            META_PREFIX,
            IN_GROUP_PREFIX,
            HAS_PERM_PREFIX,
            GROUP_EXPIRY_PREFIX
    );

    private static final Set<String> DOCUMENTED = Set.of(
            "lp_group",
            "lp_groups",
            "lp_prefix",
            "lp_suffix",
            "lp_weight",
            "lp_meta_<key>",
            "lp_in_group_<group>",
            "lp_has_perm_<node>",
            "lp_group_expiry_<group>"
    );

    private record Config(String trueLabel, String falseLabel, String permanentLabel, String noneLabel) {}

    private final LuckPermsBridge bridge;
    private final Provider<Messages> messagesProvider;

    private volatile Config config = new Config("", "", "", "");

    public LuckPermsPlaceholderModule(LuckPermsBridge bridge) {
        this(bridge, null);
    }

    @Inject
    public LuckPermsPlaceholderModule(LuckPermsBridge bridge, Provider<Messages> messagesProvider) {
        this.bridge = bridge;
        this.messagesProvider = messagesProvider;
    }

    @Override
    public String id() {
        return "luckperms";
    }

    @Override
    public String descriptionKey() {
        return "module.description.luckperms";
    }

    @Override
    public Set<String> requiredIntegrations() {
        return Set.of("luckperms");
    }

    @Override
    public Set<String> exactKeys() {
        return KEYS;
    }

    @Override
    public Set<String> keyPrefixes() {
        return PREFIXES;
    }

    @Override
    public Set<String> documentedPlaceholders() {
        return DOCUMENTED;
    }

    @Override
    public CacheScope cacheScope(String key, boolean relational) {
        if (key != null && key.startsWith(GROUP_EXPIRY_PREFIX)) {
            return CacheScope.PER_PLAYER_LOCALE;
        }
        return CacheScope.PER_PLAYER;
    }

    @Override
    public void configure(ConfigView cfg) {
        this.config = new Config(
                cfg.getString("true-label", ""),
                cfg.getString("false-label", ""),
                cfg.getString("permanent-label", ""),
                cfg.getString("none-label", "")
        );
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        if (!bridge.isAvailable() || context.playerUuid() == null) return "";
        Config cfg = this.config;
        String source = (context.rawParams() != null && context.rawParams().equalsIgnoreCase(key))
                ? context.rawParams()
                : key;

        if (key.startsWith(META_PREFIX)) {
            String metaKey = source.substring(META_PREFIX.length());
            if (metaKey.isEmpty()) return null;
            return nullToEmpty(bridge.metaValue(context.playerUuid(), metaKey));
        }
        if (key.startsWith(IN_GROUP_PREFIX)) {
            String group = source.substring(IN_GROUP_PREFIX.length());
            if (group.isEmpty()) return null;
            return BooleanLabels.format(bridge.isInGroup(context.playerUuid(), group), cfg.trueLabel(), cfg.falseLabel());
        }
        if (key.startsWith(HAS_PERM_PREFIX)) {
            String node = source.substring(HAS_PERM_PREFIX.length());
            if (node.isEmpty()) return null;
            return BooleanLabels.format(bridge.hasPermission(context.playerUuid(), node), cfg.trueLabel(), cfg.falseLabel());
        }
        if (key.startsWith(GROUP_EXPIRY_PREFIX)) {
            String group = source.substring(GROUP_EXPIRY_PREFIX.length());
            if (group.isEmpty()) return null;
            long remainingMs = bridge.groupExpiryMillis(context.playerUuid(), group);
            Messages messages = messagesProvider != null ? messagesProvider.get() : null;
            if (remainingMs < 0L) {
                if (!cfg.permanentLabel().isEmpty()) return cfg.permanentLabel();
                String loc = messages != null ? messages.rawOrNull(context.locale(), "placeholder.permanent") : null;
                return loc != null ? loc : "permanent";
            }
            if (remainingMs == 0L) return cfg.noneLabel();
            return TimeFormatter.formatDurationSeconds((remainingMs + 999L) / 1000L, messages, context.locale());
        }
        return switch (key) {
            case "lp_group" -> nullToEmpty(bridge.primaryGroup(context.playerUuid()));
            case "lp_groups" -> nullToEmpty(bridge.groups(context.playerUuid()));
            case "lp_prefix" -> nullToEmpty(bridge.prefix(context.playerUuid()));
            case "lp_suffix" -> nullToEmpty(bridge.suffix(context.playerUuid()));
            case "lp_weight" -> String.valueOf(bridge.groupWeight(context.playerUuid()));
            default -> null;
        };
    }

    private static String nullToEmpty(String value) {
        return value != null ? value : "";
    }
}
