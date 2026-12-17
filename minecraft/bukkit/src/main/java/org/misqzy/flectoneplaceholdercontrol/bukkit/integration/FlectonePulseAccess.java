package org.misqzy.flectoneplaceholdercontrol.bukkit.integration;

import net.flectone.pulse.FlectonePulse;
import net.flectone.pulse.FlectonePulseAPI;
import org.bukkit.Bukkit;

/**
 * Safe entry point into FlectonePulse's public API ({@code net.flectone.pulse:api}).
 *
 * <p>Even though FlectonePulse is a mandatory {@code depend} in {@code plugin.yml},
 * FlectonePulse initializes asynchronously and can reload at runtime, so callers
 * still guard access against {@code isReady()} / {@code isDisabling()} /
 * {@link LinkageError} and never hand relocated {@code net.kyori} objects across
 * this boundary.</p>
 */
public final class FlectonePulseAccess {

    public static final String PLUGIN_NAME = "FlectonePulse";

    private FlectonePulseAccess() {}

    public static boolean isPluginEnabled() {
        try {
            return Bukkit.getPluginManager().isPluginEnabled(PLUGIN_NAME);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static boolean isReady() {
        if (!isPluginEnabled()) return false;
        try {
            return Live.isReady();
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    public static <T> T tryGet(Class<T> type) {
        if (!isPluginEnabled()) return null;
        try {
            return Live.get(type);
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    public static String diagnose() {
        if (!isPluginEnabled()) return "not installed/enabled";
        try {
            return Live.diagnose();
        } catch (RuntimeException | LinkageError e) {
            return "API unreachable (" + e.getClass().getSimpleName() + ": " + e.getMessage() + ")";
        }
    }

    private static final class Live {
        private Live() {}

        static boolean isReady() {
            if (FlectonePulseAPI.isDisabling()) return false;
            FlectonePulse instance = FlectonePulseAPI.getInstance();
            return instance != null && instance.isReady();
        }

        static <T> T get(Class<T> type) {
            if (FlectonePulseAPI.isDisabling()) return null;
            FlectonePulse instance = FlectonePulseAPI.getInstance();
            if (instance == null || !instance.isReady()) return null;
            return instance.get(type);
        }

        static String diagnose() {
            if (FlectonePulseAPI.isDisabling()) return "FlectonePulse is shutting down";
            FlectonePulse instance = FlectonePulseAPI.getInstance();
            if (instance == null) return "FlectonePulseAPI.getInstance() is null";
            if (!instance.isReady()) return "FlectonePulse is not ready yet";
            return "ready";
        }
    }
}
