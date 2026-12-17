package org.misqzy.flectoneplaceholdercontrol.bukkit.command;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.incendo.cloud.Command;
import org.incendo.cloud.CommandManager;
import org.incendo.cloud.SenderMapper;
import org.incendo.cloud.bukkit.BukkitCommandManager;
import org.incendo.cloud.exception.ArgumentParseException;
import org.incendo.cloud.exception.CommandExecutionException;
import org.incendo.cloud.exception.InvalidCommandSenderException;
import org.incendo.cloud.exception.InvalidSyntaxException;
import org.incendo.cloud.exception.NoPermissionException;
import org.incendo.cloud.exception.NoSuchCommandException;
import org.incendo.cloud.execution.ExecutionCoordinator;
import org.incendo.cloud.setting.ManagerSetting;
import org.incendo.cloud.syntax.StandardCommandSyntaxFormatter;
import org.misqzy.flectoneplaceholdercontrol.bukkit.AddonMessages;
import org.misqzy.flectoneplaceholdercontrol.bukkit.FlectonePlaceholderControlPlugin;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.log.PluginLog;

import java.util.Map;
import java.util.function.Function;

/**
 * Cloud command registry built around Cloud's programmatic {@link Command.Builder}
 * API, driven by {@code commands.yml}.
 */
public final class CommandRegistry {

    private final FlectonePlaceholderControlPlugin plugin;
    private final FlectonePlaceholderCore core;
    private final BukkitCommandManager<CommandSender> manager;

    public CommandRegistry(FlectonePlaceholderControlPlugin plugin, FlectonePlaceholderCore core) {
        this.plugin = plugin;
        this.core = core;
        try {
            this.manager = new BukkitCommandManager<>(
                    plugin, ExecutionCoordinator.simpleCoordinator(), SenderMapper.identity()) {};
        } catch (BukkitCommandManager.InitializationException e) {
            throw new IllegalStateException("Failed to initialize Bukkit command manager", e);
        }

        // Allow hot-reloading commands.yml aliases/toggles even after Brigadier locks post-login.
        manager.settings().set(ManagerSetting.ALLOW_UNSAFE_REGISTRATION, true);

        configureSyntaxAndExceptions();
        registerConfiguredCommands();
    }

    public CommandManager<CommandSender> manager() {
        return manager;
    }

    public Command.Builder<CommandSender> commandBuilder(String name, String... aliases) {
        return manager.commandBuilder(name, aliases);
    }

    public void registerCommand(Function<CommandManager<CommandSender>, Command.Builder<CommandSender>> factory) {
        registerCommand(factory.apply(manager));
    }

    public void registerCommand(Command.Builder<CommandSender> builder) {
        manager.command(builder);
    }

    public void register(AddonCommand commandGroup) {
        commandGroup.register(this);
    }

    public void unregisterCommand(String rootName) {
        manager.deleteRootCommand(rootName);
    }

    public void unregisterAll() {
        manager.commands().stream()
                .map(command -> command.rootComponent().name())
                .distinct()
                .toList()
                .forEach(manager::deleteRootCommand);
    }

    /** Rebuilds registered commands after {@code commands.yml} changes and syncs Brigadier trees to online players. */
    public void reloadCommands() {
        unregisterAll();
        registerConfiguredCommands();
        for (Player online : Bukkit.getOnlinePlayers()) {
            online.updateCommands();
        }
    }

    private void registerConfiguredCommands() {
        if (!core.commandsConfig().enabled()) return;
        register(new AdminCommand(plugin, core));
    }

    private void configureSyntaxAndExceptions() {
        StandardCommandSyntaxFormatter<CommandSender> standardFormatter = new StandardCommandSyntaxFormatter<>(manager);
        manager.commandSyntaxFormatter((sender, knownComponents, node) -> {
            String formatted = standardFormatter.apply(sender, knownComponents, node);
            return rewriteRootAlias(formatted);
        });

        manager.exceptionController().registerHandler(InvalidSyntaxException.class, ctx -> {
            String raw = ctx.exception().correctSyntax();
            String usage = raw.startsWith("/") ? raw : "/" + raw;
            String suggest = suggestPrefix(usage);
            AddonMessages.send(core, ctx.context().sender(), "command.invalid-syntax", Map.of(
                    "usage", usage,
                    "command", new Messages.TemplateText(suggest)
            ));
        });

        manager.exceptionController().registerHandler(ArgumentParseException.class, ctx -> {
            String rootCmd = "/" + core.commandsConfig().displayName();
            String reason = ctx.exception().getCause() != null && ctx.exception().getCause().getMessage() != null
                    ? ctx.exception().getCause().getMessage()
                    : ctx.exception().getMessage();
            AddonMessages.send(core, ctx.context().sender(), "command.invalid-argument", Map.of(
                    "reason", reason != null ? reason : "",
                    "command", new Messages.TemplateText(rootCmd + " ")
            ));
        });

        manager.exceptionController().registerHandler(InvalidCommandSenderException.class, ctx ->
                AddonMessages.send(core, ctx.context().sender(), "command.players-only"));

        manager.exceptionController().registerHandler(NoSuchCommandException.class, ctx -> {
            String rootCmd = "/" + core.commandsConfig().displayName();
            AddonMessages.send(core, ctx.context().sender(), "command.invalid-syntax", Map.of(
                    "usage", rootCmd + " help",
                    "command", new Messages.TemplateText(rootCmd + " help")
            ));
        });

        manager.exceptionController().registerHandler(NoPermissionException.class, ctx ->
                AddonMessages.send(core, ctx.context().sender(), "command.no-permission"));

        manager.exceptionController().registerHandler(CommandExecutionException.class, ctx -> {
            PluginLog.error(plugin.getLogger(), "Command execution",
                    ctx.exception().getCause() != null ? ctx.exception().getCause() : ctx.exception());
            AddonMessages.send(core, ctx.context().sender(), "command.error");
        });
    }

    private String rewriteRootAlias(String syntax) {
        if (syntax == null || syntax.isEmpty()) return "/" + core.commandsConfig().displayName();
        String primary = core.commandsConfig().primaryName();
        String display = core.commandsConfig().displayName();
        if (syntax.equalsIgnoreCase(primary)) {
            return "/" + display;
        }
        if (syntax.regionMatches(true, 0, primary + " ", 0, primary.length() + 1)) {
            return "/" + display + syntax.substring(primary.length());
        }
        return syntax.startsWith("/") ? syntax : "/" + syntax;
    }

    private static String suggestPrefix(String usage) {
        int angle = usage.indexOf('<');
        int bracket = usage.indexOf('[');
        int cut = -1;
        if (angle >= 0 && bracket >= 0) cut = Math.min(angle, bracket);
        else if (angle >= 0) cut = angle;
        else if (bracket >= 0) cut = bracket;
        if (cut > 0) {
            return usage.substring(0, cut).trim() + " ";
        }
        return usage;
    }
}
