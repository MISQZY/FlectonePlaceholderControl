package org.misqzy.flectoneplaceholdercontrol.bukkit.command.admin;

import lombok.RequiredArgsConstructor;
import org.bukkit.command.CommandSender;
import org.incendo.cloud.Command;
import org.incendo.cloud.context.CommandContext;
import org.incendo.cloud.description.Description;
import org.incendo.cloud.parser.standard.IntegerParser;
import org.incendo.cloud.parser.standard.StringParser;
import org.misqzy.flectoneplaceholdercontrol.bukkit.AddonMessages;
import org.misqzy.flectoneplaceholdercontrol.bukkit.FlectonePlaceholderControlPlugin;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.CommandRegistry;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.Permissions;
import org.misqzy.flectoneplaceholdercontrol.common.config.CommandsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.module.ModuleMetrics;
import org.misqzy.flectoneplaceholdercontrol.common.module.ModuleStatus;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.util.Paginator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Module management commands: {@code modules [page]} and
 * {@code module enable|disable|info|key|set}.
 */
@RequiredArgsConstructor
public final class ModuleAdminCommands {

    private final FlectonePlaceholderControlPlugin plugin;
    private final FlectonePlaceholderCore core;
    private final CommandSupport support;

    public void register(CommandRegistry registry, Command.Builder<CommandSender> root, CommandsConfig cfg) {
        if (cfg.modulesEnabled()) {
            registry.registerCommand(root.literal("modules")
                    .commandDescription(Description.of("Show all placeholder modules and their current enabled state."))
                    .permission(Permissions.MODULES)
                    .optional("page", IntegerParser.integerParser(1))
                    .handler(this::handleModules));
        }

        if (cfg.moduleToggleEnabled()) {
            registry.registerCommand(root.literal("module")
                    .literal("enable")
                    .commandDescription(Description.of("Enable a placeholder module and persist to placeholders.yml."))
                    .permission(Permissions.MODULE_TOGGLE)
                    .required("id", StringParser.stringParser(), support.moduleIdSuggestions(false))
                    .handler(ctx -> handleModuleToggle(ctx, true)));

            registry.registerCommand(root.literal("module")
                    .literal("disable")
                    .commandDescription(Description.of("Disable a placeholder module and persist to placeholders.yml."))
                    .permission(Permissions.MODULE_TOGGLE)
                    .required("id", StringParser.stringParser(), support.moduleIdSuggestions(true))
                    .handler(ctx -> handleModuleToggle(ctx, false)));

            registry.registerCommand(root.literal("module")
                    .literal("info")
                    .commandDescription(Description.of("Inspect placeholders, cache TTL, permissions, and metrics of a module."))
                    .permission(Permissions.MODULES)
                    .required("id", StringParser.stringParser(), support.moduleIdSuggestions(null))
                    .optional("page", IntegerParser.integerParser(1))
                    .handler(this::handleModuleInfo));

            registry.registerCommand(root.literal("module")
                    .literal("key")
                    .literal("disable")
                    .commandDescription(Description.of("Disable a single placeholder key or prefix on a module."))
                    .permission(Permissions.MODULE_TOGGLE)
                    .required("id", StringParser.stringParser(), support.moduleIdSuggestions(null))
                    .required("key", StringParser.stringParser(), support.moduleEnabledKeySuggestions())
                    .handler(ctx -> handleModuleKeyToggle(ctx, true)));

            registry.registerCommand(root.literal("module")
                    .literal("key")
                    .literal("enable")
                    .commandDescription(Description.of("Re-enable a previously disabled placeholder key or prefix on a module."))
                    .permission(Permissions.MODULE_TOGGLE)
                    .required("id", StringParser.stringParser(), support.moduleIdSuggestions(null))
                    .required("key", StringParser.stringParser(), support.moduleDisabledKeySuggestions())
                    .handler(ctx -> handleModuleKeyToggle(ctx, false)));

            registry.registerCommand(root.literal("module")
                    .literal("set")
                    .commandDescription(Description.of("Update a module property (ttl, parse-papi, permission, viewer-permission, no-permission-value)."))
                    .permission(Permissions.MODULE_TOGGLE)
                    .required("id", StringParser.stringParser(), support.moduleIdSuggestions(null))
                    .required("property", StringParser.stringParser(), support.modulePropertySuggestions())
                    .required("value", StringParser.greedyStringParser(), support.modulePropertyValueSuggestions())
                    .handler(this::handleModuleSetProperty));
        }
    }

    private void handleModules(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String locale = AddonMessages.resolveLocale(core, sender);
        Messages messages = core.messages();
        CommandsConfig cfg = core.commandsConfig();
        Messages.TemplateText root = support.rootToken();
        boolean canToggle = sender.hasPermission(Permissions.MODULE_TOGGLE);

        List<Map.Entry<String, PlaceholderModule>> all = new ArrayList<>(core.moduleController().allModules().entrySet());
        if (all.isEmpty()) {
            AddonMessages.send(core, sender, "modules.empty");
            return;
        }
        Paginator.Page<Map.Entry<String, PlaceholderModule>> page = Paginator.paginate(all, support.requestedPage(context), cfg.perPage("modules"));
        if (!page.isValid()) {
            AddonMessages.send(core, sender, "list.null-page");
            return;
        }

        List<AddonMessages.Line> lines = new ArrayList<>();
        lines.add(new AddonMessages.Line("modules.header", Map.of(
                "identifier", core.config().placeholderIdentifier(),
                "count", page.totalItems()
        )));

        for (Map.Entry<String, PlaceholderModule> entry : page.items()) {
            String id = entry.getKey();
            PlaceholderModule module = entry.getValue();
            ModuleStatus status = core.moduleController().statusOf(id);
            boolean enabled = status == ModuleStatus.ENABLED;
            String statusLabel = messages.raw(locale, "status.module." + status.name().toLowerCase(Locale.ROOT));
            String localizedDesc = messages.rawOrNull(locale, module.descriptionKey());
            String description = localizedDesc != null ? localizedDesc : module.descriptionKey();
            Set<String> disabledKeys = core.placeholdersConfig().disabledPlaceholders(id);
            int totalPlaceholders = support.countActivePlaceholders(module, disabledKeys);

            if (canToggle) {
                lines.add(new AddonMessages.Line("modules.entry", Map.of(
                        "root", root,
                        "id", new Messages.TemplateText(id),
                        "toggle_action", new Messages.TemplateText(enabled ? "disable" : "enable"),
                        "toggle_label", support.toggleActionLabel(messages, locale, !enabled),
                        "state_icon", support.stateIcon(messages, locale, enabled),
                        "status", new Messages.RawMarkup(statusLabel),
                        "description", description,
                        "count", totalPlaceholders
                )));
            } else {
                lines.add(new AddonMessages.Line("modules.entry-readonly", Map.of(
                        "root", root,
                        "id", new Messages.TemplateText(id),
                        "state_icon", support.stateIcon(messages, locale, enabled),
                        "status", new Messages.RawMarkup(statusLabel),
                        "description", description,
                        "count", totalPlaceholders
                )));
            }
        }

        lines.add(support.footerLine("/" + cfg.displayName() + " modules", page));
        AddonMessages.sendLines(core, sender, lines);
    }

    private void handleModuleToggle(CommandContext<CommandSender> context, boolean enable) {
        CommandSender sender = context.sender();
        String rawId = context.get("id");
        String id = rawId.toLowerCase(Locale.ROOT);

        if (!core.moduleController().allModules().containsKey(id)) {
            AddonMessages.send(core, sender, "module.toggle.unknown", Map.of("id", rawId));
            return;
        }

        plugin.setModuleEnabled(
                id,
                enable,
                () -> {
                    if (!support.isSenderAvailable(sender)) return;
                    String locale = AddonMessages.resolveLocale(core, sender);
                    ModuleStatus status = core.moduleController().statusOf(id);
                    String statusLabel = core.messages().raw(locale, "status.module." + status.name().toLowerCase(Locale.ROOT));
                    AddonMessages.send(core, sender, enable ? "module.toggle.enabled" : "module.toggle.disabled", Map.of(
                            "id", id,
                            "status", new Messages.RawMarkup(statusLabel)
                    ));
                },
                () -> {
                    if (support.isSenderAvailable(sender)) AddonMessages.send(core, sender, "module.toggle.failed", Map.of("id", id));
                }
        );
    }

    private void handleModuleInfo(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String rawId = context.get("id");
        String id = rawId.toLowerCase(Locale.ROOT);
        PlaceholderModule module = core.moduleController().allModules().get(id);
        if (module == null) {
            AddonMessages.send(core, sender, "module.toggle.unknown", Map.of("id", rawId));
            return;
        }

        String locale = AddonMessages.resolveLocale(core, sender);
        Messages messages = core.messages();
        ModuleStatus status = core.moduleController().statusOf(id);
        String statusLabel = messages.raw(locale, "status.module." + status.name().toLowerCase(Locale.ROOT));
        String identifier = core.config().placeholderIdentifier();
        Messages.TemplateText root = support.rootToken();

        long ttl = core.placeholdersConfig().cacheTtlMillis(id);
        boolean parsePapi = core.placeholdersConfig().parsePapi(id);
        String permission = core.placeholdersConfig().modulePermission(id);
        String viewerPerm = core.placeholdersConfig().moduleViewerPermission(id);
        String noPermVal = core.placeholdersConfig().moduleNoPermissionValue(id);
        Set<String> disabledKeys = core.placeholdersConfig().disabledPlaceholders(id);
        ModuleMetrics.Snapshot snap = core.moduleController().metricsOf(id);

        List<AddonMessages.Line> placeholderLines = new ArrayList<>();
        for (String key : module.documentedPlaceholders()) {
            if (support.isDisabledBySet(key, disabledKeys)) continue;
            boolean template = CommandSupport.isTemplateKey(key);
            placeholderLines.add(new AddonMessages.Line(
                    template ? "module.info.placeholder-template" : "module.info.placeholder",
                    Map.of(
                            "root", root,
                            "placeholder", new Messages.TemplateText("%" + identifier + "_" + key + "%"),
                            "key", new Messages.TemplateText(CommandSupport.suggestKeyPrefix(key))
                    )
            ));
        }
        for (String relKey : module.relationalKeys()) {
            if (support.isDisabledBySet(relKey, disabledKeys)) continue;
            placeholderLines.add(new AddonMessages.Line("module.info.relational", Map.of(
                    "root", root,
                    "placeholder", new Messages.TemplateText("%rel_" + identifier + "_" + relKey + "%"),
                    "key", new Messages.TemplateText(CommandSupport.suggestKeyPrefix(relKey))
            )));
        }
        for (String relPrefix : module.relationalPrefixes()) {
            if (support.isDisabledBySet(relPrefix, disabledKeys)) continue;
            placeholderLines.add(new AddonMessages.Line("module.info.relational", Map.of(
                    "root", root,
                    "placeholder", new Messages.TemplateText("%rel_" + identifier + "_" + relPrefix + "<args>%"),
                    "key", new Messages.TemplateText(CommandSupport.suggestKeyPrefix(relPrefix))
            )));
        }

        CommandsConfig cmdCfg = core.commandsConfig();
        Paginator.Page<AddonMessages.Line> page = Paginator.paginate(placeholderLines, support.requestedPage(context), cmdCfg.perPage("module"));
        if (!placeholderLines.isEmpty() && !page.isValid()) {
            AddonMessages.send(core, sender, "list.null-page");
            return;
        }

        boolean enabled = status == ModuleStatus.ENABLED;
        boolean canToggle = sender.hasPermission(Permissions.MODULE_TOGGLE);
        List<AddonMessages.Line> lines = new ArrayList<>();
        if (canToggle) {
            lines.add(new AddonMessages.Line("module.info.header", Map.of(
                    "root", root,
                    "id", new Messages.TemplateText(id),
                    "state_icon", support.stateIcon(messages, locale, enabled),
                    "toggle_action", new Messages.TemplateText(enabled ? "disable" : "enable"),
                    "toggle_label", support.toggleActionLabel(messages, locale, !enabled),
                    "status", new Messages.RawMarkup(statusLabel),
                    "count", placeholderLines.size()
            )));
        } else {
            lines.add(new AddonMessages.Line("module.info.header-readonly", Map.of(
                    "id", id,
                    "state_icon", support.stateIcon(messages, locale, enabled),
                    "status", new Messages.RawMarkup(statusLabel),
                    "count", placeholderLines.size()
            )));
        }
        lines.add(new AddonMessages.Line("module.info.settings", Map.of(
                "root", root,
                "id", new Messages.TemplateText(id),
                "ttl", ttl,
                "parse_papi", support.boolLabel(messages, locale, parsePapi),
                "permission", permission.isEmpty() ? "-" : permission,
                "calls", snap.calls()
        )));
        if (!viewerPerm.isEmpty() || !noPermVal.isEmpty()) {
            lines.add(new AddonMessages.Line("module.info.perms", Map.of(
                    "viewer_permission", viewerPerm.isEmpty() ? "-" : viewerPerm,
                    "no_perm_value", noPermVal.isEmpty() ? "\"\"" : noPermVal
            )));
        }
        if (!disabledKeys.isEmpty()) {
            lines.add(new AddonMessages.Line("module.info.disabled", Map.of(
                    "keys", String.join(", ", disabledKeys)
            )));
        }
        lines.addAll(page.items());
        if (!placeholderLines.isEmpty()) {
            lines.add(support.footerLine("/" + cmdCfg.displayName() + " module info " + id, page));
        }

        AddonMessages.sendLines(core, sender, lines);
    }

    private void handleModuleKeyToggle(CommandContext<CommandSender> context, boolean disable) {
        CommandSender sender = context.sender();
        String rawId = context.get("id");
        String id = rawId.toLowerCase(Locale.ROOT);
        String key = support.normalizeKeyInput(context.get("key"), false);
        if (!core.moduleController().allModules().containsKey(id)) {
            AddonMessages.send(core, sender, "module.toggle.unknown", Map.of("id", rawId));
            return;
        }
        plugin.setDisabledPlaceholder(id, key, disable,
                () -> {
                    if (support.isSenderAvailable(sender)) {
                        AddonMessages.send(core, sender, disable ? "module.key.disabled" : "module.key.enabled",
                                Map.of("id", id, "key", key));
                    }
                },
                () -> {
                    if (support.isSenderAvailable(sender)) AddonMessages.send(core, sender, "module.toggle.failed", Map.of("id", id));
                });
    }

    private void handleModuleSetProperty(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String rawId = context.get("id");
        String id = rawId.toLowerCase(Locale.ROOT);
        String property = context.get("property");
        String value = context.get("value");
        if (!core.moduleController().allModules().containsKey(id)) {
            AddonMessages.send(core, sender, "module.toggle.unknown", Map.of("id", rawId));
            return;
        }
        plugin.setModuleProperty(id, property, value,
                () -> {
                    if (support.isSenderAvailable(sender)) {
                        AddonMessages.send(core, sender, "module.property.updated",
                                Map.of("id", id, "property", property, "value", value));
                    }
                },
                () -> {
                    if (support.isSenderAvailable(sender)) {
                        AddonMessages.send(core, sender, "module.property.invalid",
                                Map.of("id", id, "property", property, "value", value));
                    }
                });
    }
}
