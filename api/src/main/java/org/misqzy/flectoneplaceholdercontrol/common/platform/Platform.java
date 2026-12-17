package org.misqzy.flectoneplaceholdercontrol.common.platform;

import java.io.File;
import java.util.logging.Logger;

/** Handle to the host platform (Bukkit / Paper / Folia server). */
public interface Platform {

    String name();

    File dataFolder();

    Logger logger();

    Scheduler scheduler();

    /** Whether a third-party plugin with {@code pluginName} is currently loaded and enabled. */
    boolean isPluginEnabled(String pluginName);

    /** Current number of online players on this server. */
    default int onlinePlayers() {
        return 0;
    }

    /** Configured maximum player slots on this server. */
    default int maxPlayers() {
        return 0;
    }

    /** Current 1-minute server TPS (or {@code 20.0} if unavailable). */
    default double tps() {
        return 20.0;
    }

    /** Current 5-minute server TPS (or {@link #tps()} if unavailable). */
    default double tps5m() {
        return tps();
    }

    /** Current 15-minute server TPS (or {@link #tps()} if unavailable). */
    default double tps15m() {
        return tps();
    }

    /** Average tick duration in milliseconds (MSPT), or {@code -1.0} if unavailable. */
    default double mspt() {
        return -1.0;
    }

    /** Number of online players currently in the named world, or {@code -1} if world does not exist. */
    default int worldOnlinePlayers(String worldName) {
        return -1;
    }

    /** Server JVM uptime in milliseconds. */
    default long uptimeMillis() {
        return java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime();
    }
}
