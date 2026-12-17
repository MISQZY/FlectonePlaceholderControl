package org.misqzy.flectoneplaceholdercontrol.bukkit.command.admin;

import lombok.RequiredArgsConstructor;
import org.bukkit.command.CommandSender;
import org.incendo.cloud.Command;
import org.incendo.cloud.context.CommandContext;
import org.incendo.cloud.description.Description;
import org.incendo.cloud.parser.standard.IntegerParser;
import org.incendo.cloud.parser.standard.StringParser;
import org.misqzy.flectoneplaceholdercontrol.api.extension.ExtensionInfo;
import org.misqzy.flectoneplaceholdercontrol.bukkit.AddonMessages;
import org.misqzy.flectoneplaceholdercontrol.bukkit.FlectonePlaceholderControlPlugin;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.CommandRegistry;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.Permissions;
import org.misqzy.flectoneplaceholdercontrol.bukkit.config.IntegrationsConfigWriter;
import org.misqzy.flectoneplaceholdercontrol.common.config.CommandsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.IntegrationsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.integration.IntegrationStatus;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.lang.TimeFormatter;
import org.misqzy.flectoneplaceholdercontrol.common.util.Paginator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Integration and external extension JAR management commands:
 * {@code integrations [page]}, {@code integration enable|disable}, and
 * {@code extensions [page|reload|info]}.
 */
@RequiredArgsConstructor
public final class IntegrationExtensionCommands {

    private final FlectonePlaceholderControlPlugin plugin;
    private final FlectonePlaceholderCore core;
    private final CommandSupport support;

    public void register(CommandRegistry registry, Command.Builder<CommandSender> root, CommandsConfig cfg) {
        if (cfg.integrationsEnabled()) {
            registry.registerCommand(root.literal("integrations")
                    .commandDescription(Description.of("Show FlectonePulse and optional third-party integration states."))
                    .permission(Permissions.INTEGRATIONS)
                    .optional("page", IntegerParser.integerParser(1))
                    .handler(this::handleIntegrations));
        }

        if (cfg.integrationToggleEnabled()) {
            registry.registerCommand(root.literal("integration")
                    .literal("enable")
                    .commandDescription(Description.of("Enable an integration in integrations.yml and hot-reload."))
                    .permission(Permissions.INTEGRATION_TOGGLE)
                    .required("target", StringParser.stringParser(), support.integrationTargetSuggestions(false))
                    .handler(ctx -> handleIntegrationToggle(ctx, true)));

            registry.registerCommand(root.literal("integration")
                    .literal("disable")
                    .commandDescription(Description.of("Disable an integration in integrations.yml and hot-reload."))
                    .permission(Permissions.INTEGRATION_TOGGLE)
                    .required("target", StringParser.stringParser(), support.integrationTargetSuggestions(true))
                    .handler(ctx -> handleIntegrationToggle(ctx, false)));
        }

        if (cfg.extensionsEnabled()) {
            registry.registerCommand(root.literal("extensions")
                    .commandDescription(Description.of("Show all discovered extension JARs in extensions/."))
                    .permission(Permissions.EXTENSIONS)
                    .optional("page", IntegerParser.integerParser(1))
                    .handler(this::handleExtensions));

            registry.registerCommand(root.literal("extensions")
                    .literal("reload")
                    .commandDescription(Description.of("Unload and rescan all extension JARs in extensions/."))
                    .permission(Permissions.EXTENSIONS)
                    .handler(this::handleExtensionsReload));

            registry.registerCommand(root.literal("extensions")
                    .literal("info")
                    .commandDescription(Description.of("Show detailed information about a discovered extension JAR."))
                    .permission(Permissions.EXTENSIONS)
                    .required("id", StringParser.stringParser(), support.extensionIdSuggestions())
                    .handler(this::handleExtensionInfo));
        }
    }

    private void handleIntegrations(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String locale = AddonMessages.resolveLocale(core, sender);
        Messages messages = core.messages();
        IntegrationsConfig cfg = core.integrations();
        CommandsConfig cmdCfg = core.commandsConfig();
        Messages.TemplateText root = support.rootToken();
        boolean canToggle = sender.hasPermission(Permissions.INTEGRATION_TOGGLE);

        List<Map.Entry<String, IntegrationStatus>> external = new ArrayList<>();
        for (Map.Entry<String, IntegrationStatus> entry : core.integrationRegistry().statuses().entrySet()) {
            if (!"flectonepulse".equals(entry.getKey())) {
                external.add(entry);
            }
        }

        Paginator.Page<Map.Entry<String, IntegrationStatus>> page = Paginator.paginate(external, support.requestedPage(context), cmdCfg.perPage("integrations"));
        if (!external.isEmpty() && !page.isValid()) {
            AddonMessages.send(core, sender, "list.null-page");
            return;
        }

        List<AddonMessages.Line> lines = new ArrayList<>();
        lines.add(new AddonMessages.Line("integrations.header", Map.of("count", external.size() + 1)));
        if (canToggle) {
            lines.add(new AddonMessages.Line("integrations.flectonepulse", Map.ofEntries(
                    Map.entry("root", root),
                    Map.entry("enabled", support.boolLabel(messages, locale, cfg.flectonePulseEnabled())),
                    Map.entry("enabled_action", new Messages.TemplateText(cfg.flectonePulseEnabled() ? "disable" : "enable")),
                    Map.entry("enabled_label", support.toggleActionLabel(messages, locale, !cfg.flectonePulseEnabled())),
                    Map.entry("colors", support.boolLabel(messages, locale, cfg.flectonePulseColors())),
                    Map.entry("colors_action", new Messages.TemplateText(cfg.flectonePulseColors() ? "disable" : "enable")),
                    Map.entry("colors_label", support.toggleActionLabel(messages, locale, !cfg.flectonePulseColors())),
                    Map.entry("dispatch", support.boolLabel(messages, locale, cfg.flectonePulseMessageDispatch())),
                    Map.entry("dispatch_action", new Messages.TemplateText(cfg.flectonePulseMessageDispatch() ? "disable" : "enable")),
                    Map.entry("dispatch_label", support.toggleActionLabel(messages, locale, !cfg.flectonePulseMessageDispatch())),
                    Map.entry("sync", support.boolLabel(messages, locale, cfg.flectonePulseLifecycleSync())),
                    Map.entry("sync_action", new Messages.TemplateText(cfg.flectonePulseLifecycleSync() ? "disable" : "enable")),
                    Map.entry("sync_label", support.toggleActionLabel(messages, locale, !cfg.flectonePulseLifecycleSync())),
                    Map.entry("tags", support.boolLabel(messages, locale, cfg.flectonePulseNativeTags())),
                    Map.entry("tags_action", new Messages.TemplateText(cfg.flectonePulseNativeTags() ? "disable" : "enable")),
                    Map.entry("tags_label", support.toggleActionLabel(messages, locale, !cfg.flectonePulseNativeTags()))
            )));
        } else {
            lines.add(new AddonMessages.Line("integrations.flectonepulse-readonly", Map.of(
                    "enabled", support.boolLabel(messages, locale, cfg.flectonePulseEnabled()),
                    "colors", support.boolLabel(messages, locale, cfg.flectonePulseColors()),
                    "dispatch", support.boolLabel(messages, locale, cfg.flectonePulseMessageDispatch()),
                    "sync", support.boolLabel(messages, locale, cfg.flectonePulseLifecycleSync()),
                    "tags", support.boolLabel(messages, locale, cfg.flectonePulseNativeTags())
            )));
        }

        for (Map.Entry<String, IntegrationStatus> entry : page.items()) {
            String id = entry.getKey();
            boolean isOn = cfg.isExternalEnabled(id);
            boolean active = entry.getValue() == IntegrationStatus.ACTIVE;
            String statusLabel = messages.raw(locale, "status.integration." + entry.getValue().name().toLowerCase(Locale.ROOT));
            if (canToggle) {
                lines.add(new AddonMessages.Line("integrations.entry", Map.of(
                        "root", root,
                        "id", new Messages.TemplateText(id),
                        "toggle_action", new Messages.TemplateText(isOn ? "disable" : "enable"),
                        "toggle_label", support.toggleActionLabel(messages, locale, !isOn),
                        "state_icon", support.stateIcon(messages, locale, active),
                        "status", new Messages.RawMarkup(statusLabel)
                )));
            } else {
                lines.add(new AddonMessages.Line("integrations.entry-readonly", Map.of(
                        "id", new Messages.TemplateText(id),
                        "state_icon", support.stateIcon(messages, locale, active),
                        "status", new Messages.RawMarkup(statusLabel)
                )));
            }
        }

        if (!external.isEmpty()) {
            lines.add(support.footerLine("/" + cmdCfg.displayName() + " integrations", page));
        }
        AddonMessages.sendLines(core, sender, lines);
    }

    private void handleIntegrationToggle(CommandContext<CommandSender> context, boolean enable) {
        CommandSender sender = context.sender();
        String rawTarget = context.get("target");
        String target = rawTarget.toLowerCase(Locale.ROOT);

        boolean known = IntegrationsConfigWriter.FLECTONEPULSE_TARGETS.contains(target)
                || core.integrationRegistry().all().containsKey(target);
        if (!known) {
            AddonMessages.send(core, sender, "integration.toggle.unknown", Map.of("id", rawTarget));
            return;
        }

        plugin.setIntegrationEnabled(
                target,
                enable,
                () -> {
                    if (!support.isSenderAvailable(sender)) return;
                    String locale = AddonMessages.resolveLocale(core, sender);
                    String lookupId = target.startsWith("flectonepulse.") ? "flectonepulse" : target;
                    IntegrationStatus status = core.integrationRegistry().statusOf(lookupId);
                    String statusLabel = core.messages().raw(locale, "status.integration." + status.name().toLowerCase(Locale.ROOT));
                    AddonMessages.send(core, sender, enable ? "integration.toggle.enabled" : "integration.toggle.disabled", Map.of(
                            "id", target,
                            "status", new Messages.RawMarkup(statusLabel)
                    ));
                },
                () -> {
                    if (support.isSenderAvailable(sender)) AddonMessages.send(core, sender, "integration.toggle.failed", Map.of("id", target));
                }
        );
    }

    private void handleExtensions(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String locale = AddonMessages.resolveLocale(core, sender);
        Messages messages = core.messages();
        CommandsConfig cfg = core.commandsConfig();
        Messages.TemplateText root = support.rootToken();

        List<ExtensionInfo> list = core.extensionManager().extensions();
        if (list.isEmpty()) {
            AddonMessages.send(core, sender, "extensions.empty", Map.of(
                    "directory", core.config().extensionsDirectory()
            ));
            return;
        }

        Paginator.Page<ExtensionInfo> page = Paginator.paginate(list, support.requestedPage(context), cfg.perPage("extensions"));
        if (!page.isValid()) {
            AddonMessages.send(core, sender, "list.null-page");
            return;
        }

        List<AddonMessages.Line> lines = new ArrayList<>();
        lines.add(new AddonMessages.Line("extensions.header", Map.of(
                "count", page.totalItems(),
                "directory", core.config().extensionsDirectory()
        )));

        for (ExtensionInfo info : page.items()) {
            String statusLabel = messages.raw(locale, "status.extension." + info.status().name().toLowerCase(Locale.ROOT));
            String modulesText = info.moduleIds().isEmpty() ? "-" : String.join(", ", info.moduleIds());
            lines.add(new AddonMessages.Line("extensions.entry", Map.of(
                    "root", root,
                    "id", new Messages.TemplateText(info.id()),
                    "name", info.name(),
                    "version", info.version(),
                    "author", info.author(),
                    "file", info.jarFileName(),
                    "status", new Messages.RawMarkup(statusLabel),
                    "modules", modulesText
            )));
        }

        lines.add(support.footerLine("/" + cfg.displayName() + " extensions", page));
        AddonMessages.sendLines(core, sender, lines);
    }

    private void handleExtensionsReload(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        plugin.reloadExtensions(
                time -> {
                    if (!support.isSenderAvailable(sender)) return;
                    String locale = AddonMessages.resolveLocale(core, sender);
                    AddonMessages.send(core, sender, "extensions.reloaded", Map.of(
                            "count", core.extensionManager().loadedCount(),
                            "time", TimeFormatter.formatMillis(time, core.messages(), locale)
                    ));
                },
                () -> {
                    if (support.isSenderAvailable(sender)) AddonMessages.send(core, sender, "command.error");
                }
        );
    }

    private void handleExtensionInfo(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String rawId = context.get("id");
        String locale = AddonMessages.resolveLocale(core, sender);
        Messages messages = core.messages();

        ExtensionInfo info = core.extensionManager().extensions().stream()
                .filter(e -> e.id().equalsIgnoreCase(rawId) || e.jarFileName().equalsIgnoreCase(rawId))
                .findFirst()
                .orElse(null);

        if (info == null) {
            AddonMessages.send(core, sender, "extensions.unknown", Map.of("id", rawId));
            return;
        }

        String statusLabel = messages.raw(locale, "status.extension." + info.status().name().toLowerCase(Locale.ROOT));
        String modulesText = info.moduleIds().isEmpty() ? "-" : String.join(", ", info.moduleIds());

        List<AddonMessages.Line> lines = new ArrayList<>();
        lines.add(new AddonMessages.Line("extensions.info.header", Map.of("name", info.name(), "version", info.version())));
        lines.add(new AddonMessages.Line("extensions.info.meta", Map.of(
                "id", info.id(),
                "author", info.author(),
                "file", info.jarFileName(),
                "status", new Messages.RawMarkup(statusLabel)
        )));
        lines.add(new AddonMessages.Line("extensions.info.modules", Map.of("modules", modulesText)));
        if (info.detail() != null && !info.detail().isBlank()) {
            lines.add(new AddonMessages.Line("extensions.info.detail", Map.of("detail", info.detail())));
        }
        AddonMessages.sendLines(core, sender, lines);
    }
}
