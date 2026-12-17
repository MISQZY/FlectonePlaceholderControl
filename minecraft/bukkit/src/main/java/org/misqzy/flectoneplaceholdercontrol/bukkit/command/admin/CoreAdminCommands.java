package org.misqzy.flectoneplaceholdercontrol.bukkit.command.admin;

import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.incendo.cloud.Command;
import org.incendo.cloud.context.CommandContext;
import org.incendo.cloud.description.Description;
import org.incendo.cloud.parser.standard.IntegerParser;
import org.incendo.cloud.parser.standard.StringParser;
import org.misqzy.flectoneplaceholdercontrol.bukkit.AddonMessages;
import org.misqzy.flectoneplaceholdercontrol.bukkit.BuildVersion;
import org.misqzy.flectoneplaceholdercontrol.bukkit.FlectonePlaceholderControlPlugin;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.CommandRegistry;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.Permissions;
import org.misqzy.flectoneplaceholdercontrol.bukkit.config.YamlFileLoader;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.FlectonePulseAccess;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.external.LuckPermsIntegration;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.external.MiniPlaceholdersIntegration;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.external.VaultIntegration;
import org.misqzy.flectoneplaceholdercontrol.common.config.CommandsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigValidator;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.integration.ExternalIntegration;
import org.misqzy.flectoneplaceholdercontrol.common.integration.IntegrationStatus;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.lang.TimeFormatter;
import org.misqzy.flectoneplaceholdercontrol.common.module.ModuleMetrics;
import org.misqzy.flectoneplaceholdercontrol.common.module.ModuleStatus;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;
import org.misqzy.flectoneplaceholdercontrol.common.util.Paginator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Core operational admin commands: {@code help}, {@code reload}, {@code stats},
 * {@code cache}, {@code doctor}, and {@code validate}.
 */
@RequiredArgsConstructor
public final class CoreAdminCommands {

    private final FlectonePlaceholderControlPlugin plugin;
    private final FlectonePlaceholderCore core;
    private final CommandSupport support;

    public void register(CommandRegistry registry, Command.Builder<CommandSender> root, CommandsConfig cfg) {
        if (cfg.helpEnabled()) {
            registry.registerCommand(root
                    .commandDescription(Description.of("Show available FlectonePlaceholderControl commands."))
                    .permission(Permissions.anyAdmin())
                    .handler(this::handleHelp));

            registry.registerCommand(root.literal("help")
                    .commandDescription(Description.of("Show available FlectonePlaceholderControl commands."))
                    .permission(Permissions.anyAdmin())
                    .optional("page", IntegerParser.integerParser(1))
                    .handler(this::handleHelp));
        }

        if (cfg.reloadEnabled()) {
            registry.registerCommand(root.literal("reload")
                    .commandDescription(Description.of("Reload configuration, modules, integrations, and localizations."))
                    .permission(Permissions.RELOAD)
                    .handler(this::handleReload));
        }

        if (cfg.statsEnabled()) {
            registry.registerCommand(root.literal("stats")
                    .commandDescription(Description.of("Show per-module placeholder resolution profiler statistics."))
                    .permission(Permissions.STATS)
                    .optional("page", IntegerParser.integerParser(1))
                    .handler(this::handleStats));

            registry.registerCommand(root.literal("stats")
                    .literal("slow")
                    .commandDescription(Description.of("Show slowest individual placeholder keys by peak latency."))
                    .permission(Permissions.STATS)
                    .optional("page", IntegerParser.integerParser(1))
                    .handler(this::handleStatsSlow));

            registry.registerCommand(root.literal("stats")
                    .literal("reset")
                    .commandDescription(Description.of("Reset per-module and per-key profiler counters."))
                    .permission(Permissions.STATS)
                    .handler(this::handleStatsReset));
        }

        if (cfg.searchEnabled()) {
            registry.registerCommand(root.literal("search", "find")
                    .commandDescription(Description.of("Search placeholders across all modules by keyword."))
                    .permission(Permissions.MODULES)
                    .required("query", StringParser.stringParser(), support.searchQuerySuggestions())
                    .optional("page", IntegerParser.integerParser(1))
                    .handler(this::handleSearch));
        }

        if (cfg.cacheEnabled()) {
            registry.registerCommand(root.literal("cache")
                    .literal("info")
                    .commandDescription(Description.of("Show placeholder cache usage and capacity."))
                    .permission(Permissions.STATS)
                    .handler(this::handleCacheInfo));

            registry.registerCommand(root.literal("cache")
                    .literal("clear")
                    .commandDescription(Description.of("Clear all cached placeholder values."))
                    .permission(Permissions.RELOAD)
                    .handler(this::handleCacheClearAll));

            registry.registerCommand(root.literal("cache")
                    .literal("clear")
                    .literal("module")
                    .commandDescription(Description.of("Clear cached placeholder values for a specific module."))
                    .permission(Permissions.RELOAD)
                    .required("id", StringParser.stringParser(), support.moduleIdSuggestions(null))
                    .handler(this::handleCacheClearModule));

            registry.registerCommand(root.literal("cache")
                    .literal("clear")
                    .literal("player")
                    .commandDescription(Description.of("Clear cached placeholder values for a specific player."))
                    .permission(Permissions.RELOAD)
                    .required("target", StringParser.stringParser(), support.onlinePlayerSuggestions())
                    .handler(this::handleCacheClearPlayer));
        }

        if (cfg.doctorEnabled()) {
            registry.registerCommand(root.literal("doctor")
                    .commandDescription(Description.of("Run a full diagnostic health check of hooks, integrations, modules, and cache."))
                    .permission(Permissions.INTEGRATIONS)
                    .handler(this::handleDoctor));
        }

        if (cfg.validateEnabled()) {
            registry.registerCommand(root.literal("validate")
                    .commandDescription(Description.of("Lint config.yml and placeholders.yml for errors, typos, and duplicate keys."))
                    .permission(Permissions.INTEGRATIONS)
                    .optional("page", IntegerParser.integerParser(1))
                    .handler(this::handleValidate));
        }
    }

    private void handleHelp(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        CommandsConfig cfg = core.commandsConfig();
        Messages.TemplateText root = support.rootToken();
        String locale = AddonMessages.resolveLocale(core, sender);
        String identifier = core.config().placeholderIdentifier();

        List<AddonMessages.Line> entries = new ArrayList<>();
        addHelpEntry(entries, cfg.reloadEnabled(), Permissions.hasAny(sender, Permissions.RELOAD),
                root, "reload", "reload", locale, "help.desc.reload", identifier);
        addHelpEntry(entries, cfg.modulesEnabled(), Permissions.hasAny(sender, Permissions.MODULES),
                root, "modules [page]", "modules", locale, "help.desc.modules", identifier);
        addHelpEntry(entries, cfg.moduleToggleEnabled(), Permissions.hasAny(sender, Permissions.MODULES, Permissions.MODULE_TOGGLE),
                root, "module <info|enable|disable|key|set>", "module ", locale, "help.desc.module", identifier);
        addHelpEntry(entries, cfg.integrationsEnabled(), Permissions.hasAny(sender, Permissions.INTEGRATIONS),
                root, "integrations [page]", "integrations", locale, "help.desc.integrations", identifier);
        addHelpEntry(entries, cfg.integrationToggleEnabled(), Permissions.hasAny(sender, Permissions.INTEGRATION_TOGGLE),
                root, "integration <enable|disable> <target>", "integration ", locale, "help.desc.integration", identifier);
        addHelpEntry(entries, cfg.extensionsEnabled(), Permissions.hasAny(sender, Permissions.EXTENSIONS),
                root, "extensions [page|reload|info <id>]", "extensions", locale, "help.desc.extensions", identifier);
        addHelpEntry(entries, cfg.statsEnabled(), Permissions.hasAny(sender, Permissions.STATS),
                root, "stats [page|slow|reset]", "stats", locale, "help.desc.stats", identifier);
        addHelpEntry(entries, cfg.searchEnabled(), Permissions.hasAny(sender, Permissions.MODULES),
                root, "search <query> [page]", "search ", locale, "help.desc.search", identifier);
        addHelpEntry(entries, cfg.parseEnabled(), Permissions.hasAny(sender, Permissions.PARSE),
                root, "parse <key> [player]", "parse ", locale, "help.desc.parse", identifier);
        addHelpEntry(entries, cfg.parseRelationalEnabled(), Permissions.hasAny(sender, Permissions.PARSE),
                root, "parserel <key> <target> [viewer]", "parserel ", locale, "help.desc.parserel", identifier);
        addHelpEntry(entries, cfg.parseTextEnabled(), Permissions.hasAny(sender, Permissions.PARSE),
                root, "parsetext [@player] <text>", "parsetext ", locale, "help.desc.parsetext", identifier);
        addHelpEntry(entries, cfg.watchEnabled(), Permissions.hasAny(sender, Permissions.PARSE),
                root, "watch <expr|stop> [ms]", "watch ", locale, "help.desc.watch", identifier);
        addHelpEntry(entries, cfg.traceEnabled(), Permissions.hasAny(sender, Permissions.PARSE),
                root, "trace <key> [player] [nocache]", "trace ", locale, "help.desc.trace", identifier);
        addHelpEntry(entries, cfg.cacheEnabled(), Permissions.hasAny(sender, Permissions.STATS, Permissions.RELOAD),
                root, "cache <info|clear>", "cache ", locale, "help.desc.cache", identifier);
        addHelpEntry(entries, cfg.doctorEnabled(), Permissions.hasAny(sender, Permissions.INTEGRATIONS),
                root, "doctor", "doctor", locale, "help.desc.doctor", identifier);
        addHelpEntry(entries, cfg.validateEnabled(), Permissions.hasAny(sender, Permissions.INTEGRATIONS),
                root, "validate [page]", "validate", locale, "help.desc.validate", identifier);
        addHelpEntry(entries, cfg.staticCmdEnabled(), Permissions.hasAny(sender, Permissions.MODULES, Permissions.MODULE_TOGGLE),
                root, "static <list|set|remove>", "static ", locale, "help.desc.static", identifier);
        addHelpEntry(entries, cfg.proxyCmdEnabled(), Permissions.hasAny(sender, Permissions.MODULES, Permissions.MODULE_TOGGLE),
                root, "proxy <list|set|remove>", "proxy ", locale, "help.desc.proxy", identifier);
        addHelpEntry(entries, cfg.varEnabled(), Permissions.hasAny(sender, Permissions.VAR),
                root, "var <global|player> <list|get|set|inc|toggle|del|clear>", "var ", locale, "help.desc.var", identifier);

        if (entries.isEmpty()) {
            AddonMessages.send(core, sender, "command.no-permission");
            return;
        }

        Paginator.Page<AddonMessages.Line> page = Paginator.paginate(entries, support.requestedPage(context), cfg.perPage("help"));
        if (!page.isValid()) {
            AddonMessages.send(core, sender, "list.null-page");
            return;
        }

        List<AddonMessages.Line> lines = new ArrayList<>();
        lines.add(new AddonMessages.Line("help.header", Map.of(
                "version", BuildVersion.VERSION,
                "identifier", identifier,
                "count", page.totalItems()
        )));
        lines.addAll(page.items());
        lines.add(support.footerLine("/" + cfg.displayName() + " help", page));
        AddonMessages.sendLines(core, sender, lines);
    }

    private void addHelpEntry(List<AddonMessages.Line> entries, boolean enabled, boolean allowed,
                              Messages.TemplateText root, String cmd, String suggest,
                              String locale, String descKey, String identifier) {
        if (enabled && allowed) {
            String descText = core.messages().raw(locale, descKey).replace("<identifier>", identifier);
            entries.add(new AddonMessages.Line("help.entry", Map.of(
                    "root", root,
                    "cmd", cmd,
                    "suggest", new Messages.TemplateText(suggest),
                    "desc", new Messages.RawMarkup(descText)
            )));
        }
    }

    private void handleReload(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        plugin.reload(
                time -> {
                    if (!support.isSenderAvailable(sender)) return;
                    String locale = AddonMessages.resolveLocale(core, sender);
                    Messages.TemplateText root = support.rootToken();
                    List<AddonMessages.Line> lines = new ArrayList<>();
                    lines.add(new AddonMessages.Line("admin.reloaded", Map.of(
                            "time", TimeFormatter.formatMillis(time, core.messages(), locale),
                            "root", root
                    )));
                    List<ConfigValidator.ValidationIssue> issues = collectValidationIssues();
                    if (!issues.isEmpty()) {
                        long errors = issues.stream().filter(i -> i.severity() == ConfigValidator.Severity.ERROR).count();
                        long warnings = issues.size() - errors;
                        lines.add(new AddonMessages.Line("admin.reloaded-issues", Map.of(
                                "root", root,
                                "errors", errors,
                                "warnings", warnings
                        )));
                    }
                    AddonMessages.sendLines(core, sender, lines);
                },
                () -> {
                    if (support.isSenderAvailable(sender)) AddonMessages.send(core, sender, "command.error");
                }
        );
    }

    private void handleStats(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        CommandsConfig cfg = core.commandsConfig();
        List<ModuleMetrics.Snapshot> all = new ArrayList<>(core.moduleController().metrics().values());
        if (all.isEmpty()) {
            AddonMessages.send(core, sender, "stats.empty");
            return;
        }

        Paginator.Page<ModuleMetrics.Snapshot> page = Paginator.paginate(all, support.requestedPage(context), cfg.perPage("stats"));
        if (!page.isValid()) {
            AddonMessages.send(core, sender, "list.null-page");
            return;
        }

        Messages.TemplateText root = support.rootToken();
        List<AddonMessages.Line> lines = new ArrayList<>();
        lines.add(new AddonMessages.Line("stats.header", Map.of("count", page.totalItems())));
        for (ModuleMetrics.Snapshot snap : page.items()) {
            lines.add(new AddonMessages.Line("stats.entry", Map.of(
                    "root", root,
                    "id", new Messages.TemplateText(snap.moduleId()),
                    "calls", snap.calls(),
                    "hit_rate", String.format(Locale.US, "%.1f%%", snap.hitRatePercent()),
                    "avg_us", String.format(Locale.US, "%.1f", snap.avgMicros()),
                    "max_us", String.format(Locale.US, "%.1f", snap.maxMicros()),
                    "errors", snap.errors()
            )));
        }
        lines.add(support.footerLine("/" + cfg.displayName() + " stats", page));
        AddonMessages.sendLines(core, sender, lines);
    }

    private void handleStatsSlow(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        CommandsConfig cfg = core.commandsConfig();
        List<ModuleMetrics.KeySnapshot> slow = core.moduleController().slowestKeys(100);
        if (slow.isEmpty()) {
            AddonMessages.send(core, sender, "stats.empty");
            return;
        }
        Paginator.Page<ModuleMetrics.KeySnapshot> page = Paginator.paginate(slow, support.requestedPage(context), cfg.perPage("stats"));
        if (!page.isValid()) {
            AddonMessages.send(core, sender, "list.null-page");
            return;
        }
        String identifier = core.config().placeholderIdentifier();
        Messages.TemplateText root = support.rootToken();
        List<AddonMessages.Line> lines = new ArrayList<>();
        lines.add(new AddonMessages.Line("stats.slow.header", Map.of("count", page.totalItems())));
        for (ModuleMetrics.KeySnapshot snap : page.items()) {
            String fullKey = (snap.relational() ? "rel_" : "") + snap.key();
            String placeholder = (snap.relational() ? "%rel_" : "%") + identifier + "_" + snap.key() + "%";
            lines.add(new AddonMessages.Line("stats.slow.entry", Map.of(
                    "root", root,
                    "trace_key", new Messages.TemplateText(fullKey),
                    "placeholder", placeholder,
                    "module", new Messages.TemplateText(snap.moduleId()),
                    "calls", snap.calls(),
                    "avg_us", String.format(Locale.US, "%.1f", snap.avgMicros()),
                    "max_us", String.format(Locale.US, "%.1f", snap.maxMicros()),
                    "errors", snap.errors()
            )));
        }
        lines.add(support.footerLine("/" + cfg.displayName() + " stats slow", page));
        AddonMessages.sendLines(core, sender, lines);
    }

    private void handleStatsReset(CommandContext<CommandSender> context) {
        core.moduleController().resetMetrics();
        AddonMessages.send(core, context.sender(), "stats.reset");
    }

    private record SearchHit(String moduleId, boolean enabled, boolean keyMatched, boolean relational, String key, String placeholder) {}

    private void handleSearch(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String rawQuery = context.get("query");
        String query = rawQuery.trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) {
            AddonMessages.send(core, sender, "search.empty", Map.of("query", rawQuery));
            return;
        }

        String locale = AddonMessages.resolveLocale(core, sender);
        Messages messages = core.messages();
        CommandsConfig cfg = core.commandsConfig();
        String identifier = core.config().placeholderIdentifier();
        PlaceholderModuleController ctrl = core.moduleController();

        List<SearchHit> hits = new ArrayList<>();
        for (Map.Entry<String, PlaceholderModule> entry : ctrl.allModules().entrySet()) {
            String modId = entry.getKey();
            PlaceholderModule module = entry.getValue();
            boolean enabled = ctrl.statusOf(modId) == ModuleStatus.ENABLED;
            String desc = messages.rawOrNull(locale, module.descriptionKey());
            boolean moduleMatches = modId.contains(query)
                    || (desc != null && desc.toLowerCase(Locale.ROOT).contains(query));
            Set<String> disabledKeys = core.placeholdersConfig().disabledPlaceholders(modId);

            for (String key : module.documentedPlaceholders()) {
                if (support.isDisabledBySet(key, disabledKeys)) continue;
                String placeholder = "%" + identifier + "_" + key + "%";
                boolean keyMatched = key.toLowerCase(Locale.ROOT).contains(query) || placeholder.toLowerCase(Locale.ROOT).contains(query);
                if (keyMatched || moduleMatches) {
                    hits.add(new SearchHit(modId, enabled, keyMatched, false, key, placeholder));
                }
            }
            for (String relKey : module.relationalKeys()) {
                if (support.isDisabledBySet(relKey, disabledKeys)) continue;
                String placeholder = "%rel_" + identifier + "_" + relKey + "%";
                boolean keyMatched = relKey.toLowerCase(Locale.ROOT).contains(query) || placeholder.toLowerCase(Locale.ROOT).contains(query);
                if (keyMatched || moduleMatches) {
                    hits.add(new SearchHit(modId, enabled, keyMatched, true, relKey, placeholder));
                }
            }
            for (String relPrefix : module.relationalPrefixes()) {
                if (support.isDisabledBySet(relPrefix, disabledKeys)) continue;
                String placeholder = "%rel_" + identifier + "_" + relPrefix + "<args>%";
                boolean keyMatched = relPrefix.toLowerCase(Locale.ROOT).contains(query) || placeholder.toLowerCase(Locale.ROOT).contains(query);
                if (keyMatched || moduleMatches) {
                    hits.add(new SearchHit(modId, enabled, keyMatched, true, relPrefix, placeholder));
                }
            }
        }

        if (hits.isEmpty()) {
            AddonMessages.send(core, sender, "search.empty", Map.of("query", rawQuery));
            return;
        }
        // Rank direct key matches first, then enabled modules, then alphabetical by key.
        hits.sort((a, b) -> {
            int cmp = Boolean.compare(b.keyMatched(), a.keyMatched());
            if (cmp != 0) return cmp;
            cmp = Boolean.compare(b.enabled(), a.enabled());
            if (cmp != 0) return cmp;
            return a.key().compareToIgnoreCase(b.key());
        });

        Paginator.Page<SearchHit> page = Paginator.paginate(hits, support.requestedPage(context), cfg.perPage("search"));
        if (!page.isValid()) {
            AddonMessages.send(core, sender, "list.null-page");
            return;
        }

        Messages.TemplateText root = support.rootToken();
        List<AddonMessages.Line> lines = new ArrayList<>();
        lines.add(new AddonMessages.Line("search.header", Map.of(
                "query", rawQuery,
                "count", page.totalItems()
        )));
        for (SearchHit hit : page.items()) {
            boolean template = CommandSupport.isTemplateKey(hit.key());
            String lineKey = hit.relational()
                    ? "search.entry-relational"
                    : (template ? "search.entry-template" : "search.entry");
            lines.add(new AddonMessages.Line(lineKey, Map.of(
                    "root", root,
                    "state_icon", support.stateIcon(messages, locale, hit.enabled()),
                    "module", new Messages.TemplateText(hit.moduleId()),
                    "key", new Messages.TemplateText(CommandSupport.suggestKeyPrefix(hit.key())),
                    "placeholder", new Messages.TemplateText(hit.placeholder())
            )));
        }
        lines.add(support.footerLine("/" + cfg.displayName() + " search " + rawQuery, page));
        AddonMessages.sendLines(core, sender, lines);
    }

    private void handleCacheInfo(CommandContext<CommandSender> context) {
        PlaceholderModuleController ctrl = core.moduleController();
        AddonMessages.send(core, context.sender(), "cache.info", Map.of(
                "size", ctrl.cacheSize(),
                "max", ctrl.cacheMaxEntries()
        ));
    }

    private void handleCacheClearAll(CommandContext<CommandSender> context) {
        core.moduleController().invalidateAllCaches();
        AddonMessages.send(core, context.sender(), "cache.cleared.all");
    }

    private void handleCacheClearModule(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String rawId = context.get("id");
        String id = rawId.toLowerCase(Locale.ROOT);
        if (!core.moduleController().allModules().containsKey(id)) {
            AddonMessages.send(core, sender, "module.toggle.unknown", Map.of("id", rawId));
            return;
        }
        core.moduleController().invalidateModule(id);
        AddonMessages.send(core, sender, "cache.cleared.module", Map.of("id", id));
    }

    private void handleCacheClearPlayer(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String targetName = context.get("target");
        OfflinePlayer target = support.resolveOfflineOrOnlinePlayer(targetName);
        if (target == null) {
            AddonMessages.send(core, sender, "parse.player-not-found", Map.of("player", targetName));
            return;
        }
        core.moduleController().invalidatePlayer(target.getUniqueId());
        AddonMessages.send(core, sender, "cache.cleared.player", Map.of(
                "player", target.getName() != null ? target.getName() : target.getUniqueId().toString()
        ));
    }

    private void handleDoctor(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String locale = AddonMessages.resolveLocale(core, sender);
        Messages messages = core.messages();
        PlaceholderModuleController ctrl = core.moduleController();

        long enabledModules = ctrl.statuses().values().stream().filter(s -> s == ModuleStatus.ENABLED).count();
        long failedModules = ctrl.statuses().values().stream().filter(s -> s == ModuleStatus.FAILED).count();
        long totalErrors = ctrl.metrics().values().stream().mapToLong(ModuleMetrics.Snapshot::errors).sum();

        List<AddonMessages.Line> lines = new ArrayList<>();
        lines.add(new AddonMessages.Line("doctor.header", Map.of(
                "version", BuildVersion.VERSION,
                "server", Bukkit.getName() + " " + Bukkit.getBukkitVersion()
        )));
        lines.add(new AddonMessages.Line("doctor.papi", Map.of(
                "identifier", core.config().placeholderIdentifier(),
                "registered", support.boolLabel(messages, locale, plugin.isPlaceholderExpansionRegistered())
        )));

        String fpStatus = FlectonePulseAccess.isReady()
                ? messages.raw(locale, "doctor.status.ready")
                : messages.raw(locale, "doctor.status.unavailable") + " (" + FlectonePulseAccess.diagnose() + ")";
        lines.add(new AddonMessages.Line("doctor.fp", Map.of(
                "status", new Messages.RawMarkup(fpStatus)
        )));

        StringBuilder extDetails = new StringBuilder();
        for (Map.Entry<String, ExternalIntegration> entry : core.integrationRegistry().all().entrySet()) {
            if (!extDetails.isEmpty()) extDetails.append(", ");
            String id = entry.getKey();
            IntegrationStatus status = core.integrationRegistry().statusOf(id);
            String localizedStatus = messages.raw(locale, "status.integration." + status.name().toLowerCase(Locale.ROOT));
            extDetails.append(id).append('=').append(localizedStatus);
            if (entry.getValue() instanceof VaultIntegration v && v.isAvailable()) {
                extDetails.append(" (eco:").append(v.hasEconomy() ? "+" : "-")
                        .append(", chat:").append(v.hasChat() ? "+" : "-")
                        .append(", perm:").append(v.hasPermission() ? "+" : "-").append(')');
            } else if (entry.getValue() instanceof LuckPermsIntegration lp && lp.isAvailable()) {
                extDetails.append(" (cache:").append(lp.offlineCacheSize()).append(')');
            } else if (entry.getValue() instanceof MiniPlaceholdersIntegration mp) {
                if (!mp.lastHookError().isEmpty()) {
                    extDetails.append(" (").append(mp.lastHookError()).append(')');
                } else if (mp.isAvailable()) {
                    extDetails.append(" (exp:").append(plugin.isMiniPlaceholdersExpansionRegistered() ? "+" : "-").append(')');
                }
            }
        }
        lines.add(new AddonMessages.Line("doctor.integrations", Map.of(
                "summary", new Messages.RawMarkup(extDetails.isEmpty() ? "-" : extDetails.toString())
        )));
        lines.add(new AddonMessages.Line("doctor.runtime", Map.of(
                "root", support.rootToken(),
                "enabled_modules", enabledModules,
                "total_modules", ctrl.allModules().size(),
                "failed_modules", failedModules,
                "extensions", core.extensionManager().loadedCount(),
                "cache_size", ctrl.cacheSize(),
                "cache_max", ctrl.cacheMaxEntries(),
                "errors", totalErrors
        )));

        AddonMessages.sendLines(core, sender, lines);
    }

    private void handleValidate(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        CommandsConfig cfg = core.commandsConfig();
        List<ConfigValidator.ValidationIssue> issues = collectValidationIssues();
        if (issues.isEmpty()) {
            AddonMessages.send(core, sender, "validate.ok");
            return;
        }
        Paginator.Page<ConfigValidator.ValidationIssue> page = Paginator.paginate(issues, support.requestedPage(context), cfg.perPage("validate"));
        if (!page.isValid()) {
            AddonMessages.send(core, sender, "list.null-page");
            return;
        }
        String locale = AddonMessages.resolveLocale(core, sender);
        Messages messages = core.messages();
        long errors = issues.stream().filter(i -> i.severity() == ConfigValidator.Severity.ERROR).count();
        long warnings = issues.size() - errors;
        List<AddonMessages.Line> lines = new ArrayList<>();
        lines.add(new AddonMessages.Line("validate.header", Map.of(
                "errors", errors,
                "warnings", warnings,
                "count", page.totalItems()
        )));
        for (ConfigValidator.ValidationIssue issue : page.items()) {
            String key = issue.severity() == ConfigValidator.Severity.ERROR ? "validate.error" : "validate.warning";
            lines.add(new AddonMessages.Line(key, Map.of(
                    "location", issue.location(),
                    "message", issue.localizedMessage(messages, locale)
            )));
        }
        lines.add(support.footerLine("/" + cfg.displayName() + " validate", page));
        AddonMessages.sendLines(core, sender, lines);
    }

    private List<ConfigValidator.ValidationIssue> collectValidationIssues() {
        List<ConfigValidator.ValidationIssue> all = new ArrayList<>(ConfigValidator.validate(
                core.config(), core.placeholdersConfig(), core.moduleController()
        ));
        for (Map.Entry<String, String> err : YamlFileLoader.validatePlaceholderOverlays(plugin.getDataFolder()).entrySet()) {
            all.add(new ConfigValidator.ValidationIssue(
                    ConfigValidator.Severity.ERROR,
                    err.getKey(),
                    "Failed to parse overlay YAML: " + err.getValue(),
                    "validate.issue.invalid-overlay",
                    Map.of("detail", err.getValue())
            ));
        }
        return all;
    }
}
