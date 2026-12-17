package org.misqzy.flectoneplaceholdercontrol.common.module;

import java.util.Locale;
import java.util.function.Function;

/**
 * Fast, allocation-minimal scanner that resolves native FlectonePulse pipeline
 * tags of the form {@code <<identifier>:<key>>} and {@code <rel_<identifier>:<key>>}
 * (for example {@code <fpc:server_name>} and {@code <rel_fpc:fp_ignored>}).
 *
 * <p>Operates purely on strings so zero Adventure types ever cross the
 * FlectonePulse API boundary.</p>
 */
public final class NativeTagProcessor {

    private static final int MAX_NESTED_PASSES = 4;
    private static final int MAX_ANGLE_DEPTH = 16;

    private NativeTagProcessor() {}

    public static String process(String message,
                                 String identifier,
                                 Function<String, String> standardResolver,
                                 Function<String, String> relationalResolver) {
        return process(message, identifier, standardResolver, relationalResolver, MAX_NESTED_PASSES);
    }

    public static String process(String message,
                                 String identifier,
                                 Function<String, String> standardResolver,
                                 Function<String, String> relationalResolver,
                                 int maxPasses) {
        if (message == null || message.isEmpty() || identifier == null || identifier.isEmpty()) {
            return message;
        }
        int firstLt = message.indexOf('<');
        if (firstLt < 0 || message.indexOf(':', firstLt) < 0) {
            return message;
        }

        String stdPrefix = identifier.toLowerCase(Locale.ROOT) + ":";
        String relPrefix = "rel_" + stdPrefix;
        int passes = Math.max(1, Math.min(8, maxPasses));

        String current = message;
        for (int pass = 0; pass < passes; pass++) {
            String next = processSinglePass(current, stdPrefix, relPrefix, standardResolver, relationalResolver);
            if (next.equals(current)) {
                return current;
            }
            current = next;
            if (current.indexOf('<') < 0 || current.indexOf(':') < 0) {
                return current;
            }
        }
        return current;
    }

    private static String processSinglePass(String message,
                                            String stdPrefix,
                                            String relPrefix,
                                            Function<String, String> standardResolver,
                                            Function<String, String> relationalResolver) {
        int stdLen = stdPrefix.length();
        int relLen = relPrefix.length();

        StringBuilder out = null;
        int n = message.length();
        int i = 0;
        int cachedEnd = -1;

        while (i < n) {
            char c = message.charAt(i);
            if (c == '\\' && i + 1 < n) {
                if (out != null) out.append(c).append(message.charAt(i + 1));
                i += 2;
                continue;
            }
            if (c != '<') {
                if (out != null) out.append(c);
                i++;
                continue;
            }

            if (cachedEnd <= i) {
                cachedEnd = message.indexOf('>', i + 1);
            }
            int end = cachedEnd;
            if (end < 0) {
                if (out != null) out.append(message, i, n);
                break;
            }

            int innerStart = i + 1;
            boolean isStd = n - innerStart > stdLen && message.regionMatches(true, innerStart, stdPrefix, 0, stdLen);
            boolean isRel = !isStd && n - innerStart > relLen && message.regionMatches(true, innerStart, relPrefix, 0, relLen);

            int nestedLt = findNextUnescapedLt(message, innerStart, end);
            if (nestedLt >= 0) {
                if (!isStd && !isRel) {
                    if (out != null) out.append(message, i, nestedLt);
                    i = nestedLt;
                    continue;
                }
                // Our own <fpc:...> / <rel_fpc:...> tag contains nested <...>:
                // - If an inner <fpc:...> / <rel_fpc:...> appears inside, advance to resolve the inner tag first.
                // - Otherwise (e.g. <fpc:format_upper_<display_name>>), balance nested angle brackets to capture the full key.
                int balancedEnd = findBalancedTagEnd(message, i, stdPrefix, relPrefix);
                if (balancedEnd < 0) {
                    if (out != null) out.append(message, i, nestedLt);
                    i = nestedLt;
                    continue;
                }
                end = balancedEnd;
            }

            int innerLen = end - innerStart;
            String replacement = null;

            if (isStd && innerLen > stdLen && standardResolver != null) {
                String key = message.substring(innerStart + stdLen, end).trim();
                if (!key.isEmpty()) {
                    replacement = standardResolver.apply(key);
                }
            } else if (isRel && innerLen > relLen && relationalResolver != null) {
                String key = message.substring(innerStart + relLen, end).trim();
                if (!key.isEmpty()) {
                    replacement = relationalResolver.apply(key);
                }
            }

            if (replacement != null) {
                if (out == null) {
                    out = new StringBuilder(n + 16);
                    out.append(message, 0, i);
                }
                out.append(replacement);
            } else if (out != null) {
                out.append(message, i, end + 1);
            }

            i = end + 1;
        }

        return out != null ? out.toString() : message;
    }

    /**
     * Finds the closing {@code '>'} matching {@code '<'} at {@code openIndex} while allowing
     * balanced non-FPC nested tags like {@code <display_name>}. Returns {@code -1} if an inner
     * FPC tag is encountered (so the caller resolves it first) or if brackets are unbalanced.
     */
    private static int findBalancedTagEnd(String message, int openIndex, String stdPrefix, String relPrefix) {
        int n = message.length();
        int stdLen = stdPrefix.length();
        int relLen = relPrefix.length();
        int depth = 1;
        for (int pos = openIndex + 1; pos < n; pos++) {
            char ch = message.charAt(pos);
            if (ch == '\\' && pos + 1 < n) {
                pos++;
                continue;
            }
            if (ch == '<') {
                int inner = pos + 1;
                if ((n - inner > stdLen && message.regionMatches(true, inner, stdPrefix, 0, stdLen))
                        || (n - inner > relLen && message.regionMatches(true, inner, relPrefix, 0, relLen))) {
                    return -1;
                }
                depth++;
                if (depth > MAX_ANGLE_DEPTH) return -1;
            } else if (ch == '>') {
                depth--;
                if (depth == 0) return pos;
            }
        }
        return -1;
    }

    private static int findNextUnescapedLt(String message, int from, int limit) {
        int pos = from;
        while (pos < limit) {
            int lt = message.indexOf('<', pos);
            if (lt < 0 || lt >= limit) return -1;
            if (!isEscaped(message, lt)) return lt;
            pos = lt + 1;
        }
        return -1;
    }

    private static boolean isEscaped(String s, int index) {
        int backslashes = 0;
        for (int j = index - 1; j >= 0 && s.charAt(j) == '\\'; j--) {
            backslashes++;
        }
        return (backslashes & 1) == 1;
    }
}
