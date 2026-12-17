package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.lang.TimeFormatter;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Real-world clock, timezone, and named countdown placeholders:
 * <ul>
 *   <li>{@code time_now}, {@code time_date}, {@code time_zone_<zoneId>}</li>
 *   <li>{@code countdown_<name>} (configured in {@code placeholders.yml})</li>
 * </ul>
 */
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public final class TimeCountdownPlaceholderModule implements PlaceholderModule {

    private static final String TIME_ZONE_PREFIX = "time_zone_";
    private static final String COUNTDOWN_PREFIX = "countdown_";
    private static final DateTimeFormatter SPACE_ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT);

    /** Lazy holder so 600+ zone IDs are only indexed if/when case-insensitive lookup is needed. */
    private static final class ZoneIndex {
        static final Map<String, String> LOWER = buildLowerZoneIndex();

        private static Map<String, String> buildLowerZoneIndex() {
            Map<String, String> map = new HashMap<>();
            for (String id : ZoneId.getAvailableZoneIds()) {
                map.putIfAbsent(id.toLowerCase(Locale.ROOT), id);
            }
            return Map.copyOf(map);
        }
    }

    private record CountdownEntry(Instant targetInstant, String finishedText, Map<String, String> finishedLocales) {
        String resolveFinished(String locale, String defaultLocale) {
            if (finishedLocales != null && !finishedLocales.isEmpty()) {
                String match = matchLocaleMap(finishedLocales, locale, defaultLocale);
                if (match != null) return match;
            }
            return finishedText;
        }
    }

    private record Config(
            ZoneId defaultZone,
            DateTimeFormatter timeFormatter,
            DateTimeFormatter dateFormatter,
            Map<String, CountdownEntry> countdowns
    ) {}

    private final Provider<Messages> messagesProvider;
    private final Platform platform;

    private volatile Config config = new Config(
            ZoneId.systemDefault(),
            DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT),
            DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT),
            Map.of()
    );

    @Override public String id() { return "time"; }
    @Override public String descriptionKey() { return "module.description.time"; }
    @Override public Set<String> exactKeys() { return Set.of("time_now", "time_date"); }
    @Override public Set<String> keyPrefixes() { return Set.of(TIME_ZONE_PREFIX, COUNTDOWN_PREFIX); }

    @Override
    public CacheScope cacheScope(String key, boolean relational) {
        if (key != null && key.startsWith(COUNTDOWN_PREFIX)) {
            return CacheScope.PER_LOCALE;
        }
        return CacheScope.GLOBAL;
    }

    @Override
    public boolean handles(String key, boolean relational) {
        if (relational || key == null) return false;
        if ("time_now".equals(key) || "time_date".equals(key)) return true;
        if (key.startsWith(COUNTDOWN_PREFIX)) {
            return config.countdowns().containsKey(key.substring(COUNTDOWN_PREFIX.length()));
        }
        if (key.startsWith(TIME_ZONE_PREFIX)) {
            return parseZone(key.substring(TIME_ZONE_PREFIX.length()), null) != null;
        }
        return false;
    }

    @Override
    public Set<String> documentedPlaceholders() {
        Set<String> out = new LinkedHashSet<>();
        out.add("time_now");
        out.add("time_date");
        out.add("time_zone_<timezone>");
        for (String name : config.countdowns().keySet()) {
            out.add(COUNTDOWN_PREFIX + name);
        }
        return Set.copyOf(out);
    }

    @Override
    public void configure(ConfigView cfg) {
        String rawZone = cfg.getString("timezone", "");
        ZoneId defZone = parseZone(rawZone, ZoneId.systemDefault());
        if (rawZone != null && !rawZone.isBlank() && parseZone(rawZone, null) == null) {
            warn("Invalid modules.time.timezone '" + rawZone + "'; falling back to system default.");
        }
        DateTimeFormatter tf = parseFormatter(cfg.getString("time-format", "HH:mm:ss"), "HH:mm:ss", "time-format");
        DateTimeFormatter df = parseFormatter(cfg.getString("date-format", "yyyy-MM-dd"), "yyyy-MM-dd", "date-format");

        Map<String, CountdownEntry> parsed = new LinkedHashMap<>();
        ConfigView section = cfg.getSection("countdowns");
        if (section != null) {
            for (String name : section.keys()) {
                ConfigView entry = section.getDirectSection(name);
                String targetRaw;
                ZoneId zone;
                String finished = null;
                Map<String, String> finishedLocales = Map.of();
                if (entry != null) {
                    targetRaw = entry.getString("target", "").trim();
                    zone = parseZone(entry.getString("timezone", ""), defZone);
                    ConfigView locSection = entry.getDirectSection("finished-text");
                    if (locSection != null && !locSection.keys().isEmpty()) {
                        Map<String, String> map = new LinkedHashMap<>();
                        for (String locKey : locSection.keys()) {
                            map.put(locKey.trim().replace('-', '_').toLowerCase(Locale.ROOT), locSection.getDirectString(locKey, ""));
                        }
                        finishedLocales = Collections.unmodifiableMap(map);
                    } else {
                        finished = entry.getString("finished-text", null);
                    }
                } else {
                    targetRaw = section.getDirectString(name, "").trim();
                    zone = defZone;
                }
                Instant target = parseTargetInstant(targetRaw, zone);
                if (target != null) {
                    parsed.put(name.toLowerCase(Locale.ROOT), new CountdownEntry(target, finished, finishedLocales));
                } else if (!targetRaw.isEmpty()) {
                    warn("Invalid countdown target '" + targetRaw + "' for modules.time.countdowns." + name);
                }
            }
        }
        this.config = new Config(defZone, tf, df, Collections.unmodifiableMap(parsed));
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        Config cfg = this.config;
        Locale javaLocale = toJavaLocale(context.locale());
        if ("time_now".equals(key)) {
            return cfg.timeFormatter().withLocale(javaLocale).format(ZonedDateTime.now(cfg.defaultZone()));
        }
        if ("time_date".equals(key)) {
            return cfg.dateFormatter().withLocale(javaLocale).format(ZonedDateTime.now(cfg.defaultZone()));
        }
        if (key.startsWith(TIME_ZONE_PREFIX)) {
            String source = (context.rawParams() != null && context.rawParams().equalsIgnoreCase(key)) ? context.rawParams() : key;
            String rawTz = source.substring(TIME_ZONE_PREFIX.length());
            ZoneId zone = parseZone(rawTz, null);
            return zone != null ? cfg.timeFormatter().withLocale(javaLocale).format(ZonedDateTime.now(zone)) : null;
        }
        if (key.startsWith(COUNTDOWN_PREFIX)) {
            String name = key.substring(COUNTDOWN_PREFIX.length());
            CountdownEntry entry = cfg.countdowns().get(name);
            if (entry == null) return null;
            long remainingSeconds = entry.targetInstant().getEpochSecond() - Instant.now().getEpochSecond();
            Messages messages = messagesProvider != null ? messagesProvider.get() : null;
            if (remainingSeconds <= 0L) {
                String defLoc = messages != null ? messages.defaultLocale() : "en";
                String finished = entry.resolveFinished(context.locale(), defLoc);
                return finished != null
                        ? finished
                        : TimeFormatter.formatDurationSeconds(0L, messages, context.locale());
            }
            return TimeFormatter.formatDurationSeconds(remainingSeconds, messages, context.locale());
        }
        return null;
    }

    public static Locale toJavaLocale(String raw) {
        if (raw == null || raw.isBlank()) return Locale.ROOT;
        return Locale.forLanguageTag(raw.trim().replace('_', '-'));
    }

    private static String matchLocaleMap(Map<String, String> map, String locale, String defaultLocale) {
        if (locale != null && !locale.isBlank()) {
            String norm = locale.trim().replace('-', '_').toLowerCase(Locale.ROOT);
            if (map.containsKey(norm)) return map.get(norm);
            int idx = norm.indexOf('_');
            if (idx > 0 && map.containsKey(norm.substring(0, idx))) return map.get(norm.substring(0, idx));
        }
        if (defaultLocale != null && map.containsKey(defaultLocale)) return map.get(defaultLocale);
        if (map.containsKey("en")) return map.get("en");
        return map.values().iterator().next();
    }

    private void warn(String message) {
        if (platform != null && platform.logger() != null) {
            platform.logger().warning(message);
        }
    }

    public static ZoneId parseZone(String raw, ZoneId fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String trimmed = raw.trim();
        try {
            return ZoneId.of(trimmed);
        } catch (RuntimeException ignored) {
            // Try uppercase for offset IDs like "utc+3" / "gmt-5"
        }
        try {
            return ZoneId.of(trimmed.toUpperCase(Locale.ROOT));
        } catch (RuntimeException ignored) {
            // Fall through to canonical IANA lower index
        }
        String canonical = ZoneIndex.LOWER.get(trimmed.toLowerCase(Locale.ROOT));
        if (canonical != null) {
            try {
                return ZoneId.of(canonical);
            } catch (RuntimeException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private DateTimeFormatter parseFormatter(String pattern, String fallback, String fieldName) {
        try {
            return DateTimeFormatter.ofPattern(pattern, Locale.ROOT);
        } catch (IllegalArgumentException e) {
            warn("Invalid modules.time." + fieldName + " '" + pattern + "'; falling back to '" + fallback + "'.");
            return DateTimeFormatter.ofPattern(fallback, Locale.ROOT);
        }
    }

    public static Instant parseTargetInstant(String raw, ZoneId zone) {
        if (raw == null || raw.isEmpty()) return null;
        try {
            return Instant.ofEpochSecond(Long.parseLong(raw));
        } catch (NumberFormatException ignored) {
            // Not epoch seconds
        }
        try {
            return Instant.parse(raw);
        } catch (DateTimeParseException ignored) {
            // Try offset date-time formats
        }
        try {
            return OffsetDateTime.parse(raw, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant();
        } catch (DateTimeParseException ignored) {
            // Try local date-time formats
        }
        try {
            return LocalDateTime.parse(raw, DateTimeFormatter.ISO_LOCAL_DATE_TIME).atZone(zone).toInstant();
        } catch (DateTimeParseException ignored) {
            // Try space-separated format
        }
        try {
            return LocalDateTime.parse(raw, SPACE_ISO).atZone(zone).toInstant();
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }
}
