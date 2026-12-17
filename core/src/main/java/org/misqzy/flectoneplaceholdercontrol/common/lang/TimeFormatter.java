package org.misqzy.flectoneplaceholdercontrol.common.lang;

import java.util.Locale;

/** Formats elapsed durations and countdowns using localized time unit labels. */
public final class TimeFormatter {

    private TimeFormatter() {}

    public static String formatMillis(long millis, Messages messages, String locale) {
        long clamped = Math.max(0L, millis);
        return String.format(Locale.US, "%.3f", clamped / 1000.0) + unit(messages, locale, "time.seconds", "s");
    }

    public static String formatDurationSeconds(long totalSeconds, Messages messages, String locale) {
        if (totalSeconds <= 0L) {
            return "0" + unit(messages, locale, "time.seconds", "s");
        }
        long days = totalSeconds / 86_400L;
        long hours = (totalSeconds % 86_400L) / 3_600L;
        long minutes = (totalSeconds % 3_600L) / 60L;
        long seconds = totalSeconds % 60L;

        StringBuilder sb = new StringBuilder();
        if (days > 0) append(sb, days, unit(messages, locale, "time.days", "d"));
        if (hours > 0) append(sb, hours, unit(messages, locale, "time.hours", "h"));
        if (minutes > 0) append(sb, minutes, unit(messages, locale, "time.mins", "m"));
        if (seconds > 0 || sb.isEmpty()) append(sb, seconds, unit(messages, locale, "time.seconds", "s"));
        return sb.toString();
    }

    private static String unit(Messages messages, String locale, String key, String fallback) {
        if (messages == null) return fallback;
        String value = messages.rawOrNull(locale, key);
        return value != null ? value : fallback;
    }

    private static void append(StringBuilder sb, long value, String label) {
        if (!sb.isEmpty()) sb.append(' ');
        sb.append(value).append(label);
    }
}
