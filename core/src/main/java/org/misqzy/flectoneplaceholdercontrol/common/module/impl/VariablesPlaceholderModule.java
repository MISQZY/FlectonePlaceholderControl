package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.VariableStore;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlayerLookup;

import java.util.Set;

/**
 * Dynamic persistent runtime variable placeholders backed by {@link VariableStore}:
 * <ul>
 *   <li>{@code %fpc_var_<key>%} — server-wide global variable</li>
 *   <li>{@code %fpc_pvar_<key>%} — per-player variable</li>
 *   <li>{@code %fpc_pvar_top_name_<key>_<pos>%} — player name at 1-based rank {@code pos} for numeric player variable {@code key}</li>
 *   <li>{@code %fpc_pvar_top_value_<key>_<pos>%} — value at 1-based rank {@code pos} for numeric player variable {@code key}</li>
 * </ul>
 */
@Singleton
public final class VariablesPlaceholderModule implements PlaceholderModule {

    private static final String GLOBAL_PREFIX = "var_";
    private static final String PLAYER_PREFIX = "pvar_";
    private static final String TOP_NAME_PREFIX = "pvar_top_name_";
    private static final String TOP_VALUE_PREFIX = "pvar_top_value_";

    private static final Set<String> PREFIXES = Set.of(GLOBAL_PREFIX, PLAYER_PREFIX, TOP_NAME_PREFIX, TOP_VALUE_PREFIX);
    private static final Set<String> DOCUMENTED = Set.of(
            "var_<key>",
            "pvar_<key>",
            "pvar_top_name_<key>_<pos>",
            "pvar_top_value_<key>_<pos>"
    );

    private final VariableStore store;
    private final PlayerLookup playerLookup;

    private volatile String unsetValue = "";

    public VariablesPlaceholderModule(VariableStore store) {
        this(store, null);
    }

    @Inject
    public VariablesPlaceholderModule(VariableStore store, PlayerLookup playerLookup) {
        this.store = store;
        this.playerLookup = playerLookup;
    }

    @Override public String id() { return "variables"; }
    @Override public String descriptionKey() { return "module.description.variables"; }
    @Override public Set<String> keyPrefixes() { return PREFIXES; }
    @Override public Set<String> documentedPlaceholders() { return DOCUMENTED; }

    @Override
    public CacheScope cacheScope(String key, boolean relational) {
        if (key != null && (key.startsWith(GLOBAL_PREFIX)
                || key.startsWith(TOP_NAME_PREFIX)
                || key.startsWith(TOP_VALUE_PREFIX))) {
            return CacheScope.GLOBAL;
        }
        return CacheScope.PER_PLAYER;
    }

    @Override
    public void configure(ConfigView config) {
        this.unsetValue = config.getString("unset-value", "");
    }

    @Override
    public void onDisable() {
        store.flushSync();
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        if (key.startsWith(TOP_NAME_PREFIX)) {
            return resolveTop(key.substring(TOP_NAME_PREFIX.length()), true);
        }
        if (key.startsWith(TOP_VALUE_PREFIX)) {
            return resolveTop(key.substring(TOP_VALUE_PREFIX.length()), false);
        }
        if (key.startsWith(GLOBAL_PREFIX)) {
            String varKey = key.substring(GLOBAL_PREFIX.length());
            if (varKey.isEmpty()) return null;
            String val = store.getGlobal(varKey);
            return val != null ? val : unsetValue;
        }
        if (key.startsWith(PLAYER_PREFIX)) {
            String varKey = key.substring(PLAYER_PREFIX.length());
            if (varKey.isEmpty()) return null;
            if (context.playerUuid() == null) return unsetValue;
            String val = store.getPlayer(context.playerUuid(), varKey);
            return val != null ? val : unsetValue;
        }
        return null;
    }

    private String resolveTop(String suffix, boolean wantName) {
        int lastUnderscore = suffix.lastIndexOf('_');
        if (lastUnderscore <= 0 || lastUnderscore >= suffix.length() - 1) return null;
        String varKey = suffix.substring(0, lastUnderscore);
        int pos;
        try {
            pos = Integer.parseInt(suffix.substring(lastUnderscore + 1));
        } catch (NumberFormatException e) {
            return null;
        }
        if (pos < 1 || pos > 1000) return unsetValue;

        VariableStore.TopEntry entry = store.topPlayer(varKey, pos);
        if (entry == null) return unsetValue;
        if (!wantName) return entry.rawValue();

        String name = playerLookup != null ? playerLookup.resolveName(entry.playerUuid()) : null;
        if (name != null && !name.isBlank()) return name;
        String uuidStr = entry.playerUuid().toString();
        return uuidStr.length() > 8 ? uuidStr.substring(0, 8) : uuidStr;
    }
}
