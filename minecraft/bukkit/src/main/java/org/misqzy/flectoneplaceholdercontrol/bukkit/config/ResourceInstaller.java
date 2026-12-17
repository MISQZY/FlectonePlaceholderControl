package org.misqzy.flectoneplaceholdercontrol.bukkit.config;

import lombok.RequiredArgsConstructor;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

/**
 * Copies bundled default configuration and localization files on first run,
 * and seamlessly migrates legacy {@code integrations.yaml} to {@code integrations.yml}.
 * Idempotent: existing files on disk are left untouched.
 */
@RequiredArgsConstructor
public final class ResourceInstaller {

    private static final String[] RESOURCES = {
            "config.yml",
            "placeholders.yml",
            "integrations.yml",
            "commands.yml",
            "extensions/README.txt",
            "localizations/messages_en.yml",
            "localizations/messages_ru.yml"
    };

    private final JavaPlugin plugin;

    public void installDefaults() {
        ConfigMigrator.migrateLegacyIntegrationsFile(plugin.getDataFolder(), plugin.getLogger());
        for (String resource : RESOURCES) {
            File target = new File(plugin.getDataFolder(), resource);
            if (target.exists()) continue;
            plugin.saveResource(resource, false);
        }
    }
}
