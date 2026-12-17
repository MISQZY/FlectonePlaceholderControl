package org.misqzy.flectoneplaceholdercontrol.common.di;

import com.google.inject.AbstractModule;
import com.google.inject.Guice;
import com.google.inject.Injector;
import com.google.inject.Module;
import lombok.Getter;
import lombok.experimental.Accessors;
import org.misqzy.flectoneplaceholdercontrol.api.FlectonePlaceholderControlAPI;
import org.misqzy.flectoneplaceholdercontrol.api.FlectonePlaceholderControlAPIImpl;
import org.misqzy.flectoneplaceholdercontrol.api.extension.ExtensionInfo;
import org.misqzy.flectoneplaceholdercontrol.common.config.CommandsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigBundle;
import org.misqzy.flectoneplaceholdercontrol.common.config.CoreConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.IntegrationsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.PlaceholdersConfig;
import org.misqzy.flectoneplaceholdercontrol.common.extension.ExtensionManager;
import org.misqzy.flectoneplaceholdercontrol.common.integration.FlectonePulseBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.IntegrationRegistry;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;
import org.misqzy.flectoneplaceholdercontrol.common.module.VariableStore;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;

import java.io.File;
import java.util.List;

/**
 * Platform-agnostic bootstrap, hot-reload, extension-loading, resync, and
 * shutdown facade.
 */
public final class FlectonePlaceholderCore {

    private final Platform platform;
    private final ClassLoader extensionParentClassLoader;

    @Getter
    @Accessors(fluent = true)
    private volatile Injector injector;

    @Getter
    @Accessors(fluent = true)
    private volatile FlectonePlaceholderControlAPI api;

    @Getter
    @Accessors(fluent = true)
    private volatile ExtensionManager extensionManager;

    private volatile PlaceholderModuleController cachedModuleController;
    private volatile IntegrationRegistry cachedIntegrationRegistry;
    private volatile VariableStore cachedVariableStore;
    private volatile FlectonePulseBridge cachedFlectonePulseBridge;
    private volatile boolean shutdown;

    @Getter
    @Accessors(fluent = true)
    private volatile CoreConfig config;

    @Getter
    @Accessors(fluent = true)
    private volatile PlaceholdersConfig placeholdersConfig;

    @Getter
    @Accessors(fluent = true)
    private volatile IntegrationsConfig integrations;

    @Getter
    @Accessors(fluent = true)
    private volatile CommandsConfig commandsConfig;

    @Getter
    @Accessors(fluent = true)
    private volatile Messages messages;

    private final Object reloadLock = new Object();

    private FlectonePlaceholderCore(Platform platform, ClassLoader extensionParentClassLoader) {
        this.platform = platform;
        this.extensionParentClassLoader = extensionParentClassLoader != null
                ? extensionParentClassLoader
                : platform.getClass().getClassLoader();
    }

    public static FlectonePlaceholderCore bootstrap(Platform platform, Module platformModule, ConfigBundle resources) {
        return bootstrap(platform, platformModule, resources, platform.getClass().getClassLoader());
    }

    public static FlectonePlaceholderCore bootstrap(Platform platform,
                                                    Module platformModule,
                                                    ConfigBundle resources,
                                                    ClassLoader extensionParentClassLoader) {
        FlectonePlaceholderCore core = new FlectonePlaceholderCore(platform, extensionParentClassLoader);
        core.buildAll(platformModule, resources);
        return core;
    }

    private void buildAll(Module platformModule, ConfigBundle resources) {
        this.config = new CoreConfig(resources.mainConfig());
        this.placeholdersConfig = new PlaceholdersConfig(resources.placeholdersConfig());
        this.integrations = new IntegrationsConfig(resources.integrationsConfig());
        this.commandsConfig = new CommandsConfig(resources.commandsConfig());
        this.messages = buildMessages(resources, this.config);

        Injector createdInjector = Guice.createInjector(
                new CoreModule(this::config, this::placeholdersConfig, this::integrations, this::commandsConfig, this::messages),
                platformModule,
                new AbstractModule() {
                    @Override
                    protected void configure() {
                        bind(Platform.class).toInstance(platform);
                    }
                }
        );
        this.injector = createdInjector;
        this.cachedModuleController = createdInjector.getInstance(PlaceholderModuleController.class);
        this.cachedIntegrationRegistry = createdInjector.getInstance(IntegrationRegistry.class);
        this.cachedVariableStore = createdInjector.getInstance(VariableStore.class);
        this.cachedFlectonePulseBridge = createdInjector.getInstance(FlectonePulseBridge.class);
        this.api = new FlectonePlaceholderControlAPIImpl(this);
        this.extensionManager = new ExtensionManager(platform, this, this.api, extensionParentClassLoader);

        cachedIntegrationRegistry.applyConfig(this.integrations);
        cachedModuleController.applyConfig(this.placeholdersConfig, this.integrations, cachedIntegrationRegistry);
        reloadExtensionsInternal();
    }

    public void reload(ConfigBundle resources) {
        synchronized (reloadLock) {
            if (shutdown) return;
            CoreConfig newConfig = new CoreConfig(resources.mainConfig());
            PlaceholdersConfig newPlaceholders = new PlaceholdersConfig(resources.placeholdersConfig());
            IntegrationsConfig newIntegrations = new IntegrationsConfig(resources.integrationsConfig());
            CommandsConfig newCommands = new CommandsConfig(resources.commandsConfig());
            Messages newMessages = buildMessages(resources, newConfig);

            // Unload existing extension JARs (skipping redundant intermediate resync) before swapping config state.
            extensionManager.unloadAll(false);

            this.config = newConfig;
            this.placeholdersConfig = newPlaceholders;
            this.integrations = newIntegrations;
            this.commandsConfig = newCommands;
            this.messages = newMessages;

            cachedIntegrationRegistry.applyConfig(newIntegrations);
            if (cachedVariableStore != null) {
                cachedVariableStore.reloadFromDisk();
            }
            cachedModuleController.applyConfig(newPlaceholders, newIntegrations, cachedIntegrationRegistry);
            reloadExtensionsInternal();
        }
    }

    /** Unloads and rescans {@code extensions/*.jar} without touching other configs. */
    public List<ExtensionInfo> reloadExtensions() {
        synchronized (reloadLock) {
            if (shutdown) return List.of();
            return reloadExtensionsInternal();
        }
    }

    /** Re-evaluates integrations, modules, and invalidates caches (e.g. after FlectonePulse reloads). */
    public void resync() {
        synchronized (reloadLock) {
            if (shutdown || cachedModuleController == null || cachedIntegrationRegistry == null) return;
            cachedIntegrationRegistry.applyConfig(this.integrations);
            cachedModuleController.applyConfig(this.placeholdersConfig, this.integrations, cachedIntegrationRegistry);
        }
    }

    public void shutdown() {
        synchronized (reloadLock) {
            if (shutdown) return;
            shutdown = true;
            if (extensionManager != null) {
                extensionManager.unloadAll(false);
            }
            if (cachedModuleController != null) {
                cachedModuleController.shutdown();
            }
            if (cachedIntegrationRegistry != null) {
                cachedIntegrationRegistry.shutdown();
            }
            if (cachedVariableStore != null) {
                cachedVariableStore.flushSync();
            }
        }
    }

    public boolean isShutdown() {
        return shutdown;
    }

    public PlaceholderModuleController moduleController() {
        return cachedModuleController;
    }

    public IntegrationRegistry integrationRegistry() {
        return cachedIntegrationRegistry;
    }

    public VariableStore variableStore() {
        return cachedVariableStore;
    }

    public FlectonePulseBridge flectonePulseBridge() {
        return cachedFlectonePulseBridge != null ? cachedFlectonePulseBridge : FlectonePulseBridge.NO_OP;
    }

    private List<ExtensionInfo> reloadExtensionsInternal() {
        File dir = resolveExtensionsDirectory();
        return extensionManager.reloadAll(dir, config.extensionsEnabled());
    }

    private File resolveExtensionsDirectory() {
        File base = platform.dataFolder();
        File candidate = new File(base, config.extensionsDirectory());
        try {
            java.nio.file.Path basePath = base.toPath().toAbsolutePath().normalize();
            java.nio.file.Path resolved = candidate.toPath().toAbsolutePath().normalize();
            if (!resolved.startsWith(basePath)) {
                platform.logger().warning("extensions.directory '" + config.extensionsDirectory()
                        + "' escapes plugin data folder; falling back to 'extensions'.");
                return new File(base, "extensions");
            }
        } catch (RuntimeException ignored) {
            return new File(base, "extensions");
        }
        return candidate;
    }

    private static Messages buildMessages(ConfigBundle resources, CoreConfig cfg) {
        return new Messages(
                resources.messagesByLocale(),
                cfg.locale(),
                cfg.primaryColor(),
                cfg.secondaryColor(),
                resources.fcolors()
        );
    }
}
