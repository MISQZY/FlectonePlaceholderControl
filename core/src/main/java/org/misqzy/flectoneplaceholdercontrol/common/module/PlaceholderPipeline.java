package org.misqzy.flectoneplaceholdercontrol.common.module;

import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.lang.TimeFormatter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Compiled, allocation-light transformation pipeline for placeholder outputs.
 *
 * <p>Supported step syntax:</p>
 * <ul>
 *   <li>{@code upper}, {@code lower}, {@code capitalize}, {@code strip}, {@code escape}, {@code trim-whitespace}</li>
 *   <li>{@code trim:<maxLen>[:ellipsis]}</li>
 *   <li>{@code compact}</li>
 *   <li>{@code number:<decimals>}</li>
 *   <li>{@code duration}</li>
 *   <li>{@code replace:<from>|<to>}</li>
 *   <li>{@code regex-replace:<pattern>|<replacement>}</li>
 *   <li>{@code fallback:<default>}</li>
 *   <li>{@code wrap:<template>} (applies template replacing {@code %value%} only when non-blank)</li>
 *   <li>{@code prefix:<text>}, {@code suffix:<text>} (only when non-blank)</li>
 *   <li>{@code pad-left:<len>[:char]}, {@code pad-right:<len>[:char]}</li>
 *   <li>{@code split:<delim>:<index>}</li>
 * </ul>
 */
public final class PlaceholderPipeline {

    public static final PlaceholderPipeline EMPTY = new PlaceholderPipeline(List.of());

    private static final int MAX_REGEX_INPUT = 2_048;

    @FunctionalInterface
    private interface Step {
        String apply(String input, String locale, Messages messages);
    }

    private final List<Step> steps;

    private PlaceholderPipeline(List<Step> steps) {
        this.steps = steps;
    }

    public boolean isEmpty() {
        return steps.isEmpty();
    }

    public String apply(String input, String locale, Messages messages) {
        String current = input != null ? input : "";
        for (Step step : steps) {
            current = step.apply(current, locale, messages);
            if (current == null) current = "";
        }
        return current;
    }

    public static PlaceholderPipeline compile(List<String> rawSteps, Logger logger, String contextName) {
        if (rawSteps == null || rawSteps.isEmpty()) return EMPTY;
        List<Step> compiled = new ArrayList<>(rawSteps.size());
        for (String raw : rawSteps) {
            if (raw == null || raw.isBlank()) continue;
            Step step = compileStep(raw, logger, contextName);
            if (step != null) compiled.add(step);
        }
        return compiled.isEmpty() ? EMPTY : new PlaceholderPipeline(List.copyOf(compiled));
    }

    /** Validates a list of raw step expressions and appends human-readable warnings to {@code issues}. */
    public static void validate(List<String> rawSteps, String contextName, List<String> issues) {
        if (rawSteps == null) return;
        for (String raw : rawSteps) {
            if (raw == null || raw.isBlank()) continue;
            int colon = raw.indexOf(':');
            String op = (colon < 0 ? raw : raw.substring(0, colon)).trim().toLowerCase(Locale.ROOT);
            String arg = colon < 0 ? "" : raw.substring(colon + 1);
            String trimmed = raw.trim();
            switch (op) {
                case "upper", "lower", "capitalize", "strip", "escape", "trim-whitespace", "compact", "duration" -> {}
                case "fallback", "wrap", "prefix", "suffix" -> {}
                case "trim", "number", "pad-left", "pad-right" -> {
                    int sub = arg.indexOf(':');
                    String num = sub < 0 ? arg : arg.substring(0, sub);
                    try {
                        int n = Integer.parseInt(num.trim());
                        if (n < 0) issues.add(contextName + ": negative length in pipeline step '" + trimmed + "'");
                    } catch (NumberFormatException e) {
                        issues.add(contextName + ": invalid number in pipeline step '" + trimmed + "'");
                    }
                }
                case "replace" -> {
                    if (arg.indexOf('|') < 0) issues.add(contextName + ": missing '|' separator in '" + trimmed + "'");
                }
                case "regex-replace" -> {
                    int sep = arg.indexOf('|');
                    if (sep < 0) {
                        issues.add(contextName + ": missing '|' separator in '" + trimmed + "'");
                    } else {
                        try {
                            Pattern.compile(arg.substring(0, sep));
                        } catch (PatternSyntaxException e) {
                            issues.add(contextName + ": invalid regex in '" + trimmed + "': " + e.getDescription());
                        }
                    }
                }
                case "split" -> {
                    int sep = arg.lastIndexOf(':');
                    if (sep <= 0) {
                        issues.add(contextName + ": expected split:<delim>:<index> in '" + trimmed + "'");
                    } else {
                        try {
                            Integer.parseInt(arg.substring(sep + 1).trim());
                        } catch (NumberFormatException e) {
                            issues.add(contextName + ": invalid index in '" + trimmed + "'");
                        }
                    }
                }
                default -> issues.add(contextName + ": unknown pipeline step '" + trimmed + "'");
            }
        }
    }

    private static Step compileStep(String spec, Logger logger, String contextName) {
        int colon = spec.indexOf(':');
        String op = (colon < 0 ? spec : spec.substring(0, colon)).trim().toLowerCase(Locale.ROOT);
        String arg = colon < 0 ? "" : spec.substring(colon + 1);

        return switch (op) {
            case "upper" -> (s, loc, msg) -> s.toUpperCase(Locale.ROOT);
            case "lower" -> (s, loc, msg) -> s.toLowerCase(Locale.ROOT);
            case "trim-whitespace" -> (s, loc, msg) -> s.trim();
            case "capitalize" -> (s, loc, msg) -> ValueFormatter.capitalizeWords(s);
            case "strip" -> (s, loc, msg) -> ValueFormatter.stripFormatting(s);
            case "escape" -> (s, loc, msg) -> ValueFormatter.escapeMiniMessage(s);
            case "compact" -> (s, loc, msg) -> ValueFormatter.formatCompact(s, null);
            case "duration" -> (s, loc, msg) -> {
                OptionalDouble num = PlaceholderInputUtil.parseLocaleNumber(s);
                if (num.isEmpty()) return s;
                return TimeFormatter.formatDurationSeconds(Math.max(0L, Math.round(num.getAsDouble())), msg, loc);
            };
            case "number" -> {
                int decimals = parseIntSafe(arg.trim(), 2, 0, 8);
                yield (s, loc, msg) -> ValueFormatter.formatNumber(s, decimals, null);
            }
            case "trim" -> {
                int sep = arg.indexOf(':');
                int maxLen = parseIntSafe(sep < 0 ? arg.trim() : arg.substring(0, sep).trim(), 16, 0, 1024);
                String ellipsis = sep < 0 ? null : arg.substring(sep + 1);
                yield (s, loc, msg) -> ValueFormatter.trimCodePoints(s, maxLen, ellipsis);
            }
            case "replace" -> {
                int sep = arg.indexOf('|');
                if (sep < 0) {
                    warn(logger, contextName + ": invalid replace step '" + spec + "' (expected replace:from|to)");
                    yield null;
                }
                String from = arg.substring(0, sep);
                String to = arg.substring(sep + 1);
                yield (s, loc, msg) -> s.replace(from, to);
            }
            case "regex-replace" -> {
                int sep = arg.indexOf('|');
                if (sep < 0) {
                    warn(logger, contextName + ": invalid regex-replace step '" + spec + "' (expected regex-replace:pattern|replacement)");
                    yield null;
                }
                String patStr = arg.substring(0, sep);
                String repl = arg.substring(sep + 1);
                try {
                    Pattern pat = Pattern.compile(patStr);
                    yield (s, loc, msg) -> s.length() <= MAX_REGEX_INPUT ? pat.matcher(s).replaceAll(repl) : s;
                } catch (PatternSyntaxException e) {
                    warn(logger, contextName + ": invalid regex in '" + spec + "': " + e.getDescription());
                    yield null;
                }
            }
            case "fallback" -> (s, loc, msg) -> s.isBlank() ? arg : s;
            case "wrap" -> (s, loc, msg) -> s.isBlank() ? "" : arg.replace("%value%", s);
            case "prefix" -> (s, loc, msg) -> s.isBlank() ? "" : arg + s;
            case "suffix" -> (s, loc, msg) -> s.isBlank() ? "" : s + arg;
            case "pad-left" -> compilePad(arg, true);
            case "pad-right" -> compilePad(arg, false);
            case "split" -> {
                int sep = arg.lastIndexOf(':');
                if (sep <= 0) {
                    warn(logger, contextName + ": invalid split step '" + spec + "' (expected split:delim:index)");
                    yield null;
                }
                String delim = arg.substring(0, sep);
                int idx = parseIntSafe(arg.substring(sep + 1).trim(), 0, 0, 128);
                Pattern splitPat = Pattern.compile(Pattern.quote(delim));
                yield (s, loc, msg) -> {
                    String[] parts = splitPat.split(s, -1);
                    return idx < parts.length ? parts[idx] : "";
                };
            }
            default -> {
                warn(logger, contextName + ": unknown pipeline step '" + spec + "'");
                yield null;
            }
        };
    }

    private static Step compilePad(String arg, boolean left) {
        int sep = arg.indexOf(':');
        int width = parseIntSafe(sep < 0 ? arg.trim() : arg.substring(0, sep).trim(), 0, 0, 128);
        String padStr = (sep >= 0 && sep + 1 < arg.length()) ? arg.substring(sep + 1) : " ";
        char padChar = padStr.isEmpty() ? ' ' : padStr.charAt(0);
        return (s, loc, msg) -> {
            int cpLen = s.codePointCount(0, s.length());
            if (cpLen >= width) return s;
            String pad = String.valueOf(padChar).repeat(width - cpLen);
            return left ? pad + s : s + pad;
        };
    }

    private static int parseIntSafe(String raw, int def, int min, int max) {
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(raw)));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static void warn(Logger logger, String message) {
        if (logger != null) logger.warning(message);
    }
}
