package org.misqzy.flectoneplaceholdercontrol.common.platform;

/** Platform-agnostic scheduler contract. */
public interface Scheduler {

    void runAsync(Runnable task);

    void runSync(Runnable task);

    default ScheduledTask runSyncLater(Runnable task, long delayMillis) {
        runSync(task);
        return () -> {};
    }

    ScheduledTask runSyncTimer(Runnable task, long delayMillis, long periodMillis);
}
