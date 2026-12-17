package org.misqzy.flectoneplaceholdercontrol.common.platform;

/** Handle to a scheduled repeating task that can be cancelled. */
@FunctionalInterface
public interface ScheduledTask {

    void cancel();
}
