package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderInputUtil;

import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Value comparison and bounded Caffeine regex evaluator used by
 * {@link ConditionalPlaceholderModule}.
 */
final class ConditionEvaluator {

    private static final int MAX_REGEX_INPUT_LENGTH = 2_048;

    static final Set<String> KNOWN_OPERATORS = Set.of(
            "equals", "==", "=",
            "not-equals", "!=",
            "equals-ignore-case", "~=",
            "contains", "not-contains",
            "starts-with", "ends-with",
            "matches", "regex", "not-matches", "not-regex",
            "is-blank", "not-blank",
            "in", "not-in",
            "between",
            "greater", ">", "greater-or-equals", ">=",
            "less", "<", "less-or-equals", "<="
    );

    private final Cache<String, Pattern> dynamicRegexCache = Caffeine.newBuilder()
            .maximumSize(64)
            .build();

    void clearRegexCache() {
        dynamicRegexCache.invalidateAll();
    }

    boolean evaluate(String actual, String operator, String expected,
                     Pattern compiledRegex, boolean invalidStaticRegex) {
        return switch (operator) {
            case "equals", "==", "=" -> actual.equals(expected);
            case "not-equals", "!=" -> !actual.equals(expected);
            case "equals-ignore-case", "~=" -> actual.equalsIgnoreCase(expected);
            case "contains" -> actual.contains(expected);
            case "not-contains" -> !actual.contains(expected);
            case "starts-with" -> actual.startsWith(expected);
            case "ends-with" -> actual.endsWith(expected);
            case "matches", "regex" -> matchesRegex(actual, expected, compiledRegex, invalidStaticRegex);
            case "not-matches", "not-regex" -> !invalidStaticRegex && !matchesRegex(actual, expected, compiledRegex, false);
            case "is-blank" -> actual.isBlank();
            case "not-blank" -> !actual.isBlank();
            case "in" -> matchesInList(actual, expected);
            case "not-in" -> !matchesInList(actual, expected);
            case "between" -> matchesBetween(actual, expected);
            case "greater", ">" -> compareNumbers(actual, expected, cmp -> cmp > 0);
            case "greater-or-equals", ">=" -> compareNumbers(actual, expected, cmp -> cmp >= 0);
            case "less", "<" -> compareNumbers(actual, expected, cmp -> cmp < 0);
            case "less-or-equals", "<=" -> compareNumbers(actual, expected, cmp -> cmp <= 0);
            default -> false;
        };
    }

    private boolean matchesRegex(String actual, String expected, Pattern compiledRegex, boolean invalidStaticRegex) {
        if (invalidStaticRegex || actual.length() > MAX_REGEX_INPUT_LENGTH) return false;
        if (compiledRegex != null) {
            return compiledRegex.matcher(actual).matches();
        }
        if (expected == null || expected.isEmpty() || expected.length() > 256) return false;
        Pattern cached = dynamicRegexCache.getIfPresent(expected);
        if (cached == null) {
            try {
                cached = Pattern.compile(expected);
            } catch (PatternSyntaxException e) {
                return false;
            }
            dynamicRegexCache.put(expected, cached);
        }
        return cached.matcher(actual).matches();
    }

    private static boolean matchesInList(String actual, String csv) {
        if (csv == null || csv.isBlank()) return false;
        String needle = actual.trim();
        for (String item : csv.split(",")) {
            if (needle.equalsIgnoreCase(item.trim())) return true;
        }
        return false;
    }

    private static boolean matchesBetween(String actual, String range) {
        if (range == null) return false;
        int sep = range.indexOf("..");
        if (sep < 0) return false;
        OptionalDouble val = PlaceholderInputUtil.parseLocaleNumber(actual);
        OptionalDouble low = PlaceholderInputUtil.parseLocaleNumber(range.substring(0, sep));
        OptionalDouble high = PlaceholderInputUtil.parseLocaleNumber(range.substring(sep + 2));
        if (val.isEmpty() || low.isEmpty() || high.isEmpty()) return false;
        double v = val.getAsDouble();
        double min = Math.min(low.getAsDouble(), high.getAsDouble());
        double max = Math.max(low.getAsDouble(), high.getAsDouble());
        return v >= min && v <= max;
    }

    private static boolean compareNumbers(String actual, String expected, IntPredicate predicate) {
        OptionalDouble a = PlaceholderInputUtil.parseLocaleNumber(actual);
        OptionalDouble b = PlaceholderInputUtil.parseLocaleNumber(expected);
        if (a.isEmpty() || b.isEmpty()) return false;
        return predicate.test(Double.compare(a.getAsDouble(), b.getAsDouble()));
    }
}
