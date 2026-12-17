package org.misqzy.flectoneplaceholdercontrol.bukkit.integration.external;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.misqzy.flectoneplaceholdercontrol.bukkit.AddonMessages;
import org.misqzy.flectoneplaceholdercontrol.bukkit.BukkitPlayerAdapter;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.log.PluginLog;
import org.misqzy.flectoneplaceholdercontrol.common.module.ModuleStatus;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Optional reverse bridge that publishes FlectonePlaceholderControl placeholders
 * as a native MiniPlaceholders {@code Expansion} when MiniPlaceholders is installed
 * and {@code integrations.miniplaceholders.register-expansion} is enabled.
 *
 * <p>Registers:</p>
 * <ul>
 *   <li>Direct tags for every active exact placeholder key (e.g. {@code <fpc_server_tps>}, {@code <fpc_stat_health>})</li>
 *   <li>Universal dynamic dispatchers: {@code <fpc_p:key>}, {@code <fpc_g:key>}, {@code <fpc_rel:key>}</li>
 * </ul>
 *
 * <p>Uses reflection over MiniPlaceholders v2/v3 and server-side unrelocated Adventure
 * interfaces so no compile-time dependency or hard MiniPlaceholders requirement is introduced.</p>
 */
public final class MiniPlaceholdersExpansionBridge {

    private final FlectonePlaceholderCore core;
    private final Logger logger;

    private volatile Object registeredExpansion;
    private volatile Method unregisterMethod;
    private volatile boolean registered;
    private volatile String lastError = "";

    public MiniPlaceholdersExpansionBridge(FlectonePlaceholderCore core, Logger logger) {
        this.core = core;
        this.logger = logger;
    }

    public boolean isRegistered() {
        return registered;
    }

    public String lastError() {
        return lastError;
    }

    /** Rebuilds and (re-)registers or unregisters the MiniPlaceholders expansion based on live config. */
    public synchronized void sync() {
        unregister();

        if (!Bukkit.getPluginManager().isPluginEnabled("MiniPlaceholders")) {
            lastError = "";
            return;
        }
        if (!core.integrations().isExternalEnabled("miniplaceholders")) {
            lastError = "";
            return;
        }
        ConfigView mpCfg = core.integrations().externalSection("miniplaceholders");
        if (mpCfg != null && !mpCfg.getBoolean("register-expansion", true)) {
            lastError = "";
            return;
        }

        String identifier = core.config().placeholderIdentifier();
        try {
            String kyori = String.join(".", "net", "kyori", "adventure");
            Class<?> expansionClass = Class.forName("io.github.miniplaceholders.api.Expansion");
            Class<?> builderClass = Class.forName("io.github.miniplaceholders.api.Expansion$Builder");
            Class<?> tagClass = Class.forName(kyori + ".text.minimessage.tag.Tag");
            Class<?> queueClass = Class.forName(kyori + ".text.minimessage.tag.resolver.ArgumentQueue");
            Class<?> componentLikeClass = Class.forName(kyori + ".text.ComponentLike");
            Class<?> miniMessageClass = Class.forName(kyori + ".text.minimessage.MiniMessage");

            Object serverMini = miniMessageClass.getMethod("miniMessage").invoke(null);
            Method deserializeMini = miniMessageClass.getMethod("deserialize", String.class);
            Method selfClosingInserting = tagClass.getMethod("selfClosingInserting", componentLikeClass);
            Method hasNext = queueClass.getMethod("hasNext");
            Method pop = queueClass.getMethod("pop");
            Class<?> argumentClass = Class.forName(kyori + ".text.minimessage.tag.Tag$Argument");
            Method argValue = argumentClass.getMethod("value");

            Object builder = expansionClass.getMethod("builder", String.class).invoke(null, identifier);

            Method globalMethod = findBuilderMethod(builderClass, "globalPlaceholder", 2);
            Method audienceMethod = findBuilderMethod(builderClass, "audiencePlaceholder", 2);
            Method relationalMethod = findBuilderMethod(builderClass, "relationalPlaceholder", 2);
            if (globalMethod == null || audienceMethod == null) {
                lastError = "Unsupported MiniPlaceholders Expansion.Builder API";
                return;
            }

            TagFactory tagFactory = (resolved) -> {
                if (resolved == null) return null;
                Object comp = deserializeMini.invoke(serverMini, resolved);
                return selfClosingInserting.invoke(null, comp);
            };
            QueueReader queueReader = (queue) -> {
                if (queue == null) return "";
                StringBuilder sb = new StringBuilder();
                while ((Boolean) hasNext.invoke(queue)) {
                    Object arg = pop.invoke(queue);
                    String val = (String) argValue.invoke(arg);
                    if (!sb.isEmpty()) sb.append(':');
                    sb.append(val);
                }
                return sb.toString();
            };

            // 1. Universal dynamic dispatchers: <id_p:key>, <id_g:key>, <id_rel:key>
            registerHandler(builder, audienceMethod, "p", (target, viewer, argKey) ->
                    resolveStandard(target, argKey), queueClass, queueReader, tagFactory);
            registerHandler(builder, globalMethod, "g", (target, viewer, argKey) ->
                    resolveStandard(null, argKey), queueClass, queueReader, tagFactory);
            if (relationalMethod != null) {
                registerHandler(builder, relationalMethod, "rel", this::resolveRelational,
                        queueClass, queueReader, tagFactory);
            }

            // 2. Direct tags for every active exact placeholder key (<id_<key>>)
            PlaceholderModuleController ctrl = core.moduleController();
            Set<String> seenGlobalOrAudience = new LinkedHashSet<>();
            seenGlobalOrAudience.add("p");
            seenGlobalOrAudience.add("g");
            Set<String> seenRel = new LinkedHashSet<>();
            seenRel.add("rel");

            for (Map.Entry<String, PlaceholderModule> entry : ctrl.allModules().entrySet()) {
                String modId = entry.getKey();
                if (ctrl.statusOf(modId) != ModuleStatus.ENABLED) continue;
                PlaceholderModule mod = entry.getValue();
                Set<String> disabled = core.placeholdersConfig().disabledPlaceholders(modId);

                for (String key : mod.exactKeys()) {
                    if (key == null || key.isBlank() || disabled.contains(key)) continue;
                    if (!isSafeMiniTagKey(key) || !seenGlobalOrAudience.add(key)) continue;
                    PlaceholderModule.CacheScope scope = mod.cacheScope(key, false);
                    boolean isGlobal = scope == PlaceholderModule.CacheScope.GLOBAL
                            || scope == PlaceholderModule.CacheScope.PER_LOCALE;
                    Method targetMethod = isGlobal ? globalMethod : audienceMethod;
                    registerHandler(builder, targetMethod, key, (target, viewer, extra) -> {
                        String fullKey = extra.isEmpty() ? key : key + "_" + extra;
                        return resolveStandard(target, fullKey);
                    }, queueClass, queueReader, tagFactory);
                }

                if (relationalMethod != null) {
                    for (String relKey : mod.relationalKeys()) {
                        if (relKey == null || relKey.isBlank() || disabled.contains(relKey)) continue;
                        if (!isSafeMiniTagKey(relKey) || !seenRel.add(relKey)) continue;
                        registerHandler(builder, relationalMethod, relKey, (target, viewer, extra) -> {
                            String fullKey = extra.isEmpty() ? relKey : relKey + "_" + extra;
                            return resolveRelational(target, viewer, fullKey);
                        }, queueClass, queueReader, tagFactory);
                    }
                }
            }

            Object expansion = builderClass.getMethod("build").invoke(builder);
            expansionClass.getMethod("register").invoke(expansion);
            this.registeredExpansion = expansion;
            this.unregisterMethod = expansionClass.getMethod("unregister");
            this.registered = true;
            this.lastError = "";
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            this.registeredExpansion = null;
            this.unregisterMethod = null;
            this.registered = false;
            this.lastError = PluginLog.describe(e);
            if (core.config().debug() && logger != null) {
                logger.info("[DEBUG] MiniPlaceholders reverse expansion skipped: " + lastError);
            }
        }
    }

    public synchronized void unregister() {
        Object exp = this.registeredExpansion;
        Method unreg = this.unregisterMethod;
        this.registeredExpansion = null;
        this.unregisterMethod = null;
        this.registered = false;
        if (exp != null && unreg != null) {
            try {
                unreg.invoke(exp);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            }
        }
    }

    private String resolveStandard(Player player, String key) {
        if (core.isShutdown() || key == null || key.isBlank()) return null;
        String locale = player != null ? AddonMessages.resolveLocale(core, player) : null;
        PlaceholderContext ctx = player != null
                ? PlaceholderContext.ofOnline(new BukkitPlayerAdapter(player), locale, key)
                : PlaceholderContext.anonymous(locale, key);
        return core.moduleController().resolve(key, ctx);
    }

    private String resolveRelational(Player target, Player viewer, String key) {
        if (core.isShutdown() || target == null || viewer == null || key == null || key.isBlank()) return null;
        String locale = AddonMessages.resolveLocale(core, viewer);
        PlaceholderContext ctx = PlaceholderContext.ofRelational(
                new BukkitPlayerAdapter(target),
                new BukkitPlayerAdapter(viewer),
                locale,
                key
        );
        return core.moduleController().resolveRelational(key, ctx);
    }

    @FunctionalInterface
    private interface ResolverFn {
        String resolve(Player target, Player viewer, String argKey);
    }

    @FunctionalInterface
    private interface TagFactory {
        Object toTag(String resolved) throws ReflectiveOperationException;
    }

    @FunctionalInterface
    private interface QueueReader {
        String readAll(Object queue) throws ReflectiveOperationException;
    }

    private static void registerHandler(Object builder, Method builderMethod, String key, ResolverFn fn,
                                        Class<?> queueClass, QueueReader queueReader, TagFactory tagFactory)
            throws ReflectiveOperationException {
        Class<?> fnInterface = builderMethod.getParameterTypes()[1];
        InvocationHandler handler = (proxy, method, args) -> {
            if ("toString".equals(method.getName())) return "FPCMiniPlaceholder(" + key + ")";
            if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
            if ("equals".equals(method.getName())) return proxy == args[0];

            Player firstPlayer = null;
            Player secondPlayer = null;
            Object queue = null;
            if (args != null) {
                for (Object arg : args) {
                    if (arg == null) continue;
                    if (queueClass.isInstance(arg)) {
                        queue = arg;
                    } else if (arg instanceof Player p) {
                        if (firstPlayer == null) firstPlayer = p;
                        else if (secondPlayer == null) secondPlayer = p;
                    }
                }
            }
            String extra = queueReader.readAll(queue);
            String resolved = fn.resolve(firstPlayer, secondPlayer, extra);
            return tagFactory.toTag(resolved);
        };
        Object proxy = Proxy.newProxyInstance(fnInterface.getClassLoader(), new Class<?>[]{fnInterface}, handler);
        builderMethod.invoke(builder, key, proxy);
    }

    private static Method findBuilderMethod(Class<?> builderClass, String name, int paramCount) {
        for (Method m : builderClass.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == paramCount
                    && m.getParameterTypes()[0] == String.class
                    && m.getParameterTypes()[1].isInterface()) {
                return m;
            }
        }
        return null;
    }

    private static boolean isSafeMiniTagKey(String key) {
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-';
            if (!ok) return false;
        }
        return !key.isEmpty();
    }
}
