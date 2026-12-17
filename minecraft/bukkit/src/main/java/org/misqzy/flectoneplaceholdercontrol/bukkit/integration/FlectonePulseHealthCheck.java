package org.misqzy.flectoneplaceholdercontrol.bukkit.integration;

import net.flectone.pulse.dispatcher.MessageDispatcher;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.service.FPlayerService;
import org.bukkit.plugin.java.JavaPlugin;
import org.misqzy.flectoneplaceholdercontrol.common.config.IntegrationsConfig;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Concise, deduplicated diagnostic report of FlectonePulse integration health.
 */
public final class FlectonePulseHealthCheck {

    private FlectonePulseHealthCheck() {}

    private static volatile String lastSummary;

    /** Clears the deduplicated summary cache on plugin disable so re-enable logs fresh status. */
    public static void reset() {
        lastSummary = null;
    }

    public static void logSummary(JavaPlugin plugin, IntegrationsConfig integrations) {
        Logger logger = plugin.getLogger();

        if (integrations == null || !integrations.flectonePulseEnabled()) {
            emit(logger, false, "FlectonePulse integration features are disabled in integrations.yml.");
            return;
        }
        if (!FlectonePulseAccess.isPluginEnabled()) {
            emit(logger, true, "FlectonePulse plugin is not enabled.");
            return;
        }

        boolean reachable;
        try {
            reachable = Probe.reachable();
        } catch (RuntimeException | LinkageError e) {
            reachable = false;
        }
        if (!reachable) {
            emit(logger, true, "FlectonePulse API is not ready yet (" + FlectonePulseAccess.diagnose() + ")");
            return;
        }

        boolean problem = false;
        StringBuilder line = new StringBuilder("FlectonePulse: ");

        FlectonePulseColorResolver.Summary colors = FlectonePulseColorResolver.summarize(integrations);
        line.append(colors.text());
        problem |= colors.problem();

        line.append(", dispatch ");
        if (!integrations.flectonePulseMessageDispatch()) {
            line.append("off");
        } else {
            boolean ready;
            try {
                ready = Probe.dispatchReady();
            } catch (RuntimeException | LinkageError e) {
                ready = false;
            }
            line.append(ready ? "on" : "unavailable");
            problem |= !ready;
        }

        line.append(", lifecycle-sync ").append(integrations.flectonePulseLifecycleSync() ? "on" : "off");
        line.append(", native-tags ").append(integrations.flectonePulseNativeTags() ? "on" : "off");
        emit(logger, problem, line.toString());
    }

    private static void emit(Logger logger, boolean problem, String line) {
        String previous = lastSummary;
        lastSummary = line;
        Level level = line.equals(previous) ? Level.FINE : (problem ? Level.WARNING : Level.INFO);
        logger.log(level, line);
    }

    private static final class Probe {
        private Probe() {}

        static boolean reachable() {
            return FlectonePulseAccess.tryGet(FileFacade.class) != null;
        }

        static boolean dispatchReady() {
            return FlectonePulseAccess.tryGet(FPlayerService.class) != null
                    && FlectonePulseAccess.tryGet(MessageDispatcher.class) != null;
        }
    }
}
