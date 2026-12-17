package org.misqzy.flectoneplaceholdercontrol.bukkit.integration;

import net.flectone.pulse.annotation.Pulse;
import net.flectone.pulse.constant.MessageFlag;
import net.flectone.pulse.listener.PulseListener;
import net.flectone.pulse.model.entity.FEntity;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.Event;
import net.flectone.pulse.model.event.lifecycle.EnableEvent;
import net.flectone.pulse.model.event.lifecycle.ReloadEvent;
import net.flectone.pulse.model.event.message.MessageFormattingEvent;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.event.server.ServiceRegisterEvent;
import org.bukkit.event.server.ServiceUnregisterEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.misqzy.flectoneplaceholdercontrol.bukkit.AddonMessages;
import org.misqzy.flectoneplaceholdercontrol.bukkit.BukkitPlayerAdapter;
import org.misqzy.flectoneplaceholdercontrol.bukkit.FlectonePlaceholderControlPlugin;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.Permissions;
import org.misqzy.flectoneplaceholdercontrol.common.config.IntegrationsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.integration.ExternalIntegration;
import org.misqzy.flectoneplaceholdercontrol.common.log.PluginLog;
import org.misqzy.flectoneplaceholdercontrol.common.module.NativeTagProcessor;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.platform.ScheduledTask;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Scheduler;

import java.lang.ref.WeakReference;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

/**
 * Hooks FlectonePulse's permanent {@link PulseListener} and Bukkit plugin/service
 * lifecycle events for:
 * <ul>
 *   <li>{@link ReloadEvent} (END) &amp; {@link EnableEvent} (READY) — resyncs modules, caches, and health summary</li>
 *   <li>{@link MessageFormattingEvent} (LOW) — resolves native {@code <fpc:key>} and {@code <rel_fpc:key>} tags
 *       directly inside FlectonePulse's message pipeline when {@code flectonepulse.native-tags} is enabled</li>
 *   <li>Optional plugin enable/disable &amp; Vault/LuckPerms service registration events — auto-recovers late-loading integrations</li>
 * </ul>
 */
public final class FlectonePulseLifecycleListener implements Listener {

    private static final long POLL_PERIOD_MILLIS = 1_000L;
    private static final int MAX_POLLS = 60;

    private static volatile FlectonePulseLifecycleListener activeInstance;

    private final JavaPlugin plugin;
    private final Scheduler scheduler;
    private final FlectonePlaceholderCore core;
    private final AtomicBoolean registered = new AtomicBoolean();
    private final AtomicBoolean resyncScheduled = new AtomicBoolean();
    private final AtomicReference<ScheduledTask> pollTask = new AtomicReference<>();
    private final AtomicInteger polls = new AtomicInteger();
    private volatile boolean closed;

    private FlectonePulseLifecycleListener(JavaPlugin plugin, Scheduler scheduler, FlectonePlaceholderCore core) {
        this.plugin = plugin;
        this.scheduler = scheduler;
        this.core = core;
    }

    public static void registerOnce(JavaPlugin plugin, Scheduler scheduler, FlectonePlaceholderCore core) {
        shutdown();
        FlectonePulseLifecycleListener listener = new FlectonePulseLifecycleListener(plugin, scheduler, core);
        activeInstance = listener;
        Bukkit.getPluginManager().registerEvents(listener, plugin);
        if (!listener.tryRegister(false) && FlectonePulseAccess.isPluginEnabled()) {
            listener.startPolling();
        }
    }

    public static void shutdown() {
        FlectonePulseLifecycleListener current = activeInstance;
        activeInstance = null;
        if (current != null) {
            current.closed = true;
            current.cancelPolling();
            HandlerList.unregisterAll(current);
        }
    }

    /** Retries FlectonePulse PulseListener registration on {@code /fpc reload} if initial startup polling timed out. */
    public static void retryHookIfNeeded() {
        FlectonePulseLifecycleListener current = activeInstance;
        if (current != null && current.isAlive() && !current.registered.get()) {
            if (!current.tryRegister(false) && FlectonePulseAccess.isPluginEnabled()) {
                current.startPolling();
            }
        }
    }

    private boolean isWatchedPlugin(String name) {
        if ("PlaceholderAPI".equals(name)) return true;
        for (ExternalIntegration integration : core.integrationRegistry().all().values()) {
            if (name.equals(integration.pluginName())) return true;
        }
        return false;
    }

    private boolean isAlive() {
        return !closed && this == activeInstance && plugin.isEnabled() && !core.isShutdown();
    }

    @EventHandler
    public void onPluginDisable(PluginDisableEvent event) {
        if (!isAlive()) return;
        String name = event.getPlugin().getName();
        if (FlectonePulseAccess.PLUGIN_NAME.equals(name)) {
            registered.set(false);
            cancelPolling();
            scheduleResyncDebounced();
        } else if (isWatchedPlugin(name)) {
            scheduleResyncDebounced();
        }
    }

    @EventHandler
    public void onPluginEnable(PluginEnableEvent event) {
        if (!isAlive()) return;
        String name = event.getPlugin().getName();
        if (FlectonePulseAccess.PLUGIN_NAME.equals(name)) {
            if (!tryRegister(true)) startPolling();
            scheduleResyncDebounced();
        } else if (isWatchedPlugin(name)) {
            scheduleResyncDebounced();
        }
    }

    @EventHandler
    public void onServiceRegister(ServiceRegisterEvent event) {
        if (!isAlive()) return;
        if (isWatchedService(event.getProvider().getService().getName())) {
            scheduleResyncDebounced();
        }
    }

    @EventHandler
    public void onServiceUnregister(ServiceUnregisterEvent event) {
        if (!isAlive()) return;
        if (isWatchedService(event.getProvider().getService().getName())) {
            scheduleResyncDebounced();
        }
    }

    private static boolean isWatchedService(String serviceClassName) {
        return serviceClassName.startsWith("net.milkbowl.vault.")
                || serviceClassName.equals("net.luckperms.api.LuckPerms");
    }

    private void scheduleResyncDebounced() {
        if (!isAlive() || !resyncScheduled.compareAndSet(false, true)) return;
        scheduler.runSyncLater(() -> {
            resyncScheduled.set(false);
            if (!isAlive()) return;
            core.resync();
            syncMiniPlaceholders();
        }, 100L);
    }

    private void syncMiniPlaceholders() {
        if (plugin instanceof FlectonePlaceholderControlPlugin fpc) {
            fpc.syncMiniPlaceholdersExpansion();
        }
    }

    private boolean tryRegister(boolean reportOnSuccess) {
        if (registered.get()) return true;
        if (!isAlive() || !FlectonePulseAccess.isPluginEnabled()) return false;
        if (!registered.compareAndSet(false, true)) return true;

        try {
            if (!Pulses.register(this)) {
                registered.set(false);
                return false;
            }
        } catch (LinkageError e) {
            plugin.getLogger().warning("Could not hook FlectonePulse events due to API incompatibility ("
                    + PluginLog.describe(e) + "); lifecycle sync and native tags disabled until restart.");
            return true;
        } catch (RuntimeException e) {
            registered.set(false);
            PluginLog.warn(plugin.getLogger(), "FlectonePulse event hook", e);
            return false;
        }

        cancelPolling();
        if (reportOnSuccess) triggerSyncLater();
        return true;
    }

    private void startPolling() {
        if (registered.get() || pollTask.get() != null || !isAlive()) return;
        polls.set(0);
        ScheduledTask task = scheduler.runSyncTimer(() -> {
            if (!isAlive() || tryRegister(true)) {
                cancelPolling();
            } else if (polls.incrementAndGet() >= MAX_POLLS) {
                cancelPolling();
                plugin.getLogger().warning("FlectonePulse did not become ready within " + MAX_POLLS + "s.");
            }
        }, POLL_PERIOD_MILLIS, POLL_PERIOD_MILLIS);
        if (!pollTask.compareAndSet(null, task)) {
            task.cancel();
        }
    }

    private void cancelPolling() {
        ScheduledTask task = pollTask.getAndSet(null);
        if (task != null) task.cancel();
    }

    private void triggerSyncLater() {
        if (!isAlive()) return;
        IntegrationsConfig cfg = core.integrations();
        if (cfg == null || !cfg.flectonePulseLifecycleSync()) return;
        scheduler.runSync(() -> {
            if (!isAlive()) return;
            core.resync();
            syncMiniPlaceholders();
            FlectonePulseHealthCheck.logSummary(plugin, core.integrations());
        });
    }

    private void onFlectonePulseReloaded(boolean successful, String failureMessage) {
        if (!isAlive()) return;
        IntegrationsConfig cfg = core.integrations();
        if (cfg == null || !cfg.flectonePulseLifecycleSync()) return;

        Logger logger = plugin.getLogger();
        if (successful) {
            if (core.config().debug()) {
                logger.info("[DEBUG] FlectonePulse reloaded, resyncing placeholder modules and caches.");
            }
        } else {
            logger.warning("FlectonePulse reload failed: " + (failureMessage != null ? failureMessage : "unknown error"));
        }
        triggerSyncLater();
    }

    private String processNativeTags(String message,
                                     UUID actualSenderUuid,
                                     UUID primaryUuid,
                                     String primaryName,
                                     UUID relTargetUuid,
                                     UUID relViewerUuid,
                                     boolean playerMessage) {
        if (!isAlive() || message == null || message.isEmpty()) return message;
        IntegrationsConfig cfg = core.integrations();
        if (cfg == null || !cfg.flectonePulseNativeTags()) return message;

        if (playerMessage) {
            Player actualSender = actualSenderUuid != null ? Bukkit.getPlayer(actualSenderUuid) : null;
            if (actualSender == null || !actualSender.hasPermission(Permissions.CHAT_TAGS)) {
                if (core.config().debug() && actualSender != null) {
                    plugin.getLogger().info("[DEBUG] Skipped native chat tags for " + actualSender.getName()
                            + " (missing permission " + Permissions.CHAT_TAGS + ").");
                }
                return message;
            }
        }

        Player primaryPlayer = primaryUuid != null ? Bukkit.getPlayer(primaryUuid) : null;
        Player relTargetPlayer = relTargetUuid != null ? Bukkit.getPlayer(relTargetUuid) : null;
        Player relViewerPlayer = relViewerUuid != null ? Bukkit.getPlayer(relViewerUuid) : null;
        String locale = relViewerPlayer != null
                ? AddonMessages.resolveLocale(core, relViewerPlayer)
                : (primaryPlayer != null ? AddonMessages.resolveLocale(core, primaryPlayer) : null);

        String identifier = core.config().placeholderIdentifier();
        int maxPasses = core.moduleController().maxNestedDepth();

        return NativeTagProcessor.process(
                message,
                identifier,
                key -> {
                    PlaceholderContext pCtx = primaryPlayer != null
                            ? PlaceholderContext.ofOnline(new BukkitPlayerAdapter(primaryPlayer), locale, key)
                            : (primaryUuid != null
                                ? PlaceholderContext.ofOffline(primaryUuid, primaryName, locale, key)
                                : PlaceholderContext.anonymous(locale, key));
                    return core.moduleController().resolve(key, pCtx);
                },
                key -> {
                    if (relTargetPlayer == null || relViewerPlayer == null) return null;
                    PlaceholderContext relCtx = PlaceholderContext.ofRelational(
                            new BukkitPlayerAdapter(relTargetPlayer),
                            new BukkitPlayerAdapter(relViewerPlayer),
                            locale,
                            key
                    );
                    return core.moduleController().resolveRelational(key, relCtx);
                },
                maxPasses
        );
    }

    public static final class Pulses implements PulseListener {
        private final WeakReference<FlectonePulseLifecycleListener> owner;

        private Pulses(FlectonePulseLifecycleListener owner) {
            this.owner = new WeakReference<>(owner);
        }

        static boolean register(FlectonePulseLifecycleListener owner) {
            ListenerRegistry registry = FlectonePulseAccess.tryGet(ListenerRegistry.class);
            if (registry == null) return false;
            registry.registerPermanent(new Pulses(owner));
            return true;
        }

        private FlectonePulseLifecycleListener liveOwner() {
            FlectonePulseLifecycleListener o = owner.get();
            return (o != null && o.isAlive()) ? o : null;
        }

        @Pulse(priority = Event.Priority.MONITOR)
        public Event onReload(ReloadEvent event) {
            FlectonePulseLifecycleListener o = liveOwner();
            if (o != null && event.type() == ReloadEvent.Type.END) {
                o.onFlectonePulseReloaded(event.isSuccessful(),
                        event.reloadException() != null ? event.reloadException().getMessage() : null);
            }
            return event;
        }

        @Pulse(priority = Event.Priority.MONITOR)
        public Event onEnable(EnableEvent event) {
            FlectonePulseLifecycleListener o = liveOwner();
            if (o != null && event.type() == EnableEvent.Type.READY) o.triggerSyncLater();
            return event;
        }

        @Pulse(priority = Event.Priority.LOW)
        public Event onMessageFormatting(MessageFormattingEvent event) {
            FlectonePulseLifecycleListener o = liveOwner();
            if (o == null || event.cancelled()) return event;

            MessageContext ctx = event.context();
            String message = ctx.message();
            if (message == null || message.indexOf('<') < 0 || message.indexOf(':') < 0) return event;

            FEntity sender = ctx.sender();
            FPlayer receiver = ctx.receiver();
            boolean useSender = ctx.isFlag(MessageFlag.PLACEHOLDER_CONTEXT_SENDER);
            FEntity primary = useSender ? sender : receiver;

            UUID actualSenderUuid = sender != null ? sender.uuid() : null;
            UUID primaryUuid = primary != null ? primary.uuid() : null;
            String primaryName = primary != null ? primary.name() : null;
            // Relational <rel_fpc:...> tags always evaluate target=sender as seen by viewer=receiver.
            UUID relTargetUuid = actualSenderUuid;
            UUID relViewerUuid = receiver != null ? receiver.uuid() : null;
            boolean isUserMessage = ctx.isFlag(MessageFlag.PLAYER_MESSAGE);

            String updated = o.processNativeTags(message, actualSenderUuid, primaryUuid, primaryName,
                    relTargetUuid, relViewerUuid, isUserMessage);
            return updated != null && !updated.equals(message)
                    ? event.withContext(ctx.withMessage(updated))
                    : event;
        }
    }
}
