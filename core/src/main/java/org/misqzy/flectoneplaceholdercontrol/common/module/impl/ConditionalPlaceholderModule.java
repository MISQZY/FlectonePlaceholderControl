package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderInputUtil;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlatformPlayer;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Configurable rule-based conditional placeholder module defined under
 * {@code modules.conditional.entries} in {@code placeholders.yml}.
 *
 * <p>Supports:</p>
 * <ul>
 *   <li>Multi-case rules ({@code cases: [...]} + {@code default:}) and compact shorthand ({@code when-true}/{@code when-false})</li>
 *   <li>Recursive compound boolean trees ({@code all: [...]}, {@code any: [...]}, {@code not: { ... }})</li>
 *   <li>Time schedules ({@code days: [SATURDAY, SUNDAY]}, {@code hours: '18:00-23:00'}, {@code timezone: 'UTC'})</li>
 *   <li>Relational conditionals ({@code relational: true}, {@code viewer-permission}, {@code same-world}, {@code max-distance})</li>
 *   <li>Per-locale outputs ({@code output: { en: '...', ru: '...' }} or scalar string)</li>
 * </ul>
 */
@Singleton
public final class ConditionalPlaceholderModule implements PlaceholderModule {

    private static final int MAX_CONDITION_DEPTH = 8;

    public static final Set<String> KNOWN_OPERATORS = ConditionEvaluator.KNOWN_OPERATORS;

    private record LocalizedOutput(String scalar, Map<String, String> localized) {
        String resolve(String locale, String defaultLocale) {
            if (localized != null && !localized.isEmpty()) {
                return StaticPlaceholderModule.pickLocalized(localized, locale, defaultLocale);
            }
            return scalar != null ? scalar : "";
        }
    }

    private record TimeWindow(LocalTime start, LocalTime end) {
        boolean contains(LocalTime now) {
            if (!start.isAfter(end)) {
                return !now.isBefore(start) && !now.isAfter(end);
            }
            // Overnight wrap (e.g. 22:00-06:00)
            return !now.isBefore(start) || !now.isAfter(end);
        }
    }

    private record ConditionNode(
            String permission,
            String viewerPermission,
            boolean requireOnline,
            Set<String> worlds,
            Set<String> gameModes,
            Boolean sameWorld,
            double maxDistance,
            Set<DayOfWeek> days,
            TimeWindow hours,
            ZoneId timezone,
            String placeholderExpr,
            String operator,
            String expectedValue,
            Pattern compiledRegex,
            boolean invalidStaticRegex,
            List<ConditionNode> all,
            List<ConditionNode> any,
            ConditionNode not
    ) {}

    private record CaseRule(ConditionNode condition, LocalizedOutput output) {}

    private record ConditionalEntry(boolean relational, List<CaseRule> cases, LocalizedOutput defaultOutput) {}

    private record Snapshot(
            Map<String, ConditionalEntry> standardEntries,
            Map<String, ConditionalEntry> relationalEntries
    ) {
        static final Snapshot EMPTY = new Snapshot(Map.of(), Map.of());
    }

    private final Provider<PlaceholderModuleController> controllerProvider;
    private final Platform platform;
    private final Provider<Messages> messagesProvider;

    private volatile Snapshot snapshot = Snapshot.EMPTY;
    private final ConditionEvaluator evaluator = new ConditionEvaluator();

    public ConditionalPlaceholderModule(Provider<PlaceholderModuleController> controllerProvider, Platform platform) {
        this(controllerProvider, platform, null);
    }

    @Inject
    public ConditionalPlaceholderModule(Provider<PlaceholderModuleController> controllerProvider,
                                        Platform platform,
                                        Provider<Messages> messagesProvider) {
        this.controllerProvider = controllerProvider;
        this.platform = platform;
        this.messagesProvider = messagesProvider;
    }

    @Override public String id() { return "conditional"; }
    @Override public String descriptionKey() { return "module.description.conditional"; }
    @Override public Set<String> exactKeys() { return snapshot.standardEntries().keySet(); }
    @Override public Set<String> relationalKeys() { return snapshot.relationalEntries().keySet(); }

    @Override
    public CacheScope cacheScope(String key, boolean relational) {
        return relational ? CacheScope.RELATIONAL : CacheScope.PER_PLAYER_LOCALE;
    }

    @Override
    public void configure(ConfigView config) {
        evaluator.clearRegexCache();
        Map<String, ConditionalEntry> standard = new LinkedHashMap<>();
        Map<String, ConditionalEntry> relational = new LinkedHashMap<>();
        ConfigView section = config.getSection("entries");
        if (section != null) {
            for (String key : section.keys()) {
                ConfigView entry = section.getDirectSection(key);
                if (entry == null) continue;
                String normalizedKey = key.toLowerCase(Locale.ROOT);
                ConditionalEntry parsed = parseEntry(normalizedKey, entry);
                if (parsed.relational()) {
                    relational.put(normalizedKey, parsed);
                } else {
                    standard.put(normalizedKey, parsed);
                }
            }
        }
        this.snapshot = new Snapshot(
                Collections.unmodifiableMap(standard),
                Collections.unmodifiableMap(relational)
        );
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        return resolveEntry(snapshot.standardEntries().get(key), context);
    }

    @Override
    public String resolveRelational(String key, PlaceholderContext context) {
        return resolveEntry(snapshot.relationalEntries().get(key), context);
    }

    private String resolveEntry(ConditionalEntry entry, PlaceholderContext context) {
        if (entry == null) return null;
        String defaultLocale = messagesProvider != null && messagesProvider.get() != null
                ? messagesProvider.get().defaultLocale()
                : "en";
        String locale = context != null ? context.locale() : null;

        for (CaseRule rule : entry.cases()) {
            if (matches(rule.condition(), context, 0)) {
                return rule.output().resolve(locale, defaultLocale);
            }
        }
        return entry.defaultOutput().resolve(locale, defaultLocale);
    }

    private ConditionalEntry parseEntry(String entryKey, ConfigView entry) {
        boolean relational = entry.getBoolean("relational", false);
        List<ConfigView> rawCases = entry.getSectionList("cases");
        if (!rawCases.isEmpty()) {
            List<CaseRule> parsedCases = new ArrayList<>(rawCases.size());
            for (ConfigView rawCase : rawCases) {
                parsedCases.add(new CaseRule(
                        parseCondition(entryKey, rawCase, 0, true),
                        parseOutput(rawCase, "output")
                ));
            }
            return new ConditionalEntry(relational, List.copyOf(parsedCases), parseOutput(entry, "default"));
        }

        // Compact shorthand
        CaseRule single = new CaseRule(
                parseCondition(entryKey, entry, 0, true),
                parseOutput(entry, "when-true")
        );
        return new ConditionalEntry(relational, List.of(single), parseOutput(entry, "when-false"));
    }

    private static LocalizedOutput parseOutput(ConfigView cfg, String field) {
        ConfigView mapSection = cfg.getSection(field);
        if (mapSection != null && !mapSection.keys().isEmpty()) {
            Map<String, String> locMap = new LinkedHashMap<>();
            for (String locKey : mapSection.keys()) {
                String val = mapSection.getDirectString(locKey, null);
                    if (val != null) {
                        locMap.put(locKey.trim().replace('-', '_').toLowerCase(Locale.ROOT), val);
                    }
            }
            if (!locMap.isEmpty()) {
                return new LocalizedOutput(null, Collections.unmodifiableMap(locMap));
            }
        }
        return new LocalizedOutput(cfg.getString(field, ""), null);
    }

    private ConditionNode parseCondition(String entryKey, ConfigView cfg, int depth, boolean defaultRequireOnline) {
        String permission = cfg.getString("permission", "").trim();
        String viewerPermission = cfg.getString("viewer-permission", "").trim();
        Set<String> worlds = parseStringSet(cfg, "world", false);
        Set<String> gameModes = parseStringSet(cfg, "gamemode", true);

        Boolean sameWorld = null;
        String sameWorldRaw = cfg.getString("same-world", "").trim();
        if (!sameWorldRaw.isEmpty()) {
            sameWorld = Boolean.parseBoolean(sameWorldRaw);
        }
        double maxDistance = cfg.getDouble("max-distance", -1.0);

        Set<DayOfWeek> days = parseDays(entryKey, cfg);
        TimeWindow hours = parseHours(entryKey, cfg.getString("hours", "").trim());
        ZoneId zone = parseZone(entryKey, cfg.getString("timezone", "").trim());

        // Schedule-only rules without player-dependent filters default require-online to false.
        boolean hasPlayerFilter = !permission.isEmpty() || !viewerPermission.isEmpty()
                || !worlds.isEmpty() || !gameModes.isEmpty() || sameWorld != null || maxDistance >= 0.0;
        boolean effectiveDefaultOnline = defaultRequireOnline && (hasPlayerFilter || (days.isEmpty() && hours == null));
        boolean requireOnline = cfg.getBoolean("require-online", effectiveDefaultOnline);

        String placeholderExpr = cfg.getString("placeholder", "").trim();
        String operator = cfg.getString("operator", "equals").trim().toLowerCase(Locale.ROOT);
        String expectedValue = cfg.getString("value", "");

        if (!placeholderExpr.isEmpty() && !KNOWN_OPERATORS.contains(operator)) {
            warn("Conditional entry '" + entryKey + "' uses unknown operator '" + operator + "'.");
        }

        Pattern compiled = null;
        boolean invalidStaticRegex = false;
        boolean isRegexOp = "matches".equals(operator) || "regex".equals(operator)
                || "not-matches".equals(operator) || "not-regex".equals(operator);
        if (isRegexOp && !expectedValue.isEmpty()
                && expectedValue.indexOf('%') < 0 && expectedValue.indexOf('{') < 0 && expectedValue.indexOf('<') < 0) {
            try {
                compiled = Pattern.compile(expectedValue);
            } catch (PatternSyntaxException e) {
                invalidStaticRegex = true;
                warn("Conditional entry '" + entryKey + "' has invalid regex '" + expectedValue + "': " + e.getDescription());
            }
        }

        List<ConditionNode> all = List.of();
        List<ConditionNode> any = List.of();
        ConditionNode not = null;

        if (depth < MAX_CONDITION_DEPTH) {
            List<ConfigView> rawAll = cfg.getSectionList("all");
            if (!rawAll.isEmpty()) {
                List<ConditionNode> list = new ArrayList<>(rawAll.size());
                for (ConfigView child : rawAll) {
                    list.add(parseCondition(entryKey, child, depth + 1, false));
                }
                all = List.copyOf(list);
            }
            List<ConfigView> rawAny = cfg.getSectionList("any");
            if (!rawAny.isEmpty()) {
                List<ConditionNode> list = new ArrayList<>(rawAny.size());
                for (ConfigView child : rawAny) {
                    list.add(parseCondition(entryKey, child, depth + 1, false));
                }
                any = List.copyOf(list);
            }
            ConfigView rawNot = cfg.getSection("not");
            if (rawNot != null && !rawNot.keys().isEmpty()) {
                not = parseCondition(entryKey, rawNot, depth + 1, false);
            }
        }

        return new ConditionNode(
                permission, viewerPermission, requireOnline, worlds, gameModes,
                sameWorld, maxDistance, days, hours, zone,
                placeholderExpr, operator, expectedValue, compiled, invalidStaticRegex,
                all, any, not
        );
    }

    private Set<DayOfWeek> parseDays(String entryKey, ConfigView cfg) {
        Set<String> raw = parseStringSet(cfg, "days", true);
        if (raw.isEmpty()) return Set.of();
        EnumSet<DayOfWeek> out = EnumSet.noneOf(DayOfWeek.class);
        for (String token : raw) {
            DayOfWeek d = parseDayToken(token);
            if (d != null) {
                out.add(d);
            } else {
                warn("Conditional entry '" + entryKey + "' has invalid day '" + token + "'.");
            }
        }
        return out.isEmpty() ? Set.of() : Collections.unmodifiableSet(out);
    }

    private static DayOfWeek parseDayToken(String token) {
        return switch (token) {
            case "MON", "MONDAY" -> DayOfWeek.MONDAY;
            case "TUE", "TUES", "TUESDAY" -> DayOfWeek.TUESDAY;
            case "WED", "WEDNESDAY" -> DayOfWeek.WEDNESDAY;
            case "THU", "THUR", "THURS", "THURSDAY" -> DayOfWeek.THURSDAY;
            case "FRI", "FRIDAY" -> DayOfWeek.FRIDAY;
            case "SAT", "SATURDAY" -> DayOfWeek.SATURDAY;
            case "SUN", "SUNDAY" -> DayOfWeek.SUNDAY;
            default -> null;
        };
    }

    private TimeWindow parseHours(String entryKey, String spec) {
        if (spec == null || spec.isEmpty()) return null;
        int dash = spec.indexOf('-');
        if (dash <= 0 || dash >= spec.length() - 1) {
            warn("Conditional entry '" + entryKey + "' has invalid hours window '" + spec + "' (expected HH:mm-HH:mm).");
            return null;
        }
        try {
            LocalTime start = LocalTime.parse(spec.substring(0, dash).trim());
            LocalTime end = LocalTime.parse(spec.substring(dash + 1).trim());
            return new TimeWindow(start, end);
        } catch (RuntimeException e) {
            warn("Conditional entry '" + entryKey + "' has invalid hours window '" + spec + "'.");
            return null;
        }
    }

    private ZoneId parseZone(String entryKey, String tz) {
        if (tz == null || tz.isEmpty()) return ZoneId.systemDefault();
        try {
            return ZoneId.of(tz);
        } catch (RuntimeException e) {
            warn("Conditional entry '" + entryKey + "' has invalid timezone '" + tz + "'; using system default.");
            return ZoneId.systemDefault();
        }
    }

    private void warn(String message) {
        if (platform != null && platform.logger() != null) {
            platform.logger().warning(message);
        }
    }

    private boolean matches(ConditionNode node, PlaceholderContext context, int depth) {
        if (depth > MAX_CONDITION_DEPTH) return false;
        if (node.requireOnline() && !context.online()) return false;

        if (!node.permission().isEmpty()) {
            if (context.player() == null || !context.player().hasPermission(node.permission())) return false;
        }
        if (!node.viewerPermission().isEmpty()) {
            if (context.viewer() == null || !context.viewer().hasPermission(node.viewerPermission())) return false;
        }
        if (!node.worlds().isEmpty()) {
            String world = context.player() != null ? context.player().worldName() : "";
            if (world == null || !node.worlds().contains(world.toLowerCase(Locale.ROOT))) return false;
        }
        if (!node.gameModes().isEmpty()) {
            String gm = context.player() != null ? context.player().gameMode() : "";
            if (gm == null || !node.gameModes().contains(gm.toUpperCase(Locale.ROOT))) return false;
        }

        if (node.sameWorld() != null || node.maxDistance() >= 0.0) {
            PlatformPlayer p = context.player();
            PlatformPlayer v = context.viewer();
            if (p == null || v == null) return false;
            String pw = p.worldName();
            String vw = v.worldName();
            boolean same = pw != null && !pw.isEmpty() && pw.equalsIgnoreCase(vw);
            if (node.sameWorld() != null && same != node.sameWorld()) return false;
            if (node.maxDistance() >= 0.0) {
                if (!same) return false;
                double dx = p.x() - v.x();
                double dy = p.y() - v.y();
                double dz = p.z() - v.z();
                double distSq = dx * dx + dy * dy + dz * dz;
                if (distSq > node.maxDistance() * node.maxDistance()) return false;
            }
        }

        if (!node.days().isEmpty() || node.hours() != null) {
            ZonedDateTime now = ZonedDateTime.now(node.timezone());
            if (!node.days().isEmpty() && !node.days().contains(now.getDayOfWeek())) return false;
            if (node.hours() != null && !node.hours().contains(now.toLocalTime())) return false;
        }

        if (!node.placeholderExpr().isEmpty()) {
            PlaceholderModuleController controller = controllerProvider.get();
            String actual = PlaceholderInputUtil.resolveNestedInput(controller, context, node.placeholderExpr());
            String expected = PlaceholderInputUtil.resolveNestedInput(controller, context, node.expectedValue());
            if (!evaluator.evaluate(
                    actual != null ? actual : "",
                    node.operator(),
                    expected != null ? expected : "",
                    node.compiledRegex(),
                    node.invalidStaticRegex()
            )) {
                return false;
            }
        }

        if (!node.all().isEmpty()) {
            for (ConditionNode child : node.all()) {
                if (!matches(child, context, depth + 1)) return false;
            }
        }
        if (!node.any().isEmpty()) {
            boolean anyMatched = false;
            for (ConditionNode child : node.any()) {
                if (matches(child, context, depth + 1)) {
                    anyMatched = true;
                    break;
                }
            }
            if (!anyMatched) return false;
        }
        if (node.not() != null) {
            if (matches(node.not(), context, depth + 1)) return false;
        }

        return true;
    }

    private static Set<String> parseStringSet(ConfigView cfg, String key, boolean upper) {
        List<String> list = cfg.getStringList(key);
        List<String> out = new ArrayList<>();
        if (!list.isEmpty()) {
            for (String item : list) {
                addNormalized(out, item, upper);
            }
            return Set.copyOf(out);
        }
        String raw = cfg.getString(key, "");
        if (raw == null || raw.isBlank()) return Set.of();
        for (String part : raw.split(",")) {
            addNormalized(out, part, upper);
        }
        return Set.copyOf(out);
    }

    private static void addNormalized(List<String> out, String raw, boolean upper) {
        if (raw == null) return;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return;
        out.add(upper ? trimmed.toUpperCase(Locale.ROOT) : trimmed.toLowerCase(Locale.ROOT));
    }
}
