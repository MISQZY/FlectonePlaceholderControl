package org.misqzy.flectoneplaceholdercontrol.common.module;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.regex.Pattern;

/**
 * Shared text and number formatting primitives used by both
 * {@code FormatPlaceholderModule} and {@link PlaceholderPipeline} so
 * configured compact suffixes, ellipsis, and number separators stay consistent
 * across the entire plugin.
 */
public final class ValueFormatter {

    private static final Pattern LEGACY_COLOR = Pattern.compile("(?i)[&§](?:x(?:[&§][0-9a-f]){6}|#[0-9a-f]{6}|[0-9a-fk-or])");
    private static final Pattern MINIMESSAGE_TAG = Pattern.compile("<[^>]+>");

    public record Settings(
            String ellipsis,
            String suffixK,
            String suffixM,
            String suffixB,
            String suffixT,
            char groupingSeparator,
            char decimalSeparator
    ) {
        public static final Settings DEFAULT = new Settings("...", "k", "M", "B", "T", ',', '.');
    }

    private static volatile Settings defaults = Settings.DEFAULT;

    private ValueFormatter() {}

    public static Settings defaults() {
        return defaults;
    }

    public static void setDefaults(Settings settings) {
        defaults = settings != null ? settings : Settings.DEFAULT;
    }

    public static String formatCompact(String raw, Settings cfg) {
        Settings s = cfg != null ? cfg : defaults;
        if (raw == null || raw.isBlank()) return "0";
        OptionalDouble parsed = PlaceholderInputUtil.parseLocaleNumber(raw);
        if (parsed.isEmpty()) return raw;
        double num = parsed.getAsDouble();
        if (!Double.isFinite(num)) return raw;

        String[] suffixes = {"", s.suffixK(), s.suffixM(), s.suffixB(), s.suffixT()};
        double scaled = num;
        int tier = 0;
        while (tier < suffixes.length - 1 && Math.abs(scaled) >= 1_000.0) {
            scaled /= 1_000.0;
            tier++;
        }
        while (tier < suffixes.length - 1 && Math.abs(Math.round(scaled * 10.0) / 10.0) >= 1_000.0) {
            scaled /= 1_000.0;
            tier++;
        }
        return trimCompactZero(scaled, s.decimalSeparator()) + suffixes[tier];
    }

    public static String formatNumber(String raw, int decimals, Settings cfg) {
        Settings s = cfg != null ? cfg : defaults;
        if (raw == null || raw.isBlank()) return "0";
        OptionalDouble parsed = PlaceholderInputUtil.parseLocaleNumber(raw);
        if (parsed.isEmpty()) return raw;
        double num = parsed.getAsDouble();
        if (!Double.isFinite(num)) return raw;
        if (Math.abs(num) < 1e-12) num = 0.0;

        int clamped = Math.max(0, Math.min(8, decimals));
        String pattern = clamped == 0 ? "#,##0" : "#,##0." + "0".repeat(clamped);
        DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(Locale.US);
        symbols.setGroupingSeparator(s.groupingSeparator());
        symbols.setDecimalSeparator(s.decimalSeparator());
        DecimalFormat df = new DecimalFormat(pattern, symbols);
        String out = df.format(num);
        return normalizeNegativeZero(out, s.decimalSeparator());
    }

    public static String trimCodePoints(String value, int maxLen, String ellipsis) {
        if (value == null || maxLen <= 0) return "";
        int cpCount = value.codePointCount(0, value.length());
        if (cpCount <= maxLen) return value;
        String suffix = ellipsis != null ? ellipsis : defaults.ellipsis();
        return value.substring(0, value.offsetByCodePoints(0, maxLen)) + suffix;
    }

    public static String capitalizeWords(String input) {
        if (input == null || input.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(input.length());
        boolean capitalizeNext = true;
        for (int i = 0; i < input.length(); ) {
            int cp = input.codePointAt(i);
            if (Character.isWhitespace(cp) || cp == '_' || cp == '-') {
                capitalizeNext = true;
                sb.appendCodePoint(cp);
            } else if (capitalizeNext) {
                sb.appendCodePoint(Character.toTitleCase(cp));
                capitalizeNext = false;
            } else {
                sb.appendCodePoint(Character.toLowerCase(cp));
            }
            i += Character.charCount(cp);
        }
        return sb.toString();
    }

    public static String stripFormatting(String input) {
        if (input == null || input.isEmpty()) return "";
        String noLegacy = LEGACY_COLOR.matcher(input).replaceAll("");
        return MINIMESSAGE_TAG.matcher(noLegacy).replaceAll("");
    }

    public static String escapeMiniMessage(String input) {
        if (input == null || input.isEmpty()) return "";
        return input.replace("\\", "\\\\").replace("<", "\\<");
    }

    private static String trimCompactZero(double value, char decimalSep) {
        double rounded = Math.round(value * 10.0) / 10.0;
        if (rounded == 0.0) return "0";
        String formatted = String.format(Locale.US, "%.1f", rounded);
        if (formatted.equals("-0.0") || formatted.equals("-0")) return "0";
        if (formatted.endsWith(".0")) {
            return formatted.substring(0, formatted.length() - 2);
        }
        return decimalSep == '.' ? formatted : formatted.replace('.', decimalSep);
    }

    private static String normalizeNegativeZero(String out, char decimalSep) {
        if (!out.startsWith("-")) return out;
        for (int i = 1; i < out.length(); i++) {
            char c = out.charAt(i);
            if (c != '0' && c != decimalSep) return out;
        }
        return out.substring(1);
    }
}
