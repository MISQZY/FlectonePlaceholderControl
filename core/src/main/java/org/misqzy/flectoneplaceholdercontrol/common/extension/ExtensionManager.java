package org.misqzy.flectoneplaceholdercontrol.common.extension;

import org.misqzy.flectoneplaceholdercontrol.api.FlectonePlaceholderControlAPI;
import org.misqzy.flectoneplaceholdercontrol.api.extension.ExtensionContext;
import org.misqzy.flectoneplaceholdercontrol.api.extension.ExtensionInfo;
import org.misqzy.flectoneplaceholdercontrol.api.extension.ExtensionStatus;
import org.misqzy.flectoneplaceholdercontrol.api.extension.PlaceholderExtension;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.config.IntegrationsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.integration.IntegrationRegistry;
import org.misqzy.flectoneplaceholdercontrol.common.integration.IntegrationStatus;
import org.misqzy.flectoneplaceholdercontrol.common.lang.MessageLookup;
import org.misqzy.flectoneplaceholdercontrol.common.log.PluginLog;
import org.misqzy.flectoneplaceholdercontrol.common.module.ModuleMetrics;
import org.misqzy.flectoneplaceholdercontrol.common.module.ModuleStatus;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.UUID;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.logging.Logger;

/**
 * Discovers, loads, manages, and cleanly unloads external {@link PlaceholderExtension}
 * JARs dropped into the {@code extensions/} folder — modeled on PlaceholderAPI's
 * expansion system while integrating natively with {@link PlaceholderModuleController}
 * and {@link IntegrationRegistry}.
 *
 * <p>Discovery order per JAR:</p>
 * <ol>
 *   <li>Standard Java SPI ({@code META-INF/services/org.misqzy.flectoneplaceholdercontrol.api.extension.PlaceholderExtension})</li>
 *   <li>Automatic class scan fallback for concrete {@link PlaceholderExtension} implementations with a public no-arg constructor</li>
 * </ol>
 */
public final class ExtensionManager {

    private final Platform platform;
    private final FlectonePlaceholderCore core;
    private final FlectonePlaceholderControlAPI api;
    private final ClassLoader parentClassLoader;

    private final List<LoadedExtension> loaded = new ArrayList<>();
    private volatile List<ExtensionInfo> infos = List.of();

    private record LoadedExtension(
            PlaceholderExtension extension,
            ExtensionClassLoader classLoader,
            List<String> registeredModuleIds
    ) {}

    public ExtensionManager(Platform platform,
                            FlectonePlaceholderCore core,
                            FlectonePlaceholderControlAPI api,
                            ClassLoader parentClassLoader) {
        this.platform = platform;
        this.core = core;
        this.api = api;
        this.parentClassLoader = parentClassLoader;
    }

    /**
     * Unloads any previously loaded extensions, scans {@code extensionsDir} for
     * {@code *.jar} files, instantiates valid extensions, and registers their
     * {@link PlaceholderModule}s into {@link PlaceholderModuleController}.
     */
    private static final Set<String> WINDOWS_RESERVED_NAMES = Set.of(
            "con", "prn", "aux", "nul",
            "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9",
            "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9"
    );

    public synchronized List<ExtensionInfo> reloadAll(File extensionsDir, boolean enabled) {
        unloadAll(false);

        if (!enabled) {
            core.moduleController().resync();
            this.infos = List.of();
            return this.infos;
        }

        if (!extensionsDir.exists() && !extensionsDir.mkdirs()) {
            platform.logger().warning("Could not create extensions directory: " + extensionsDir);
            core.moduleController().resync();
            this.infos = List.of();
            return this.infos;
        }

        File[] jars = extensionsDir.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".jar"));
        if (jars == null || jars.length == 0) {
            core.moduleController().resync();
            this.infos = List.of();
            return this.infos;
        }

        Arrays.sort(jars, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));

        Map<String, ExtensionInfo> seenIds = new LinkedHashMap<>();
        List<ExtensionInfo> report = new ArrayList<>();
        PlaceholderModuleController controller = core.moduleController();
        IntegrationRegistry integrationRegistry = core.integrationRegistry();
        IntegrationsConfig integrationsConfig = core.integrations();

        for (File jarFile : jars) {
            loadJar(jarFile, extensionsDir, controller, integrationRegistry, integrationsConfig, seenIds, report);
        }

        // Apply config once after all extension modules are registered.
        controller.resync();

        this.infos = List.copyOf(report);
        return this.infos;
    }

    /** Unregisters all extension-contributed modules, runs {@code onUnload()}, and closes all JAR classloaders. */
    public synchronized void unloadAll() {
        unloadAll(true);
    }

    /** Unregisters all extension-contributed modules, optionally skipping intermediate controller resync. */
    public synchronized void unloadAll(boolean resyncAfter) {
        PlaceholderModuleController controller = core.moduleController();
        Set<ExtensionClassLoader> classLoaders = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        List<String> allModuleIds = new ArrayList<>();

        for (int i = loaded.size() - 1; i >= 0; i--) {
            LoadedExtension entry = loaded.get(i);
            classLoaders.add(entry.classLoader());
            allModuleIds.addAll(entry.registeredModuleIds());
        }

        if (!allModuleIds.isEmpty()) {
            try {
                controller.unregisterModules(allModuleIds, resyncAfter);
            } catch (RuntimeException e) {
                PluginLog.warn(platform.logger(), "Extension modules batch unregister", e);
            }
        }

        for (int i = loaded.size() - 1; i >= 0; i--) {
            LoadedExtension entry = loaded.get(i);
            try {
                entry.extension().onUnload();
            } catch (RuntimeException | LinkageError e) {
                PluginLog.warn(platform.logger(), "Extension unload (" + entry.extension().id() + ")", e);
            }
        }
        for (ExtensionClassLoader cl : classLoaders) {
            closeQuietly(cl, "extension");
        }
        loaded.clear();
        infos = List.of();
    }

    /** Immutable snapshot of all extension JARs inspected during the last load/reload. */
    public List<ExtensionInfo> extensions() {
        return infos;
    }

    public int loadedCount() {
        int count = 0;
        for (ExtensionInfo info : infos) {
            if (info.status() == ExtensionStatus.LOADED) count++;
        }
        return count;
    }

    private void loadJar(File jarFile,
                         File extensionsDir,
                         PlaceholderModuleController controller,
                         IntegrationRegistry integrationRegistry,
                         IntegrationsConfig integrationsConfig,
                         Map<String, ExtensionInfo> seenIds,
                         List<ExtensionInfo> report) {
        String fileName = jarFile.getName();
        ExtensionClassLoader classLoader = null;
        boolean keepClassLoaderOpen = false;

        try {
            URL jarUrl = jarFile.toURI().toURL();
            classLoader = new ExtensionClassLoader(jarUrl, parentClassLoader);

            List<PlaceholderExtension> discovered = discoverExtensions(jarFile, classLoader);
            if (discovered.isEmpty()) {
                report.add(new ExtensionInfo(
                        stripJarSuffix(fileName), fileName, "?", "unknown", fileName,
                        ExtensionStatus.FAILED, List.of(), "No PlaceholderExtension implementation found in JAR"
                ));
                return;
            }

            for (PlaceholderExtension ext : discovered) {
                loadSingleExtension(ext, fileName, extensionsDir, classLoader, controller,
                        integrationRegistry, integrationsConfig, seenIds, report);
                if (!loaded.isEmpty() && loaded.getLast().classLoader() == classLoader) {
                    keepClassLoaderOpen = true;
                }
            }
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError err) throw err;
            PluginLog.error(platform.logger(), "Extension load (" + fileName + ")", t);
            report.add(new ExtensionInfo(
                    stripJarSuffix(fileName), fileName, "?", "unknown", fileName,
                    ExtensionStatus.FAILED, List.of(), PluginLog.describe(t)
            ));
        } finally {
            if (classLoader != null && !keepClassLoaderOpen) {
                closeQuietly(classLoader, fileName);
            }
        }
    }

    private void loadSingleExtension(PlaceholderExtension ext,
                                     String fileName,
                                     File extensionsDir,
                                     ExtensionClassLoader classLoader,
                                     PlaceholderModuleController controller,
                                     IntegrationRegistry integrationRegistry,
                                     IntegrationsConfig integrationsConfig,
                                     Map<String, ExtensionInfo> seenIds,
                                     List<ExtensionInfo> report) {
        String id = stripJarSuffix(fileName).toLowerCase(Locale.ROOT);
        String name = fileName;
        String version = "0.0.0";
        String author = "unknown";
        boolean onLoadCalled = false;
        Set<String> registeredIds = new LinkedHashSet<>();

        try {
            id = normalizeId(ext.id(), fileName);
            name = safeString(ext.name(), id);
            version = safeString(ext.version(), "0.0.0");
            author = safeString(ext.author(), "unknown");

            if (seenIds.containsKey(id)) {
                ExtensionInfo dup = new ExtensionInfo(
                        id, name, version, author, fileName,
                        ExtensionStatus.DUPLICATE_ID, List.of(), "Duplicate extension id: " + id
                );
                report.add(dup);
                platform.logger().warning("Skipping duplicate extension '" + id + "' from " + fileName);
                return;
            }

            String missingPlugin = findMissingPlugin(ext);
            if (missingPlugin != null) {
                ExtensionInfo info = new ExtensionInfo(
                        id, name, version, author, fileName,
                        ExtensionStatus.MISSING_DEPENDENCY, List.of(), "Missing required plugin: " + missingPlugin
                );
                seenIds.put(id, info);
                report.add(info);
                return;
            }

            String inactiveIntegration = findInactiveIntegration(ext, integrationRegistry, integrationsConfig);
            if (inactiveIntegration != null) {
                ExtensionInfo info = new ExtensionInfo(
                        id, name, version, author, fileName,
                        ExtensionStatus.DISABLED_BY_INTEGRATION, List.of(), "Integration inactive: " + inactiveIntegration
                );
                seenIds.put(id, info);
                report.add(info);
                return;
            }

            ExtensionContext ctx = createContext(id, safeExtensionDataFolder(extensionsDir, id), registeredIds);
            onLoadCalled = true;
            ext.onLoad(ctx);

            List<PlaceholderModule> modules = ext.createModules(ctx);
            if (modules != null) {
                for (PlaceholderModule module : modules) {
                    if (module == null || module.id() == null || module.id().isBlank()) continue;
                    if (controller.registerModule(module, false)) {
                        registeredIds.add(module.id().toLowerCase(Locale.ROOT));
                    } else {
                        platform.logger().warning("Extension '" + id + "' tried to register duplicate module id '" + module.id() + "' - skipped.");
                    }
                }
            }

            List<String> moduleList = List.copyOf(registeredIds);
            loaded.add(new LoadedExtension(ext, classLoader, moduleList));

            ExtensionInfo info = new ExtensionInfo(
                    id, name, version, author, fileName,
                    ExtensionStatus.LOADED, moduleList, ""
            );
            seenIds.put(id, info);
            report.add(info);

            platform.logger().info("Loaded extension " + name + " v" + version + " by " + author
                    + " (" + fileName + ", modules: " + moduleList + ")");
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError err) throw err;
            if (!registeredIds.isEmpty()) {
                try {
                    controller.unregisterModules(registeredIds, false);
                } catch (RuntimeException | LinkageError ignored) {
                    // Best-effort rollback
                }
            }
            if (onLoadCalled) {
                try {
                    ext.onUnload();
                } catch (RuntimeException | LinkageError ignored) {
                    // Best-effort rollback
                }
            }
            PluginLog.error(platform.logger(), "Extension load (" + id + " from " + fileName + ")", t);
            ExtensionInfo failed = new ExtensionInfo(
                    id, name, version, author, fileName,
                    ExtensionStatus.FAILED, List.of(), PluginLog.describe(t)
            );
            seenIds.putIfAbsent(id, failed);
            report.add(failed);
        }
    }

    private List<PlaceholderExtension> discoverExtensions(File jarFile, ExtensionClassLoader classLoader) throws IOException {
        List<PlaceholderExtension> viaSpi = new ArrayList<>();
        if (classLoader.findResource("META-INF/services/" + PlaceholderExtension.class.getName()) != null) {
            ServiceLoader<PlaceholderExtension> loader = ServiceLoader.load(PlaceholderExtension.class, classLoader);
            loader.stream()
                    // Filter classloader BEFORE instantiating to prevent running parent classpath providers.
                    .filter(provider -> provider.type().getClassLoader() == classLoader)
                    .forEach(provider -> viaSpi.add(provider.get()));
            if (!viaSpi.isEmpty()) {
                return viaSpi;
            }
        }

        // Fallback: PAPI-style scan of classes inside the JAR.
        List<PlaceholderExtension> viaScan = new ArrayList<>();
        Throwable firstInstantiationFailure = null;
        try (JarFile jar = new JarFile(jarFile)) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.endsWith(".class") || name.startsWith("META-INF/") || name.equals("module-info.class") || name.contains("$")) {
                    continue;
                }
                String className = name.substring(0, name.length() - ".class".length()).replace('/', '.');
                Class<?> candidate;
                try {
                    candidate = Class.forName(className, false, classLoader);
                } catch (Throwable t) {
                    if (t instanceof VirtualMachineError err) throw err;
                    continue;
                }
                if (candidate.getClassLoader() != classLoader) continue;
                int mods = candidate.getModifiers();
                if (candidate.isInterface() || Modifier.isAbstract(mods) || !Modifier.isPublic(mods)) continue;
                if (!PlaceholderExtension.class.isAssignableFrom(candidate)) continue;

                try {
                    Constructor<?> ctor = candidate.getDeclaredConstructor();
                    if (!Modifier.isPublic(ctor.getModifiers())) continue;
                    viaScan.add((PlaceholderExtension) ctor.newInstance());
                } catch (ReflectiveOperationException e) {
                    if (firstInstantiationFailure == null) firstInstantiationFailure = e;
                    PluginLog.warn(platform.logger(), "Instantiate extension class " + className, e);
                }
            }
        }
        if (viaScan.isEmpty() && firstInstantiationFailure != null) {
            throw new IllegalStateException("Failed to instantiate PlaceholderExtension: "
                    + PluginLog.describe(firstInstantiationFailure), firstInstantiationFailure);
        }
        return viaScan;
    }

    private String findMissingPlugin(PlaceholderExtension ext) {
        if (ext.requiredPlugins() == null) return null;
        for (String pluginName : ext.requiredPlugins()) {
            if (pluginName != null && !pluginName.isBlank() && !platform.isPluginEnabled(pluginName)) {
                return pluginName;
            }
        }
        return null;
    }

    private String findInactiveIntegration(PlaceholderExtension ext,
                                           IntegrationRegistry registry,
                                           IntegrationsConfig config) {
        if (ext.requiredIntegrations() == null) return null;
        for (String integrationId : ext.requiredIntegrations()) {
            if (integrationId != null && !integrationId.isBlank() && !registry.isActive(integrationId, config)) {
                return integrationId;
            }
        }
        return null;
    }

    private ExtensionContext createContext(String extensionId, File extDataFolder, Set<String> ownedModuleIds) {
        FlectonePlaceholderControlAPI scopedApi = new ScopedExtensionApi(api, ownedModuleIds);
        Logger extLogger = Logger.getLogger(platform.logger().getName() + ".ext." + extensionId);
        extLogger.setParent(platform.logger());
        return new ExtensionContext() {
            @Override public File dataFolder() { return extDataFolder; }
            @Override public Logger logger() { return extLogger; }
            @Override public Platform platform() { return platform; }
            @Override public FlectonePlaceholderControlAPI api() { return scopedApi; }
            @Override public ConfigView moduleConfig(String moduleId) { return core.placeholdersConfig().moduleSection(moduleId); }
            @Override public IntegrationsConfig integrations() { return core.integrations(); }
            @Override public MessageLookup messages() { return core.messages(); }
        };
    }

    /**
     * Scopes {@link FlectonePlaceholderControlAPI} for an extension so any modules
     * registered imperatively inside {@code onLoad()} are tracked and automatically
     * cleaned up on unload/reload, and an extension cannot unregister other modules.
     */
    private static final class ScopedExtensionApi implements FlectonePlaceholderControlAPI {
        private final FlectonePlaceholderControlAPI delegate;
        private final Set<String> ownedModuleIds;

        ScopedExtensionApi(FlectonePlaceholderControlAPI delegate, Set<String> ownedModuleIds) {
            this.delegate = delegate;
            this.ownedModuleIds = ownedModuleIds;
        }

        @Override
        public boolean registerModule(PlaceholderModule module) {
            boolean ok = delegate.registerModule(module);
            if (ok && module != null && module.id() != null) {
                synchronized (ownedModuleIds) {
                    ownedModuleIds.add(module.id().toLowerCase(Locale.ROOT));
                }
            }
            return ok;
        }

        @Override
        public boolean unregisterModule(String moduleId) {
            if (moduleId == null || moduleId.isBlank()) return false;
            String id = moduleId.toLowerCase(Locale.ROOT);
            synchronized (ownedModuleIds) {
                if (!ownedModuleIds.contains(id)) return false;
                boolean ok = delegate.unregisterModule(id);
                if (ok) ownedModuleIds.remove(id);
                return ok;
            }
        }

        @Override public boolean isModuleEnabled(String moduleId) { return delegate.isModuleEnabled(moduleId); }
        @Override public ModuleStatus moduleStatus(String moduleId) { return delegate.moduleStatus(moduleId); }
        @Override public Map<String, ModuleStatus> moduleStatuses() { return delegate.moduleStatuses(); }
        @Override public boolean isIntegrationActive(String integrationId) { return delegate.isIntegrationActive(integrationId); }
        @Override public IntegrationStatus integrationStatus(String integrationId) { return delegate.integrationStatus(integrationId); }
        @Override public Map<String, IntegrationStatus> integrationStatuses() { return delegate.integrationStatuses(); }
        @Override public List<ExtensionInfo> extensions() { return delegate.extensions(); }
        @Override public Map<String, ModuleMetrics.Snapshot> moduleMetrics() { return delegate.moduleMetrics(); }
        @Override public String placeholderIdentifier() { return delegate.placeholderIdentifier(); }
        @Override public String resolve(String key, PlaceholderContext context) { return delegate.resolve(key, context); }
        @Override public String resolveRelational(String key, PlaceholderContext context) { return delegate.resolveRelational(key, context); }
        @Override public String parseNested(PlaceholderContext context, String input) { return delegate.parseNested(context, input); }
        @Override public void invalidatePlayer(UUID playerUuid) { delegate.invalidatePlayer(playerUuid); }
        @Override public void invalidateModule(String moduleId) { delegate.invalidateModule(moduleId); }
        @Override public void invalidateAllCaches() { delegate.invalidateAllCaches(); }
        @Override public String getGlobalVariable(String key) { return delegate.getGlobalVariable(key); }
        @Override public void setGlobalVariable(String key, String value, long ttlMillis) { delegate.setGlobalVariable(key, value, ttlMillis); }
        @Override public boolean deleteGlobalVariable(String key) { return delegate.deleteGlobalVariable(key); }
        @Override public String getPlayerVariable(UUID playerUuid, String key) { return delegate.getPlayerVariable(playerUuid, key); }
        @Override public void setPlayerVariable(UUID playerUuid, String key, String value, long ttlMillis) { delegate.setPlayerVariable(playerUuid, key, value, ttlMillis); }
        @Override public boolean deletePlayerVariable(UUID playerUuid, String key) { return delegate.deletePlayerVariable(playerUuid, key); }
    }

    private void closeQuietly(ExtensionClassLoader classLoader, String label) {
        try {
            classLoader.close();
        } catch (IOException e) {
            PluginLog.warn(platform.logger(), "Close extension classloader (" + label + ")", e);
        }
    }

    private static File safeExtensionDataFolder(File extensionsDir, String id) {
        String sanitized = id.replaceAll("[^a-z0-9._-]", "_");
        while (sanitized.startsWith(".")) {
            sanitized = sanitized.substring(1);
        }
        while (sanitized.endsWith(".") || sanitized.endsWith(" ")) {
            sanitized = sanitized.substring(0, sanitized.length() - 1);
        }
        if (sanitized.isEmpty() || sanitized.equals("..")) {
            sanitized = "extension";
        }
        String baseName = sanitized.contains(".") ? sanitized.substring(0, sanitized.indexOf('.')) : sanitized;
        if (WINDOWS_RESERVED_NAMES.contains(baseName.toLowerCase(Locale.ROOT))) {
            sanitized = "ext_" + sanitized;
        }
        return new File(extensionsDir, sanitized);
    }

    private static String normalizeId(String rawId, String fileName) {
        if (rawId == null || rawId.isBlank()) return stripJarSuffix(fileName).toLowerCase(Locale.ROOT);
        return rawId.trim().toLowerCase(Locale.ROOT);
    }

    private static String stripJarSuffix(String fileName) {
        return fileName.toLowerCase(Locale.ROOT).endsWith(".jar")
                ? fileName.substring(0, fileName.length() - 4)
                : fileName;
    }

    private static String safeString(String value, String def) {
        return value != null && !value.isBlank() ? value.trim() : def;
    }
}
