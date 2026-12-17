package org.misqzy.flectoneplaceholdercontrol.common.lang;

import java.util.Locale;
import java.util.Set;

/**
 * CLDR-based plural form selector supporting Slavic (Russian, Ukrainian,
 * Belarusian, Serbian, Croatian, Bosnian, Polish, Czech, Slovak) and
 * English/Germanic rules.
 */
public final class Pluralizer {

    private static final Set<String> SLAVIC_EAST = Set.of("ru", "uk", "be", "sr", "hr", "bs");
    private static final Set<String> SLAVIC_CZECH_SLOVAK = Set.of("cs", "sk");

    private Pluralizer() {}

    /**
     * Selects the appropriate grammatical plural form for {@code count} in {@code locale}.
     *
     * @param locale locale code (e.g. {@code "ru"}, {@code "en"}, {@code "ru_ru"})
     * @param count  numeric quantity
     * @param one    singular form (e.g. {@code "день"} / {@code "day"})
     * @param few    paucal form (e.g. {@code "дня"} — ignored for English if {@code many} is provided)
     * @param many   plural form (e.g. {@code "дней"} / {@code "days"})
     */
    public static String select(String locale, long count, String one, String few, String many) {
        long abs = Math.abs(count);
        String lang = extractLanguage(locale);
        String resolvedMany = (many != null && !many.isEmpty()) ? many : (few != null ? few : one);
        String resolvedFew = (few != null && !few.isEmpty()) ? few : resolvedMany;

        if (SLAVIC_EAST.contains(lang)) {
            long mod10 = abs % 10L;
            long mod100 = abs % 100L;
            if (mod10 == 1L && mod100 != 11L) return one;
            if (mod10 >= 2L && mod10 <= 4L && (mod100 < 12L || mod100 > 14L)) return resolvedFew;
            return resolvedMany;
        }
        if ("pl".equals(lang)) {
            if (abs == 1L) return one;
            long mod10 = abs % 10L;
            long mod100 = abs % 100L;
            if (mod10 >= 2L && mod10 <= 4L && (mod100 < 12L || mod100 > 14L)) return resolvedFew;
            return resolvedMany;
        }
        if (SLAVIC_CZECH_SLOVAK.contains(lang)) {
            if (abs == 1L) return one;
            if (abs >= 2L && abs <= 4L) return resolvedFew;
            return resolvedMany;
        }
        return abs == 1L ? one : resolvedMany;
    }

    private static String extractLanguage(String locale) {
        if (locale == null || locale.isBlank()) return "en";
        String lower = locale.trim().toLowerCase(Locale.ROOT);
        int sep = Math.max(lower.indexOf('_'), lower.indexOf('-'));
        if (lower.indexOf('_') > 0 && lower.indexOf('-') > 0) {
            sep = Math.min(lower.indexOf('_'), lower.indexOf('-'));
        }
        return sep > 0 ? lower.substring(0, sep) : lower;
    }
}
