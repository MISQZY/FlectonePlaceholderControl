package org.misqzy.flectoneplaceholdercontrol.bukkit.command;

/**
 * Contract for plugin command groups registered via Cloud's programmatic
 * {@code Command.Builder} API through {@link CommandRegistry}.
 */
public interface AddonCommand {

    void register(CommandRegistry registry);
}
