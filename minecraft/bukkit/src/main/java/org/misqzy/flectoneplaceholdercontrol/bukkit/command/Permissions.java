package org.misqzy.flectoneplaceholdercontrol.bukkit.command;

import org.bukkit.command.CommandSender;
import org.incendo.cloud.permission.Permission;
import org.incendo.cloud.permission.PredicatePermission;

import java.util.List;

/**
 * Centralized permission node constants matching {@code plugin.yml}.
 */
public final class Permissions {

    public static final String ADMIN = "flectoneplaceholdercontrol.admin";
    public static final String RELOAD = "flectoneplaceholdercontrol.admin.reload";
    public static final String MODULES = "flectoneplaceholdercontrol.admin.modules";
    public static final String MODULE_TOGGLE = "flectoneplaceholdercontrol.admin.module.toggle";
    public static final String INTEGRATIONS = "flectoneplaceholdercontrol.admin.integrations";
    public static final String INTEGRATION_TOGGLE = "flectoneplaceholdercontrol.admin.integration.toggle";
    public static final String EXTENSIONS = "flectoneplaceholdercontrol.admin.extensions";
    public static final String STATS = "flectoneplaceholdercontrol.admin.stats";
    public static final String PARSE = "flectoneplaceholdercontrol.admin.parse";
    public static final String VAR = "flectoneplaceholdercontrol.admin.var";
    public static final String CHAT_TAGS = "flectoneplaceholdercontrol.chat.tags";
    public static final String UPDATE_NOTIFY = "flectoneplaceholdercontrol.update-notify";

    private static final List<String> ALL_ADMIN_NODES = List.of(
            ADMIN, RELOAD, MODULES, MODULE_TOGGLE, INTEGRATIONS,
            INTEGRATION_TOGGLE, EXTENSIONS, STATS, PARSE, VAR
    );

    private Permissions() {}

    /** Returns {@code true} if {@code sender} has at least one admin permission. */
    public static boolean hasAnyAdmin(CommandSender sender) {
        for (String node : ALL_ADMIN_NODES) {
            if (sender.hasPermission(node)) return true;
        }
        return false;
    }

    /** Returns {@code true} if {@code sender} has any of the supplied permission nodes. */
    public static boolean hasAny(CommandSender sender, String... nodes) {
        for (String node : nodes) {
            if (sender.hasPermission(node)) return true;
        }
        return false;
    }

    /** Cloud permission gate requiring at least one FPC admin permission. */
    public static Permission anyAdmin() {
        return PredicatePermission.of(Permissions::hasAnyAdmin);
    }
}
