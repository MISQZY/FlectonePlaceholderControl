package org.misqzy.flectoneplaceholdercontrol.common.log;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Console-friendly, rate-limited error logging with full stack traces at {@link Level#FINE}.
 */
public final class PluginLog {

    private static final long WINDOW_NANOS = 60_000_000_000L;
    private static final long STALE_NANOS = WINDOW_NANOS * 5L;
    private static final int MAX_TRACKED = 256;
    private static final int MAX_MESSAGE = 200;

    private static final class State {
        boolean logged;
        long lastLoggedNanos;
        int suppressed;
    }

    private static final Map<String, State> STATES = new ConcurrentHashMap<>();

    private PluginLog() {}

    public static void error(Logger logger, String operation, Throwable t) {
        log(logger, Level.SEVERE, operation, t);
    }

    public static void warn(Logger logger, String operation, Throwable t) {
        log(logger, Level.WARNING, operation, t);
    }

    public static String describe(Throwable t) {
        if (t == null) return "Unknown error";
        Throwable root = t;
        for (int i = 0; i < 16 && root.getCause() != null && root.getCause() != root; i++) {
            root = root.getCause();
        }
        String msg = root.getMessage();
        String head = root.getClass().getSimpleName();
        if (msg != null && !msg.isBlank()) {
            String line = msg.strip();
            int nl = line.indexOf('\n');
            if (nl >= 0) line = line.substring(0, nl).strip();
            if (line.length() > MAX_MESSAGE) line = line.substring(0, MAX_MESSAGE) + "...";
            head += ": " + line;
        }
        if (!(root instanceof java.io.IOException)) {
            StackTraceElement[] trace = root.getStackTrace();
            if (trace.length > 0) head += " (at " + trace[0] + ")";
        }
        return head;
    }

    private static void log(Logger logger, Level level, String operation, Throwable t) {
        if (logger == null) return;
        String cause = describe(t);
        String key = operation + '|' + cause;
        long now = System.nanoTime();

        int repeated = 0;
        boolean emit;
        if (STATES.size() > MAX_TRACKED) prune(now);
        State s = STATES.computeIfAbsent(key, k -> new State());
        synchronized (s) {
            if (s.logged && (now - s.lastLoggedNanos) < WINDOW_NANOS) {
                s.suppressed++;
                emit = false;
            } else {
                repeated = s.suppressed;
                s.suppressed = 0;
                s.lastLoggedNanos = now;
                s.logged = true;
                emit = true;
            }
        }

        if (logger.isLoggable(Level.FINE)) logger.log(Level.FINE, operation + " failed", t);
        if (!emit) return;
        String suffix = repeated > 0 ? " (repeated " + repeated + " times)" : "";
        logger.log(level, operation + " failed: " + cause + suffix);
    }

    private static void prune(long now) {
        Iterator<Map.Entry<String, State>> it = STATES.entrySet().iterator();
        while (it.hasNext()) {
            State s = it.next().getValue();
            synchronized (s) {
                long elapsed = now - s.lastLoggedNanos;
                if ((elapsed >= WINDOW_NANOS && s.suppressed == 0) || elapsed >= STALE_NANOS) {
                    it.remove();
                }
            }
        }
        // Hard cap against high-cardinality dynamic error messages within the same window.
        if (STATES.size() > MAX_TRACKED) {
            STATES.clear();
        }
    }
}
