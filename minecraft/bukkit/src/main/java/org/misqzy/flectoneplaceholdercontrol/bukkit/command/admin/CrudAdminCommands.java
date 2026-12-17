package org.misqzy.flectoneplaceholdercontrol.bukkit.command.admin;

import lombok.RequiredArgsConstructor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.incendo.cloud.Command;
import org.incendo.cloud.context.CommandContext;
import org.incendo.cloud.description.Description;
import org.incendo.cloud.parser.standard.DoubleParser;
import org.incendo.cloud.parser.standard.IntegerParser;
import org.incendo.cloud.parser.standard.StringParser;
import org.misqzy.flectoneplaceholdercontrol.bukkit.AddonMessages;
import org.misqzy.flectoneplaceholdercontrol.bukkit.FlectonePlaceholderControlPlugin;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.CommandRegistry;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.Permissions;
import org.misqzy.flectoneplaceholdercontrol.common.config.CommandsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.lang.TimeFormatter;
import org.misqzy.flectoneplaceholdercontrol.common.module.VariableStore;
import org.misqzy.flectoneplaceholdercontrol.common.util.Paginator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;

/**
 * In-game CRUD commands for {@code static}, {@code proxy}, and persistent
 * runtime {@code var} entries.
 */
@RequiredArgsConstructor
public final class CrudAdminCommands {

    private final FlectonePlaceholderControlPlugin plugin;
    private final FlectonePlaceholderCore core;
    private final CommandSupport support;

    public void register(CommandRegistry registry, Command.Builder<CommandSender> root, CommandsConfig cfg) {
        if (cfg.staticCmdEnabled()) {
            registerStatic(registry, root);
        }
        if (cfg.proxyCmdEnabled()) {
            registerProxy(registry, root);
        }
        if (cfg.varEnabled()) {
            registerVariables(registry, root);
        }
    }

    private void registerStatic(CommandRegistry registry, Command.Builder<CommandSender> root) {
        registry.registerCommand(root.literal("static")
                .literal("list")
                .commandDescription(Description.of("List configured static placeholders."))
                .permission(Permissions.MODULES)
                .optional("page", IntegerParser.integerParser(1))
                .handler(this::handleStaticList));

        registry.registerCommand(root.literal("static")
                .literal("set")
                .commandDescription(Description.of("Create or update a static placeholder in placeholders.yml."))
                .permission(Permissions.MODULE_TOGGLE)
                .required("key", StringParser.stringParser(), support.staticKeySuggestions())
                .required("value", StringParser.greedyStringParser())
                .handler(this::handleStaticSet));

        registry.registerCommand(root.literal("static")
                .literal("remove")
                .commandDescription(Description.of("Remove a static placeholder from placeholders.yml."))
                .permission(Permissions.MODULE_TOGGLE)
                .required("key", StringParser.stringParser(), support.staticKeySuggestions())
                .handler(this::handleStaticRemove));
    }

    private void registerProxy(CommandRegistry registry, Command.Builder<CommandSender> root) {
        registry.registerCommand(root.literal("proxy")
                .literal("list")
                .commandDescription(Description.of("List configured proxy aliases."))
                .permission(Permissions.MODULES)
                .optional("page", IntegerParser.integerParser(1))
                .handler(this::handleProxyList));

        registry.registerCommand(root.literal("proxy")
                .literal("set")
                .commandDescription(Description.of("Create or update a proxy alias in placeholders.yml."))
                .permission(Permissions.MODULE_TOGGLE)
                .required("alias", StringParser.stringParser(), support.proxyAliasSuggestions())
                .required("target", StringParser.quotedStringParser())
                .optional("fallback", StringParser.greedyStringParser())
                .handler(this::handleProxySet));

        registry.registerCommand(root.literal("proxy")
                .literal("remove")
                .commandDescription(Description.of("Remove a proxy alias from placeholders.yml."))
                .permission(Permissions.MODULE_TOGGLE)
                .required("alias", StringParser.stringParser(), support.proxyAliasSuggestions())
                .handler(this::handleProxyRemove));
    }

    private void registerVariables(CommandRegistry registry, Command.Builder<CommandSender> root) {
        Command.Builder<CommandSender> varGlobal = root.literal("var").literal("global").permission(Permissions.VAR);
        registry.registerCommand(varGlobal.literal("list")
                .commandDescription(Description.of("List all global runtime variables."))
                .optional("page", IntegerParser.integerParser(1))
                .handler(this::handleVarGlobalList));
        registry.registerCommand(varGlobal.literal("get")
                .commandDescription(Description.of("Get a global runtime variable value."))
                .required("key", StringParser.stringParser(), support.globalVarSuggestions())
                .handler(this::handleVarGlobalGet));
        registry.registerCommand(varGlobal.literal("set")
                .commandDescription(Description.of("Set a global runtime variable with optional TTL (e.g. 10m, 1h)."))
                .required("key", StringParser.stringParser(), support.globalVarSuggestions())
                .required("value", StringParser.quotedStringParser())
                .optional("ttl", StringParser.stringParser(), support.ttlSuggestions())
                .handler(this::handleVarGlobalSet));
        registry.registerCommand(varGlobal.literal("inc")
                .commandDescription(Description.of("Increment a numeric global runtime variable."))
                .required("key", StringParser.stringParser(), support.globalVarSuggestions())
                .optional("delta", DoubleParser.doubleParser(), support.deltaSuggestions())
                .handler(this::handleVarGlobalInc));
        registry.registerCommand(varGlobal.literal("toggle")
                .commandDescription(Description.of("Toggle a boolean global runtime variable (true/false)."))
                .required("key", StringParser.stringParser(), support.globalVarSuggestions())
                .handler(this::handleVarGlobalToggle));
        registry.registerCommand(varGlobal.literal("del")
                .commandDescription(Description.of("Delete a global runtime variable."))
                .required("key", StringParser.stringParser(), support.globalVarSuggestions())
                .handler(this::handleVarGlobalDel));
        registry.registerCommand(varGlobal.literal("clear")
                .commandDescription(Description.of("Clear all global runtime variables."))
                .handler(this::handleVarGlobalClear));

        Command.Builder<CommandSender> varPlayer = root.literal("var").literal("player")
                .required("target", StringParser.stringParser(), support.onlinePlayerSuggestions())
                .permission(Permissions.VAR);
        registry.registerCommand(varPlayer.literal("list")
                .commandDescription(Description.of("List runtime variables for a player."))
                .optional("page", IntegerParser.integerParser(1))
                .handler(this::handleVarPlayerList));
        registry.registerCommand(varPlayer.literal("get")
                .commandDescription(Description.of("Get a player's runtime variable value."))
                .required("key", StringParser.stringParser(), support.playerVarKeySuggestions())
                .handler(this::handleVarPlayerGet));
        registry.registerCommand(varPlayer.literal("set")
                .commandDescription(Description.of("Set a player's runtime variable with optional TTL."))
                .required("key", StringParser.stringParser(), support.playerVarKeySuggestions())
                .required("value", StringParser.quotedStringParser())
                .optional("ttl", StringParser.stringParser(), support.ttlSuggestions())
                .handler(this::handleVarPlayerSet));
        registry.registerCommand(varPlayer.literal("inc")
                .commandDescription(Description.of("Increment a player's numeric runtime variable."))
                .required("key", StringParser.stringParser(), support.playerVarKeySuggestions())
                .optional("delta", DoubleParser.doubleParser(), support.deltaSuggestions())
                .handler(this::handleVarPlayerInc));
        registry.registerCommand(varPlayer.literal("toggle")
                .commandDescription(Description.of("Toggle a boolean runtime variable (true/false) for a player."))
                .required("key", StringParser.stringParser(), support.playerVarKeySuggestions())
                .handler(this::handleVarPlayerToggle));
        registry.registerCommand(varPlayer.literal("del")
                .commandDescription(Description.of("Delete a player's runtime variable."))
                .required("key", StringParser.stringParser(), support.playerVarKeySuggestions())
                .handler(this::handleVarPlayerDel));
        registry.registerCommand(varPlayer.literal("clear")
                .commandDescription(Description.of("Clear all runtime variables for a player."))
                .handler(this::handleVarPlayerClear));
    }

    private void handleStaticList(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        CommandsConfig cfg = core.commandsConfig();
        Messages messages = core.messages();
        String locale = AddonMessages.resolveLocale(core, sender);
        Messages.TemplateText root = support.rootToken();
        boolean canEdit = sender.hasPermission(Permissions.MODULE_TOGGLE);

        ConfigView entries = core.placeholdersConfig().moduleSection("static").getSection("entries");
        List<String> keys = entries != null ? new ArrayList<>(entries.keys()) : List.of();
        if (keys.isEmpty()) {
            AddonMessages.send(core, sender, "static.list.empty");
            return;
        }
        Paginator.Page<String> page = Paginator.paginate(keys, support.requestedPage(context), cfg.perPage("static"));
        if (!page.isValid()) {
            AddonMessages.send(core, sender, "list.null-page");
            return;
        }
        String entryKey = canEdit ? "static.list.entry" : "static.list.entry-readonly";
        List<AddonMessages.Line> lines = new ArrayList<>();
        lines.add(new AddonMessages.Line("static.list.header", Map.of("count", page.totalItems())));
        for (String k : page.items()) {
            ConfigView loc = entries.getDirectSection(k);
            String val = (loc != null && !loc.keys().isEmpty())
                    ? messages.raw(locale, "static.list.locales").replace("<locales>", String.join(", ", loc.keys()))
                    : entries.getDirectString(k, "");
            lines.add(new AddonMessages.Line(entryKey, Map.of(
                    "root", root,
                    "key", new Messages.TemplateText(k),
                    "value", val
            )));
        }
        lines.add(support.footerLine("/" + cfg.displayName() + " static list", page));
        AddonMessages.sendLines(core, sender, lines);
    }

    private void handleStaticSet(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String key = context.get("key");
        String value = context.get("value");
        plugin.setStaticEntry(key, value,
                () -> {
                    if (support.isSenderAvailable(sender)) {
                        AddonMessages.send(core, sender, "static.set", Map.of(
                                "placeholder", "%" + core.config().placeholderIdentifier() + "_" + key.toLowerCase(Locale.ROOT) + "%",
                                "value", value
                        ));
                    }
                },
                () -> {
                    if (support.isSenderAvailable(sender)) AddonMessages.send(core, sender, "command.error");
                });
    }

    private void handleStaticRemove(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String key = context.get("key");
        ConfigView entries = core.placeholdersConfig().moduleSection("static").getSection("entries");
        if (entries == null || entries.keys().stream().noneMatch(k -> k.equalsIgnoreCase(key))) {
            AddonMessages.send(core, sender, "static.not-found", Map.of("key", key));
            return;
        }
        plugin.removeStaticEntry(key,
                () -> {
                    if (support.isSenderAvailable(sender)) AddonMessages.send(core, sender, "static.removed", Map.of("key", key));
                },
                () -> {
                    if (support.isSenderAvailable(sender)) AddonMessages.send(core, sender, "command.error");
                });
    }

    private void handleProxyList(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        CommandsConfig cfg = core.commandsConfig();
        Messages.TemplateText root = support.rootToken();
        boolean canEdit = sender.hasPermission(Permissions.MODULE_TOGGLE);

        ConfigView entries = core.placeholdersConfig().moduleSection("proxy").getSection("entries");
        List<String> aliases = entries != null ? new ArrayList<>(entries.keys()) : List.of();
        if (aliases.isEmpty()) {
            AddonMessages.send(core, sender, "proxy.list.empty");
            return;
        }
        Paginator.Page<String> page = Paginator.paginate(aliases, support.requestedPage(context), cfg.perPage("proxy"));
        if (!page.isValid()) {
            AddonMessages.send(core, sender, "list.null-page");
            return;
        }
        String entryKey = canEdit ? "proxy.list.entry" : "proxy.list.entry-readonly";
        List<AddonMessages.Line> lines = new ArrayList<>();
        lines.add(new AddonMessages.Line("proxy.list.header", Map.of("count", page.totalItems())));
        for (String alias : page.items()) {
            ConfigView entry = entries.getDirectSection(alias);
            String target = entry != null ? entry.getString("target", "") : "";
            lines.add(new AddonMessages.Line(entryKey, Map.of(
                    "root", root,
                    "alias", new Messages.TemplateText(alias),
                    "target", target
            )));
        }
        lines.add(support.footerLine("/" + cfg.displayName() + " proxy list", page));
        AddonMessages.sendLines(core, sender, lines);
    }

    private void handleProxySet(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String alias = context.get("alias");
        String target = context.get("target");
        String fallback = context.getOrDefault("fallback", null);
        plugin.setProxyEntry(alias, target, fallback,
                () -> {
                    if (support.isSenderAvailable(sender)) {
                        AddonMessages.send(core, sender, "proxy.set", Map.of(
                                "placeholder", "%" + core.config().placeholderIdentifier() + "_" + alias.toLowerCase(Locale.ROOT) + "%",
                                "target", target
                        ));
                    }
                },
                () -> {
                    if (support.isSenderAvailable(sender)) AddonMessages.send(core, sender, "command.error");
                });
    }

    private void handleProxyRemove(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String alias = context.get("alias");
        ConfigView entries = core.placeholdersConfig().moduleSection("proxy").getSection("entries");
        if (entries == null || entries.keys().stream().noneMatch(k -> k.equalsIgnoreCase(alias))) {
            AddonMessages.send(core, sender, "proxy.not-found", Map.of("alias", alias));
            return;
        }
        plugin.removeProxyEntry(alias,
                () -> {
                    if (support.isSenderAvailable(sender)) AddonMessages.send(core, sender, "proxy.removed", Map.of("alias", alias));
                },
                () -> {
                    if (support.isSenderAvailable(sender)) AddonMessages.send(core, sender, "command.error");
                });
    }

    private void handleVarGlobalList(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        CommandsConfig cfg = core.commandsConfig();
        String scope = globalScopeLabel(sender);
        List<Map.Entry<String, VariableStore.VarEntry>> entries = new ArrayList<>(core.variableStore().listGlobalEntries().entrySet());
        sendVarList(sender, scope, entries, support.requestedPage(context), cfg.perPage("var"),
                "/" + cfg.displayName() + " var global list",
                key -> "var global del " + key,
                key -> "parse var_" + key);
    }

    private void handleVarGlobalGet(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String scope = globalScopeLabel(sender);
        String key = context.get("key");
        String val = core.variableStore().getGlobal(key);
        AddonMessages.send(core, sender, val == null ? "var.unset" : "var.value",
                val == null ? Map.of("scope", scope, "key", key) : Map.of("scope", scope, "key", key, "value", val));
    }

    private void handleVarGlobalSet(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String scope = globalScopeLabel(sender);
        String key = context.get("key");
        String value = context.get("value");
        String rawTtl = context.getOrDefault("ttl", null);
        OptionalLong parsedTtl = VariableStore.parseTtlMillisStrict(rawTtl);
        if (parsedTtl.isEmpty()) {
            AddonMessages.send(core, sender, "var.invalid-ttl", Map.of("ttl", rawTtl != null ? rawTtl : ""));
            return;
        }
        core.api().setGlobalVariable(key, value, parsedTtl.getAsLong());
        AddonMessages.send(core, sender, "var.set", Map.of("scope", scope, "key", key, "value", value));
    }

    private void handleVarGlobalInc(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String scope = globalScopeLabel(sender);
        String key = context.get("key");
        Double rawDelta = context.getOrDefault("delta", null);
        double delta = rawDelta != null ? rawDelta : 1.0;
        double next = core.variableStore().incrementGlobal(key, delta, 0L);
        core.moduleController().invalidateModule("variables");
        String display = core.variableStore().getGlobal(key);
        AddonMessages.send(core, sender, "var.set",
                Map.of("scope", scope, "key", key, "value", display != null ? display : String.valueOf(next)));
    }

    private void handleVarGlobalToggle(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String scope = globalScopeLabel(sender);
        String key = context.get("key");
        boolean next = core.variableStore().toggleGlobal(key, 0L);
        core.moduleController().invalidateModule("variables");
        AddonMessages.send(core, sender, "var.set",
                Map.of("scope", scope, "key", key, "value", String.valueOf(next)));
    }

    private void handleVarGlobalDel(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String scope = globalScopeLabel(sender);
        String key = context.get("key");
        boolean removed = core.api().deleteGlobalVariable(key);
        AddonMessages.send(core, sender, removed ? "var.deleted" : "var.unset", Map.of("scope", scope, "key", key));
    }

    private void handleVarGlobalClear(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String scope = globalScopeLabel(sender);
        int count = core.variableStore().clearGlobal();
        if (count > 0) core.moduleController().invalidateModule("variables");
        AddonMessages.send(core, sender, "var.cleared", Map.of("scope", scope, "count", count));
    }

    private void handleVarPlayerList(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        OfflinePlayer target = resolveVarTarget(sender, context.get("target"));
        if (target == null) return;
        CommandsConfig cfg = core.commandsConfig();
        String label = playerLabel(target);
        List<Map.Entry<String, VariableStore.VarEntry>> entries = new ArrayList<>(core.variableStore().listPlayerEntries(target.getUniqueId()).entrySet());
        sendVarList(sender, label, entries, support.requestedPage(context), cfg.perPage("var"),
                "/" + cfg.displayName() + " var player " + label + " list",
                key -> "var player " + label + " del " + key,
                key -> "parse pvar_" + key + " " + label);
    }

    private void handleVarPlayerGet(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        OfflinePlayer target = resolveVarTarget(sender, context.get("target"));
        if (target == null) return;
        String label = playerLabel(target);
        String key = context.get("key");
        String val = core.variableStore().getPlayer(target.getUniqueId(), key);
        AddonMessages.send(core, sender, val == null ? "var.unset" : "var.value",
                val == null ? Map.of("scope", label, "key", key) : Map.of("scope", label, "key", key, "value", val));
    }

    private void handleVarPlayerSet(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        OfflinePlayer target = resolveVarTarget(sender, context.get("target"));
        if (target == null) return;
        String key = context.get("key");
        String value = context.get("value");
        String rawTtl = context.getOrDefault("ttl", null);
        OptionalLong parsedTtl = VariableStore.parseTtlMillisStrict(rawTtl);
        if (parsedTtl.isEmpty()) {
            AddonMessages.send(core, sender, "var.invalid-ttl", Map.of("ttl", rawTtl != null ? rawTtl : ""));
            return;
        }
        core.api().setPlayerVariable(target.getUniqueId(), key, value, parsedTtl.getAsLong());
        AddonMessages.send(core, sender, "var.set", Map.of("scope", playerLabel(target), "key", key, "value", value));
    }

    private void handleVarPlayerInc(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        OfflinePlayer target = resolveVarTarget(sender, context.get("target"));
        if (target == null) return;
        String key = context.get("key");
        Double rawDelta = context.getOrDefault("delta", null);
        double delta = rawDelta != null ? rawDelta : 1.0;
        double next = core.variableStore().incrementPlayer(target.getUniqueId(), key, delta, 0L);
        core.moduleController().invalidatePlayer(target.getUniqueId());
        core.moduleController().invalidateModule("variables");
        String display = core.variableStore().getPlayer(target.getUniqueId(), key);
        AddonMessages.send(core, sender, "var.set",
                Map.of("scope", playerLabel(target), "key", key, "value", display != null ? display : String.valueOf(next)));
    }

    private void handleVarPlayerToggle(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        OfflinePlayer target = resolveVarTarget(sender, context.get("target"));
        if (target == null) return;
        String key = context.get("key");
        boolean next = core.variableStore().togglePlayer(target.getUniqueId(), key, 0L);
        core.moduleController().invalidateModule("variables");
        core.moduleController().invalidatePlayer(target.getUniqueId());
        AddonMessages.send(core, sender, "var.set",
                Map.of("scope", playerLabel(target), "key", key, "value", String.valueOf(next)));
    }

    private void handleVarPlayerDel(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        OfflinePlayer target = resolveVarTarget(sender, context.get("target"));
        if (target == null) return;
        String key = context.get("key");
        boolean removed = core.api().deletePlayerVariable(target.getUniqueId(), key);
        AddonMessages.send(core, sender, removed ? "var.deleted" : "var.unset", Map.of("scope", playerLabel(target), "key", key));
    }

    private void handleVarPlayerClear(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        OfflinePlayer target = resolveVarTarget(sender, context.get("target"));
        if (target == null) return;
        int count = core.variableStore().clearPlayer(target.getUniqueId());
        if (count > 0) {
            core.moduleController().invalidateModule("variables");
            core.moduleController().invalidatePlayer(target.getUniqueId());
        }
        AddonMessages.send(core, sender, "var.cleared", Map.of("scope", playerLabel(target), "count", count));
    }

    private void sendVarList(CommandSender sender, String scope, List<Map.Entry<String, VariableStore.VarEntry>> entries,
                             int requestedPage, int perPage, String baseCmd,
                             java.util.function.UnaryOperator<String> delCmdFactory,
                             java.util.function.UnaryOperator<String> parseCmdFactory) {
        if (entries.isEmpty()) {
            AddonMessages.send(core, sender, "var.list.empty");
            return;
        }
        Paginator.Page<Map.Entry<String, VariableStore.VarEntry>> page = Paginator.paginate(entries, requestedPage, perPage);
        if (!page.isValid()) {
            AddonMessages.send(core, sender, "list.null-page");
            return;
        }
        String locale = AddonMessages.resolveLocale(core, sender);
        Messages messages = core.messages();
        long now = System.currentTimeMillis();
        Messages.TemplateText root = support.rootToken();
        List<AddonMessages.Line> lines = new ArrayList<>();
        lines.add(new AddonMessages.Line("var.list.header", Map.of("scope", scope, "count", page.totalItems())));
        for (Map.Entry<String, VariableStore.VarEntry> e : page.items()) {
            VariableStore.VarEntry var = e.getValue();
            String valueText = var.value();
            if (var.expiresAtMillis() > now) {
                long remSec = Math.max(1L, (var.expiresAtMillis() - now + 999L) / 1000L);
                String ttlText = TimeFormatter.formatDurationSeconds(remSec, messages, locale);
                valueText = valueText + " " + messages.raw(locale, "var.ttl-suffix").replace("<ttl>", ttlText);
            }
            lines.add(new AddonMessages.Line("var.list.entry", Map.of(
                    "root", root,
                    "del_cmd", new Messages.TemplateText(delCmdFactory.apply(e.getKey())),
                    "parse_cmd", new Messages.TemplateText(parseCmdFactory.apply(e.getKey())),
                    "key", new Messages.TemplateText(e.getKey()),
                    "value", valueText
            )));
        }
        lines.add(support.footerLine(baseCmd, page));
        AddonMessages.sendLines(core, sender, lines);
    }

    private String globalScopeLabel(CommandSender sender) {
        return core.messages().raw(AddonMessages.resolveLocale(core, sender), "var.scope.global");
    }

    private OfflinePlayer resolveVarTarget(CommandSender sender, String targetName) {
        OfflinePlayer target = support.resolveOfflineOrOnlinePlayer(targetName);
        if (target == null) {
            AddonMessages.send(core, sender, "parse.player-not-found", Map.of("player", targetName));
        }
        return target;
    }

    private static String playerLabel(OfflinePlayer target) {
        return target.getName() != null ? target.getName() : target.getUniqueId().toString();
    }
}
