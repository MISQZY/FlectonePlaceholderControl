package org.misqzy.flectoneplaceholdercontrol.bukkit;

import net.flectone.pulse.scheduler.TaskScheduler;
import org.bukkit.Bukkit;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.FlectonePulseAccess;
import org.misqzy.flectoneplaceholdercontrol.common.platform.ScheduledTask;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Scheduler;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * {@link Scheduler} backed natively by FlectonePulse's Folia-compatible
 * {@link TaskScheduler}, falling back cleanly to Bukkit's scheduler if
 * FlectonePulse is temporarily reloading.
 */
public final class BukkitScheduler implements Scheduler {

    private static final long MILLIS_PER_TICK = 50L;

    private final JavaPlugin plugin;
    private final Set<ScheduledTask> activeTasks = ConcurrentHashMap.newKeySet();

    public BukkitScheduler(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void runAsync(Runnable task) {
        if (!plugin.isEnabled() || task == null) return;
        TaskScheduler fp = flectoneScheduler();
        if (fp != null) {
            try {
                fp.runAsync(task::run);
                return;
            } catch (RuntimeException | LinkageError ignored) {
                // Fall back to Bukkit scheduler below
            }
        }
        try {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
        } catch (IllegalPluginAccessException ignored) {
            // Plugin disabled concurrently
        }
    }

    @Override
    public void runSync(Runnable task) {
        if (!plugin.isEnabled() || task == null) return;
        if (Bukkit.isPrimaryThread()) {
            task.run();
            return;
        }
        TaskScheduler fp = flectoneScheduler();
        if (fp != null) {
            try {
                fp.runSync(task::run);
                return;
            } catch (RuntimeException | LinkageError ignored) {
                // Fall back to Bukkit scheduler below
            }
        }
        try {
            Bukkit.getScheduler().runTask(plugin, task);
        } catch (IllegalPluginAccessException ignored) {
            // Plugin disabled concurrently
        }
    }

    @Override
    public ScheduledTask runSyncLater(Runnable task, long delayMillis) {
        if (!plugin.isEnabled() || task == null) return () -> {};
        long delayTicks = Math.max(1L, delayMillis / MILLIS_PER_TICK);
        AtomicBoolean cancelled = new AtomicBoolean(false);
        ScheduledTask handle = () -> cancelled.set(true);
        activeTasks.add(handle);
        scheduleOnce(delayTicks, () -> {
            activeTasks.remove(handle);
            if (!cancelled.get() && plugin.isEnabled()) {
                task.run();
            }
        });
        return handle;
    }

    @Override
    public ScheduledTask runSyncTimer(Runnable task, long delayMillis, long periodMillis) {
        if (!plugin.isEnabled() || task == null) return () -> {};
        long delayTicks = Math.max(1L, delayMillis / MILLIS_PER_TICK);
        long periodTicks = Math.max(1L, periodMillis / MILLIS_PER_TICK);
        AtomicBoolean cancelled = new AtomicBoolean(false);
        ScheduledTask handle = () -> cancelled.set(true);
        activeTasks.add(handle);
        scheduleRepeating(task, delayTicks, periodTicks, cancelled, handle);
        return handle;
    }

    public void cancelAll() {
        for (ScheduledTask handle : activeTasks) {
            try {
                handle.cancel();
            } catch (RuntimeException ignored) {
                // Best-effort
            }
        }
        activeTasks.clear();
        try {
            Bukkit.getScheduler().cancelTasks(plugin);
        } catch (RuntimeException | LinkageError ignored) {
            // Folia throws UnsupportedOperationException on Bukkit#getScheduler(); activeTasks handles cancellation.
        }
    }

    private void scheduleRepeating(Runnable task, long delayTicks, long periodTicks,
                                   AtomicBoolean cancelled, ScheduledTask handle) {
        scheduleOnce(delayTicks, () -> {
            if (cancelled.get() || !plugin.isEnabled()) {
                activeTasks.remove(handle);
                return;
            }
            try {
                task.run();
            } finally {
                if (!cancelled.get() && plugin.isEnabled()) {
                    scheduleRepeating(task, periodTicks, periodTicks, cancelled, handle);
                } else {
                    activeTasks.remove(handle);
                }
            }
        });
    }

    private void scheduleOnce(long delayTicks, Runnable runnable) {
        TaskScheduler fp = flectoneScheduler();
        if (fp != null) {
            try {
                fp.runSyncLater(runnable::run, delayTicks);
                return;
            } catch (RuntimeException | LinkageError ignored) {
                // Fall back to Bukkit scheduler below
            }
        }
        try {
            BukkitTask ignored = Bukkit.getScheduler().runTaskLater(plugin, runnable, delayTicks);
        } catch (IllegalPluginAccessException | UnsupportedOperationException ignored) {
            // Plugin disabled or Folia without FP ready
        }
    }

    private static TaskScheduler flectoneScheduler() {
        try {
            TaskScheduler ts = FlectonePulseAccess.tryGet(TaskScheduler.class);
            return (ts != null && !ts.isDisabled()) ? ts : null;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }
}
