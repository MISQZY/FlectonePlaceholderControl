package org.misqzy.flectoneplaceholdercontrol.common.module;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.regex.Pattern;

/**
 * Shared parsing helpers for dynamic placeholder modules ({@code format},
 * {@code math}, {@code progress}, {@code conditional}, {@code proxy}):
 * <ul>
 *   <li>Depth-aware bracket placeholder conversion ({@code {a_{b}}} -> innermost-first expansion)</li>
 *   <li>Locale-safe numeric parsing (preserves European decimal commas like {@code 12,5} while stripping thousands separators like {@code 1,234.56})</li>
 *   <li>Brace-depth-aware argument splitting</li>
 * </ul>
 */
public final class PlaceholderInputUtil {

    private static final Pattern US_THOUSANDS = Pattern.compile("^[+-]?\\d{1,3}(,\\d{3})+(\\.\\d+)?([eE][+-]?\\d+)?$");
    private static final Pattern EU_THOUSANDS = Pattern.compile("^[+-]?\\d{1,3}(\\.\\d{3})+(,\\d+)?([eE][+-]?\\d+)?$");
    private static final Pattern EU_DECIMAL = Pattern.compile("^[+-]?\\d+,\\d+([eE][+-]?\\d+)?$");

    private PlaceholderInputUtil() {}

    /**
     * Resolves nested {@code {placeholder}}, {@code %placeholder%}, native
     * {@code <fpc:...>} tags, and platform/FlectonePulse tags (such as
     * {@code <display_name>}) inside {@code raw}, expanding innermost
     * {@code {...}} groups first so nested bracket placeholders like
     * {@code {fpc_format_compact_{vault_eco_balance}}} work cleanly.
     */
    public static String resolveNestedInput(PlaceholderModuleController controller,
                                            PlaceholderContext context,
                                            String raw) {
        if (raw == null || raw.isEmpty() || controller == null) return raw;
        if (raw.indexOf('{') < 0 && raw.indexOf('%') < 0 && raw.indexOf('<') < 0) return raw;

        int maxPasses = Math.max(1, controller.maxNestedDepth());
        String current = raw;
        for (int pass = 0; pass < maxPasses; pass++) {
            String before = current;
            // 1. Resolve innermost {...} layers without mutating unresolved {unknown} into %unknown%.
            if (current.indexOf('{') >= 0 && current.indexOf('}') >= 0) {
                current = resolveInnermostBrackets(controller, context, current);
            }
            // 2. Resolve direct %...% PAPI placeholders.
            if (current.indexOf('%') >= 0) {
                String parsed = controller.parseNested(context, current);
                if (parsed != null) current = parsed;
            }
            // 3. Resolve native <fpc:...> / <rel_fpc:...> tags.
            if (current.indexOf('<') >= 0 && current.indexOf(':') >= 0 && current.indexOf('>') >= 0) {
                String parsed = controller.resolveNestedNativeTags(context, current);
                if (parsed != null) current = parsed;
            }
            // 4. Resolve FlectonePulse / platform message tags (e.g. <display_name>, <player>, <nickname>).
            if (current.indexOf('<') >= 0 && current.indexOf('>') >= 0) {
                String parsed = controller.parsePlatformTags(context, current);
                if (parsed != null) current = parsed;
            }
            if (current.equals(before)) break;
        }
        return current;
    }

    /**
     * Evaluates each innermost {@code {placeholder}} token individually so unresolved
     * tokens stay {@code {unknown}} rather than leaking corrupted {@code %unknown%}
     * into outer layers.
     */
    private static String resolveInnermostBrackets(PlaceholderModuleController controller,
                                                   PlaceholderContext context,
                                                   String input) {
        StringBuilder sb = null;
        int i = 0;
        int len = input.length();
        while (i < len) {
            char c = input.charAt(i);
            if (c == '{') {
                int close = input.indexOf('}', i + 1);
                if (close > i + 1) {
                    int nestedOpen = input.indexOf('{', i + 1);
                    if (nestedOpen < 0 || nestedOpen > close) {
                        String inside = input.substring(i + 1, close);
                        if (!containsControlWhitespace(inside)) {
                            String papiToken = "%" + inside + "%";
                            String parsed = controller.parseNested(context, papiToken);
                            if (parsed != null && !parsed.equals(papiToken)) {
                                if (sb == null) {
                                    sb = new StringBuilder(input.length() + 16);
                                    sb.append(input, 0, i);
                                }
                                sb.append(parsed);
                                i = close + 1;
                                continue;
                            }
                        }
                    }
                }
            }
            if (sb != null) sb.append(c);
            i++;
        }
        return sb != null ? sb.toString() : input;
    }

    private static boolean containsControlWhitespace(String s) {
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\n' || ch == '\r' || ch == '\t') return true;
        }
        return false;
    }

    /**
     * Converts only innermost {@code {identifier}} blocks (those containing no nested
     * {@code '{'} or whitespace) into {@code %identifier%}, preserving outer braces for
     * the next pass.
     */
    public static String convertInnermostBrackets(String input) {
        if (input == null || input.indexOf('{') < 0) return input;
        StringBuilder sb = new StringBuilder(input.length());
        int i = 0;
        int len = input.length();
        while (i < len) {
            char c = input.charAt(i);
            if (c == '{') {
                int close = input.indexOf('}', i + 1);
                if (close > i + 1) {
                    int nestedOpen = input.indexOf('{', i + 1);
                    if (nestedOpen < 0 || nestedOpen > close) {
                        String inside = input.substring(i + 1, close);
                        if (!inside.contains(" ")) {
                            sb.append('%').append(inside).append('%');
                            i = close + 1;
                            continue;
                        }
                    }
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    /**
     * Splits {@code input} on {@code delimiter} only at {@code {...}} and
     * balanced {@code <...>} depth 0, stopping after at most {@code maxParts}
     * parts (the final part contains the rest).
     */
    public static List<String> splitAtDepthZero(String input, char delimiter, int maxParts) {
        List<String> parts = new ArrayList<>();
        if (input == null) return parts;
        int braceDepth = 0;
        int angleDepth = 0;
        int start = 0;
        int len = input.length();
        for (int i = 0; i < len; i++) {
            char c = input.charAt(i);
            if (c == '{') {
                braceDepth++;
            } else if (c == '}' && braceDepth > 0) {
                braceDepth--;
            } else if (c == '<' && startsTagLikeToken(input, i)) {
                angleDepth++;
            } else if (c == '>' && angleDepth > 0) {
                angleDepth--;
            } else if (c == delimiter && braceDepth == 0 && angleDepth == 0
                    && (maxParts <= 0 || parts.size() + 1 < maxParts)) {
                parts.add(input.substring(start, i));
                start = i + 1;
            }
        }
        parts.add(input.substring(start));
        return parts;
    }

    /**
     * Checks whether {@code '<'} at {@code openIdx} begins a plausible tag token
     * (starts with letter, '/', '#', or '!' and has a closing {@code '>'} without
     * whitespace before any tag colon), so literal {@code "a < b"} or {@code "<3"}
     * never corrupts delimiter splitting.
     */
    private static boolean startsTagLikeToken(String input, int openIdx) {
        int len = input.length();
        if (openIdx + 2 >= len) return false;
        char first = input.charAt(openIdx + 1);
        boolean validStart = (first >= 'a' && first <= 'z') || (first >= 'A' && first <= 'Z')
                || first == '/' || first == '#' || first == '!' || first == '_';
        if (!validStart) return false;
        int depth = 1;
        for (int p = openIdx + 1; p < len; p++) {
            char ch = input.charAt(p);
            if (ch == ' ' || ch == '\t' || ch == '\n') {
                // Spaces are only valid inside tag arguments after ':'
                int colon = input.indexOf(':', openIdx + 1);
                if (colon < 0 || colon > p) return false;
            } else if (ch == '<') {
                depth++;
            } else if (ch == '>') {
                depth--;
                if (depth == 0) return true;
            }
        }
        return false;
    }

    /**
     * Parses a formatted number string while safely handling both US thousands
     * ({@code 1,234.56}) and European decimal/thousands ({@code 12,5}, {@code 1.234,56}).
     */
    public static OptionalDouble parseLocaleNumber(String raw) {
        if (raw == null) return OptionalDouble.empty();
        String s = raw.trim().replace("_", "").replace(" ", "");
        if (s.isEmpty()) return OptionalDouble.empty();

        String normalized = normalizeNumberString(s);
        try {
            double val = Double.parseDouble(normalized);
            return Double.isFinite(val) ? OptionalDouble.of(val) : OptionalDouble.empty();
        } catch (NumberFormatException e) {
            return OptionalDouble.empty();
        }
    }

    private static String normalizeNumberString(String s) {
        if (s.indexOf(',') < 0) return s;
        if (US_THOUSANDS.matcher(s).matches()) {
            return s.replace(",", "");
        }
        if (EU_THOUSANDS.matcher(s).matches()) {
            return s.replace(".", "").replace(',', '.');
        }
        if (EU_DECIMAL.matcher(s).matches()) {
            return s.replace(',', '.');
        }
        return s.replace(",", "");
    }

    /** Returns {@code true} if {@code raw} contains a bracket, percent, or angle-bracket placeholder token. */
    public static boolean containsPlaceholderToken(String raw) {
        if (raw == null || raw.length() < 3) return false;
        int openBrace = raw.indexOf('{');
        if (openBrace >= 0 && raw.indexOf('}', openBrace + 1) > openBrace + 1) return true;
        int firstPct = raw.indexOf('%');
        if (firstPct >= 0 && raw.indexOf('%', firstPct + 1) > firstPct + 1) return true;
        int openAngle = raw.indexOf('<');
        return openAngle >= 0 && raw.indexOf('>', openAngle + 1) > openAngle + 1;
    }
}
