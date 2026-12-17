package org.misqzy.flectoneplaceholdercontrol.common.config;

import lombok.Getter;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Immutable snapshot of {@code commands.yml} (modeled on FlectonePulse's
 * {@code command.yml}) allowing admins to customize root command aliases and
 * toggle individual subcommands.
 */
@Getter
@Accessors(fluent = true)
public final class CommandsConfig {

    private final boolean enabled;
    private final String primaryName;
    private final List<String> aliases;
    private final boolean helpEnabled;
    private final boolean reloadEnabled;
    private final boolean modulesEnabled;
    private final boolean moduleToggleEnabled;
    private final boolean integrationsEnabled;
    private final boolean integrationToggleEnabled;
    private final boolean extensionsEnabled;
    private final boolean statsEnabled;
    private final boolean parseEnabled;
    private final boolean parseRelationalEnabled;
    private final boolean parseTextEnabled;
    private final boolean traceEnabled;
    private final boolean cacheEnabled;
    private final boolean doctorEnabled;
    private final boolean validateEnabled;
    private final boolean varEnabled;
    private final boolean staticCmdEnabled;
    private final boolean proxyCmdEnabled;
    private final boolean searchEnabled;
    private final boolean watchEnabled;
    private final int defaultPerPage;
    private final Map<String, Integer> perPageBySubcommand;

    public CommandsConfig(ConfigView cfg) {
        this.enabled = cfg.getBoolean("enabled", true);

        List<String> rawAliases = cfg.getStringList("root.aliases");
        List<String> cleaned = new ArrayList<>();
        for (String alias : rawAliases) {
            if (alias == null) continue;
            String normalized = sanitizeAlias(alias);
            if (normalized != null && !cleaned.contains(normalized)) {
                cleaned.add(normalized);
            }
        }
        if (cleaned.isEmpty()) {
            this.primaryName = "flectoneplaceholdercontrol";
            this.aliases = List.of("fpc");
        } else {
            this.primaryName = cleaned.get(0);
            this.aliases = cleaned.size() > 1 ? List.copyOf(cleaned.subList(1, cleaned.size())) : List.of();
        }

        this.helpEnabled = enabled && cfg.getBoolean("subcommands.help.enabled", true);
        this.reloadEnabled = enabled && cfg.getBoolean("subcommands.reload.enabled", true);
        this.modulesEnabled = enabled && cfg.getBoolean("subcommands.modules.enabled", true);
        this.moduleToggleEnabled = enabled && cfg.getBoolean("subcommands.module.enabled", true);
        this.integrationsEnabled = enabled && cfg.getBoolean("subcommands.integrations.enabled", true);
        this.integrationToggleEnabled = enabled && cfg.getBoolean("subcommands.integration.enabled", true);
        this.extensionsEnabled = enabled && cfg.getBoolean("subcommands.extensions.enabled", true);
        this.statsEnabled = enabled && cfg.getBoolean("subcommands.stats.enabled", true);
        this.parseEnabled = enabled && cfg.getBoolean("subcommands.parse.enabled", true);
        this.parseRelationalEnabled = enabled && cfg.getBoolean("subcommands.parserel.enabled", true);
        this.parseTextEnabled = enabled && cfg.getBoolean("subcommands.parsetext.enabled", true);
        this.traceEnabled = enabled && cfg.getBoolean("subcommands.trace.enabled", true);
        this.cacheEnabled = enabled && cfg.getBoolean("subcommands.cache.enabled", true);
        this.doctorEnabled = enabled && cfg.getBoolean("subcommands.doctor.enabled", true);
        this.validateEnabled = enabled && cfg.getBoolean("subcommands.validate.enabled", true);
        this.varEnabled = enabled && cfg.getBoolean("subcommands.var.enabled", true);
        this.staticCmdEnabled = enabled && cfg.getBoolean("subcommands.static.enabled", true);
        this.proxyCmdEnabled = enabled && cfg.getBoolean("subcommands.proxy.enabled", true);
        this.searchEnabled = enabled && cfg.getBoolean("subcommands.search.enabled", true);
        this.watchEnabled = enabled && cfg.getBoolean("subcommands.watch.enabled", true);

        this.defaultPerPage = clampPerPage(cfg.getInt("list.per-page", 8), 8);
        Map<String, Integer> overrides = new LinkedHashMap<>();
        ConfigView subs = cfg.getSection("subcommands");
        if (subs != null) {
            for (String key : subs.keys()) {
                ConfigView sub = subs.getDirectSection(key);
                if (sub != null) {
                    int val = sub.getInt("per-page", -1);
                    if (val > 0) {
                        overrides.put(key.toLowerCase(Locale.ROOT), clampPerPage(val, this.defaultPerPage));
                    }
                }
            }
        }
        this.perPageBySubcommand = Collections.unmodifiableMap(overrides);
    }

    /** Returns the configured page size for a list subcommand (falls back to {@code list.per-page}). */
    public int perPage(String subcommand) {
        if (subcommand == null || subcommand.isBlank()) return defaultPerPage;
        return perPageBySubcommand.getOrDefault(subcommand.toLowerCase(Locale.ROOT), defaultPerPage);
    }

    private static int clampPerPage(int raw, int fallback) {
        if (raw <= 0) return fallback;
        return Math.min(50, raw);
    }

    private static String sanitizeAlias(String raw) {
        String s = raw.trim().toLowerCase(Locale.ROOT);
        while (s.startsWith("/")) {
            s = s.substring(1).trim();
        }
        if (s.isEmpty()) return null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean valid = (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9')
                    || c == '_' || c == '-' || c == ':';
            if (!valid) return null;
        }
        return s;
    }

    /** Preferred shortest alias (including primaryName) for clickable chat commands. */
    public String displayName() {
        String best = primaryName;
        for (String alias : aliases) {
            if (alias.length() < best.length()) {
                best = alias;
            }
        }
        return best;
    }

    public String[] aliasArray() {
        return aliases.toArray(String[]::new);
    }

    /** Returns {@code true} if command tree registration fields differ from {@code other}. */
    public boolean registrationDiffersFrom(CommandsConfig other) {
        if (other == null) return true;
        return this.enabled != other.enabled
                || !this.primaryName.equals(other.primaryName)
                || !this.aliases.equals(other.aliases)
                || this.helpEnabled != other.helpEnabled
                || this.reloadEnabled != other.reloadEnabled
                || this.modulesEnabled != other.modulesEnabled
                || this.moduleToggleEnabled != other.moduleToggleEnabled
                || this.integrationsEnabled != other.integrationsEnabled
                || this.integrationToggleEnabled != other.integrationToggleEnabled
                || this.extensionsEnabled != other.extensionsEnabled
                || this.statsEnabled != other.statsEnabled
                || this.parseEnabled != other.parseEnabled
                || this.parseRelationalEnabled != other.parseRelationalEnabled
                || this.parseTextEnabled != other.parseTextEnabled
                || this.traceEnabled != other.traceEnabled
                || this.cacheEnabled != other.cacheEnabled
                || this.doctorEnabled != other.doctorEnabled
                || this.validateEnabled != other.validateEnabled
                || this.varEnabled != other.varEnabled
                || this.staticCmdEnabled != other.staticCmdEnabled
                || this.proxyCmdEnabled != other.proxyCmdEnabled
                || this.searchEnabled != other.searchEnabled
                || this.watchEnabled != other.watchEnabled;
    }
}
