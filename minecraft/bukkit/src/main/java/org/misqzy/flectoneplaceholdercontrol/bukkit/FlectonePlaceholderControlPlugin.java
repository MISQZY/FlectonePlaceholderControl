package org.misqzy.flectoneplaceholdercontrol.bukkit;

import lombok.Getter;
import lombok.experimental.Accessors;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.misqzy.flectoneplaceholdercontrol.api.FlectonePlaceholderControlAPI;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.CommandRegistry;
import org.misqzy.flectoneplaceholdercontrol.bukkit.config.ConfigMigrator;
import org.misqzy.flectoneplaceholdercontrol.bukkit.config.IntegrationsConfigWriter;
import org.misqzy.flectoneplaceholdercontrol.bukkit.config.PlaceholdersConfigWriter;
import org.misqzy.flectoneplaceholdercontrol.bukkit.config.ResourceInstaller;
import org.misqzy.flectoneplaceholdercontrol.bukkit.config.YamlFileLoader;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.BukkitFlectonePulseBridge;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.FlectonePulseAccess;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.FlectonePulseColorResolver;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.FlectonePulseHealthCheck;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.FlectonePulseLifecycleListener;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.PlaceholderAPIHook;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.external.MiniPlaceholdersExpansionBridge;
import org.misqzy.flectoneplaceholdercontrol.bukkit.listener.PlayerConnectionListener;
import org.misqzy.flectoneplaceholdercontrol.common.config.CommandsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigBundle;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.config.IntegrationsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.log.PluginLog;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlatformPlayer;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlayerLookup;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Scheduler;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;
import java.util.function.Predicate;
import java.util.logging.Level;

/**
 * Bukkit / Paper / Folia entry point for FlectonePlaceholderControl.
 *
 * <p>Requires both {@code PlaceholderAPI} and {@code FlectonePulse} as hard
 * dependencies ({@code depend} in {@code plugin.yml}).</p>
 */
public final class FlectonePlaceholderControlPlugin extends JavaPlugin {

    @Getter
    @Accessors(fluent = true)
    private FlectonePlaceholderCore core;
    private BukkitScheduler scheduler;
    private PlaceholderAPIHook placeholderHook;
    private MiniPlaceholdersExpansionBridge miniPlaceholdersExpansion;
    private PlaceholderWatchService watchService;
    private CommandRegistry commandRegistry;
    private UpdateNotifier updateNotifier;
    private final Object configIoLock = new Object();
    private final AtomicLong configGeneration = new AtomicLong();
    private long lastAppliedGeneration = -1L;

    @Override
    public void onEnable() {
        if (!verifyMandatoryDependencies()) {
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        new ResourceInstaller(this).installDefaults();
        new ConfigMigrator(this).migrateIfNeeded();

        core = bootstrapCore();
        applyDebugLogging(core.config().debug());

        Bukkit.getServicesManager().register(
                FlectonePlaceholderControlAPI.class,
                core.api(),
                this,
                ServicePriority.Normal
        );

        registerPlaceholderExpansion(core.config().placeholderIdentifier());
        miniPlaceholdersExpansion = new MiniPlaceholdersExpansionBridge(core, getLogger());
        miniPlaceholdersExpansion.sync();
        watchService = new PlaceholderWatchService(core, scheduler);
        commandRegistry = new CommandRegistry(this, core);

        updateNotifier = new UpdateNotifier(core, scheduler, getLogger());
        updateNotifier.checkAsync();
        Bukkit.getPluginManager().registerEvents(new PlayerConnectionListener(updateNotifier, watchService), this);

        FlectonePulseHealthCheck.logSummary(this, core.integrations());
        FlectonePulseLifecycleListener.registerOnce(this, scheduler, core);

        int overlays = YamlFileLoader.countPlaceholderOverlays(getDataFolder());
        getLogger().info("Enabled v" + BuildVersion.VERSION
                + " (identifier: %" + core.config().placeholderIdentifier() + "_*%"
                + ", modules: " + core.moduleController().allModules().size()
                + ", extensions: " + core.extensionManager().loadedCount()
                + (overlays > 0 ? ", overlays: " + overlays : "")
                + (miniPlaceholdersExpansion.isRegistered() ? ", MiniPlaceholders expansion: ON" : "")
                + ")");
    }

    @Override
    public void onDisable() {
        FlectonePulseLifecycleListener.shutdown();
        FlectonePulseHealthCheck.reset();
        Bukkit.getServicesManager().unregisterAll(this);
        if (watchService != null) {
            watchService.stopAll();
            watchService = null;
        }
        if (miniPlaceholdersExpansion != null) {
            miniPlaceholdersExpansion.unregister();
            miniPlaceholdersExpansion = null;
        }
        if (commandRegistry != null) {
            commandRegistry.unregisterAll();
            commandRegistry = null;
        }
        if (placeholderHook != null) {
            placeholderHook.unregister();
            placeholderHook = null;
        }
        if (scheduler != null) {
            scheduler.cancelAll();
            scheduler = null;
        }
        if (core != null) {
            core.shutdown();
            core = null;
        }
        updateNotifier = null;
    }

    public boolean isPlaceholderExpansionRegistered() {
        return placeholderHook != null && placeholderHook.isRegistered();
    }

    public boolean isMiniPlaceholdersExpansionRegistered() {
        return miniPlaceholdersExpansion != null && miniPlaceholdersExpansion.isRegistered();
    }

    public void syncMiniPlaceholdersExpansion() {
        if (miniPlaceholdersExpansion != null) {
            miniPlaceholdersExpansion.sync();
        }
    }

    public PlaceholderWatchService watchService() {
        return watchService;
    }

    /**
     * Reloads all configuration, localization, integration, and placeholder
     * module state off the main thread, then applies them safely on the main
     * thread.
     */
    public void reload(LongConsumer onSuccess, Runnable onFailure) {
        long startedAt = System.currentTimeMillis();

        scheduler.runAsync(() -> {
            ConfigBundle bundle;
            long generation;
            try {
                synchronized (configIoLock) {
                    new ResourceInstaller(this).installDefaults();
                    bundle = loadConfigBundle();
                    generation = configGeneration.incrementAndGet();
                }
            } catch (RuntimeException e) {
                getLogger().severe("Reload failed while reading configs, keeping previous configuration: " + PluginLog.describe(e));
                if (onFailure != null && isEnabled()) scheduler.runSync(onFailure);
                return;
            }

            scheduler.runSync(() -> applyReloadedBundle(
                    bundle,
                    generation,
                    () -> {
                        if (onSuccess != null) onSuccess.accept(System.currentTimeMillis() - startedAt);
                    },
                    onFailure
            ));
        });
    }

    /**
     * Persists {@code modules.<moduleId>.enabled} into {@code placeholders.yml}
     * (preserving comments) asynchronously and hot-reloads the core state.
     */
    public void setModuleEnabled(String moduleId, boolean enabled, Runnable onSuccess, Runnable onFailure) {
        mutatePlaceholdersAndReload("toggling module " + moduleId,
                w -> w.setModuleEnabled(moduleId, enabled), onSuccess, onFailure);
    }

    public void setStaticEntry(String key, String value, Runnable onSuccess, Runnable onFailure) {
        mutatePlaceholdersAndReload("setting static entry " + key,
                w -> w.setStaticEntry(key, value), onSuccess, onFailure);
    }

    public void removeStaticEntry(String key, Runnable onSuccess, Runnable onFailure) {
        mutatePlaceholdersAndReload("removing static entry " + key,
                w -> w.removeStaticEntry(key), onSuccess, onFailure);
    }

    public void setProxyEntry(String alias, String target, String fallback, Runnable onSuccess, Runnable onFailure) {
        mutatePlaceholdersAndReload("setting proxy alias " + alias,
                w -> w.setProxyEntry(alias, target, fallback), onSuccess, onFailure);
    }

    public void removeProxyEntry(String alias, Runnable onSuccess, Runnable onFailure) {
        mutatePlaceholdersAndReload("removing proxy alias " + alias,
                w -> w.removeProxyEntry(alias), onSuccess, onFailure);
    }

    public void setModuleProperty(String moduleId, String property, String rawValue, Runnable onSuccess, Runnable onFailure) {
        mutatePlaceholdersAndReload("updating module " + moduleId + "." + property,
                w -> w.setModuleProperty(moduleId, property, rawValue), onSuccess, onFailure);
    }

    public void setDisabledPlaceholder(String moduleId, String placeholderKey, boolean disable, Runnable onSuccess, Runnable onFailure) {
        mutatePlaceholdersAndReload((disable ? "disabling " : "enabling ") + moduleId + ":" + placeholderKey,
                w -> w.setDisabledPlaceholder(moduleId, placeholderKey, disable), onSuccess, onFailure);
    }

    private void mutatePlaceholdersAndReload(String actionLabel,
                                             Predicate<PlaceholdersConfigWriter> mutator,
                                             Runnable onSuccess,
                                             Runnable onFailure) {
        scheduler.runAsync(() -> {
            ConfigBundle bundle;
            long generation;
            try {
                synchronized (configIoLock) {
                    boolean saved = mutator.test(new PlaceholdersConfigWriter(this));
                    if (!saved) {
                        if (onFailure != null && isEnabled()) scheduler.runSync(onFailure);
                        return;
                    }
                    bundle = loadConfigBundle();
                    generation = configGeneration.incrementAndGet();
                }
            } catch (RuntimeException e) {
                getLogger().severe("Failed to reload after " + actionLabel + ": " + PluginLog.describe(e));
                if (onFailure != null && isEnabled()) scheduler.runSync(onFailure);
                return;
            }
            scheduler.runSync(() -> applyReloadedBundle(bundle, generation, onSuccess, onFailure));
        });
    }

    /**
     * Persists an integration flag into {@code integrations.yml} (preserving
     * comments) asynchronously and hot-reloads the core state.
     */
    public void setIntegrationEnabled(String target, boolean enabled, Runnable onSuccess, Runnable onFailure) {
        scheduler.runAsync(() -> {
            ConfigBundle bundle;
            long generation;
            try {
                synchronized (configIoLock) {
                    boolean saved = new IntegrationsConfigWriter(this).setIntegrationEnabled(target, enabled);
                    if (!saved) {
                        if (onFailure != null && isEnabled()) scheduler.runSync(onFailure);
                        return;
                    }
                    bundle = loadConfigBundle();
                    generation = configGeneration.incrementAndGet();
                }
            } catch (RuntimeException e) {
                getLogger().severe("Failed to reload after toggling integration " + target + ": " + PluginLog.describe(e));
                if (onFailure != null && isEnabled()) scheduler.runSync(onFailure);
                return;
            }
            scheduler.runSync(() -> applyReloadedBundle(bundle, generation, onSuccess, onFailure));
        });
    }

    /** Reloads only external JAR extensions in {@code extensions/} on the main thread. */
    public void reloadExtensions(LongConsumer onSuccess, Runnable onFailure) {
        long startedAt = System.currentTimeMillis();
        scheduler.runSync(() -> {
            if (!isEnabled() || core == null) return;
            try {
                core.reloadExtensions();
                syncMiniPlaceholdersExpansion();
                if (onSuccess != null) onSuccess.accept(System.currentTimeMillis() - startedAt);
            } catch (RuntimeException e) {
                getLogger().severe("Extension reload failed: " + PluginLog.describe(e));
                if (onFailure != null) onFailure.run();
            }
        });
    }

    private void applyReloadedBundle(ConfigBundle bundle, long generation, Runnable onSuccess, Runnable onFailure) {
        if (!isEnabled() || core == null) return;
        if (generation < lastAppliedGeneration) {
            // A newer reload already applied; skip stale bundle to avoid reverting newer state.
            if (onSuccess != null) onSuccess.run();
            return;
        }
        String previousIdentifier = core.config().placeholderIdentifier();
        CommandsConfig previousCommands = core.commandsConfig();
        boolean wasUpdateCheckerEnabled = core.config().updateCheckerEnabled();
        try {
            core.reload(bundle);
            lastAppliedGeneration = generation;
            applyDebugLogging(core.config().debug());
            String currentIdentifier = core.config().placeholderIdentifier();
            if (!previousIdentifier.equals(currentIdentifier)
                    || placeholderHook == null
                    || !placeholderHook.isRegistered()) {
                registerPlaceholderExpansion(currentIdentifier);
            }
            if (miniPlaceholdersExpansion != null) {
                miniPlaceholdersExpansion.sync();
            }
            if (previousCommands.registrationDiffersFrom(core.commandsConfig()) && commandRegistry != null) {
                commandRegistry.reloadCommands();
            }
            FlectonePulseLifecycleListener.retryHookIfNeeded();
            if (!wasUpdateCheckerEnabled && core.config().updateCheckerEnabled() && updateNotifier != null) {
                updateNotifier.checkAsync();
            }
            FlectonePulseHealthCheck.logSummary(this, core.integrations());
            if (onSuccess != null) onSuccess.run();
        } catch (RuntimeException e) {
            getLogger().severe("Reload failed while applying configuration: " + PluginLog.describe(e));
            if (onFailure != null) onFailure.run();
        }
    }

    private void applyDebugLogging(boolean debug) {
        getLogger().setLevel(debug ? Level.FINE : Level.INFO);
    }

    private boolean verifyMandatoryDependencies() {
        boolean hasPapi = Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
        boolean hasFlectonePulse = FlectonePulseAccess.isPluginEnabled();
        if (!hasPapi || !hasFlectonePulse) {
            getLogger().severe("Missing mandatory dependencies! PlaceholderAPI=" + hasPapi
                    + ", FlectonePulse=" + hasFlectonePulse + ". Disabling plugin.");
            return false;
        }
        return true;
    }

    private FlectonePlaceholderCore bootstrapCore() {
        scheduler = new BukkitScheduler(this);
        BukkitPlatform platform = new BukkitPlatform(this, scheduler);
        PlayerLookup playerLookup = new PlayerLookup() {
            @Override
            public PlatformPlayer findOnline(UUID uuid) {
                Player player = Bukkit.getPlayer(uuid);
                return player != null ? new BukkitPlayerAdapter(player) : null;
            }

            @Override
            public PlatformPlayer findOnlineByName(String name) {
                Player player = Bukkit.getPlayerExact(name);
                return player != null ? new BukkitPlayerAdapter(player) : null;
            }

            @Override
            public String resolveName(UUID uuid) {
                if (uuid == null) return null;
                Player online = Bukkit.getPlayer(uuid);
                if (online != null) return online.getName();
                OfflinePlayer offline = Bukkit.getOfflinePlayer(uuid);
                return offline.getName();
            }
        };

        ConfigBundle bundle = loadConfigBundle();
        IntegrationsConfig initialIntegrations = new IntegrationsConfig(bundle.integrationsConfig());
        BukkitFlectonePulseBridge bridge = new BukkitFlectonePulseBridge(
                () -> core != null ? core.integrations() : initialIntegrations
        );
        BukkitModule bukkitModule = new BukkitModule(scheduler, playerLookup, bridge);

        return FlectonePlaceholderCore.bootstrap(platform, bukkitModule, bundle);
    }

    private void registerPlaceholderExpansion(String identifier) {
        if (placeholderHook != null) {
            placeholderHook.unregister();
        }
        placeholderHook = new PlaceholderAPIHook(core, identifier);
        if (!placeholderHook.register()) {
            getLogger().severe("Failed to register PlaceholderAPI expansion for identifier '" + identifier
                    + "'. Check if another expansion already claims it.");
        }
    }

    private ConfigBundle loadConfigBundle() {
        ConfigView mainConfig = loadConfig("config.yml");
        ConfigView placeholdersConfig = YamlFileLoader.loadMergedPlaceholders(getDataFolder(), getLogger());
        ConfigView integrationsConfig = loadConfig("integrations.yml");
        ConfigView commandsConfig = loadConfig("commands.yml");
        IntegrationsConfig parsedIntegrations = new IntegrationsConfig(integrationsConfig);

        return new ConfigBundle(
                mainConfig,
                placeholdersConfig,
                integrationsConfig,
                commandsConfig,
                loadAllMessages(),
                () -> FlectonePulseColorResolver.resolveDefaultColors(parsedIntegrations)
        );
    }

    private ConfigView loadConfig(String fileName) {
        return YamlFileLoader.load(new File(getDataFolder(), fileName));
    }

    private Map<String, ConfigView> loadAllMessages() {
        Map<String, ConfigView> byLocale = new LinkedHashMap<>();
        File dir = new File(getDataFolder(), "localizations");

        File enFile = new File(dir, "messages_en.yml");
        if (enFile.exists()) byLocale.put("en", YamlFileLoader.load(enFile));

        File[] files = dir.listFiles((d, name) -> name.startsWith("messages_") && name.endsWith(".yml"));
        if (files != null) {
            for (File file : files) {
                String name = file.getName();
                String code = name.substring("messages_".length(), name.length() - ".yml".length()).toLowerCase(Locale.ROOT);
                if (!code.isEmpty() && !byLocale.containsKey(code)) {
                    byLocale.put(code, YamlFileLoader.load(file));
                }
            }
        }
        return byLocale;
    }
}
