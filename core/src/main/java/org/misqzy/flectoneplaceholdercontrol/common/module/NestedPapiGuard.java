package org.misqzy.flectoneplaceholdercontrol.common.module;

import com.google.inject.Provider;
import org.misqzy.flectoneplaceholdercontrol.common.config.CoreConfig;
import org.misqzy.flectoneplaceholdercontrol.common.log.PluginLog;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;

import java.util.function.Supplier;

/**
 * Thread-local recursion depth, per-request expansion budget, and output size
 * guard for nested PlaceholderAPI expansion inside {@link PlaceholderModuleController}.
 */
final class NestedPapiGuard {

    private static final int MAX_NESTED_EXPANSIONS_PER_REQUEST = 64;
    private static final int MAX_NESTED_OUTPUT_LENGTH = 16_384;

    record ParseOutcome(String value, boolean cacheable) {}

    private static final class State {
        int depth;
        int expansions;
        boolean truncated;
    }

    private final Platform platform;
    private final Provider<CoreConfig> coreConfigProvider;
    private final NestedPlaceholderParser parser;
    private final ThreadLocal<State> stateLocal = ThreadLocal.withInitial(State::new);

    NestedPapiGuard(Platform platform, Provider<CoreConfig> coreConfigProvider, NestedPlaceholderParser parser) {
        this.platform = platform;
        this.coreConfigProvider = coreConfigProvider;
        this.parser = parser != null ? parser : NestedPlaceholderParser.NO_OP;
    }

    String parse(PlaceholderContext context, String input) {
        if (input == null || input.isEmpty() || context == null) return input;
        if (input.indexOf('%') < 0 && input.indexOf('{') < 0) return input;
        return runGuarded(input, () -> context.isRelational()
                ? parser.parseRelational(context.player(), context.viewer(), input)
                : parser.parse(context.player(), context.playerUuid(), input));
    }

    String parsePlatformTags(PlaceholderContext context, String input) {
        if (input == null || input.isEmpty() || context == null) return input;
        if (input.indexOf('<') < 0 || input.indexOf('>') < 0) return input;
        return runGuarded(input, () -> parser.parsePlatformTags(
                context.player(), context.viewer(), context.playerUuid(), input
        ));
    }

    String runGuarded(String input, Supplier<String> evaluator) {
        int maxDepth = coreConfigProvider != null && coreConfigProvider.get() != null
                ? coreConfigProvider.get().maxNestedPapiDepth()
                : 3;
        State state = stateLocal.get();
        if (state.depth >= maxDepth || state.expansions >= MAX_NESTED_EXPANSIONS_PER_REQUEST) {
            state.truncated = true;
            debug("Nested placeholder expansion stopped (depth=" + state.depth + "/" + maxDepth
                    + ", expansions=" + state.expansions + "/" + MAX_NESTED_EXPANSIONS_PER_REQUEST + ")");
            return input;
        }
        state.depth++;
        state.expansions++;
        try {
            String result = evaluator.get();
            if (result != null && result.length() > MAX_NESTED_OUTPUT_LENGTH) {
                state.truncated = true;
                debug("Nested placeholder output truncated to " + MAX_NESTED_OUTPUT_LENGTH + " chars.");
                return result.substring(0, MAX_NESTED_OUTPUT_LENGTH);
            }
            return result;
        } catch (RuntimeException | LinkageError e) {
            PluginLog.warn(platform.logger(), "Nested placeholder parse", e);
            return input;
        } finally {
            state.depth--;
            if (state.depth <= 0) {
                stateLocal.remove();
            }
        }
    }

    ParseOutcome parseTrackingCacheability(PlaceholderContext context, String input) {
        State state = stateLocal.get();
        boolean prevTruncated = state.truncated;
        int prevDepth = state.depth;
        state.truncated = false;
        String resolved = parse(context, input);
        boolean truncated = state.truncated;
        state.truncated = prevTruncated || truncated;
        if (prevDepth == 0) {
            stateLocal.remove();
        }
        return new ParseOutcome(resolved, !truncated);
    }

    private void debug(String message) {
        CoreConfig cfg = coreConfigProvider != null ? coreConfigProvider.get() : null;
        if (cfg != null && cfg.debug() && platform != null && platform.logger() != null) {
            platform.logger().info("[DEBUG] " + message);
        }
    }
}
