package org.misqzy.flectoneplaceholdercontrol.bukkit.command;

import lombok.RequiredArgsConstructor;
import org.bukkit.command.CommandSender;
import org.incendo.cloud.Command;
import org.misqzy.flectoneplaceholdercontrol.bukkit.FlectonePlaceholderControlPlugin;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.admin.CommandSupport;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.admin.CoreAdminCommands;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.admin.CrudAdminCommands;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.admin.IntegrationExtensionCommands;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.admin.ModuleAdminCommands;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.admin.ParseAdminCommands;
import org.misqzy.flectoneplaceholdercontrol.common.config.CommandsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;

/**
 * Administrative command suite constructed declaratively with Cloud's
 * {@link Command.Builder} API and configured via {@code commands.yml}.
 */
@RequiredArgsConstructor
public final class AdminCommand implements AddonCommand {

    private final FlectonePlaceholderControlPlugin plugin;
    private final FlectonePlaceholderCore core;

    @Override
    public void register(CommandRegistry registry) {
        CommandsConfig cfg = core.commandsConfig();
        Command.Builder<CommandSender> root = registry.commandBuilder(cfg.primaryName(), cfg.aliasArray());
        CommandSupport support = new CommandSupport(core);

        new CoreAdminCommands(plugin, core, support).register(registry, root, cfg);
        new ModuleAdminCommands(plugin, core, support).register(registry, root, cfg);
        new IntegrationExtensionCommands(plugin, core, support).register(registry, root, cfg);
        new ParseAdminCommands(plugin, core, support).register(registry, root, cfg);
        new CrudAdminCommands(plugin, core, support).register(registry, root, cfg);
    }
}
