package org.misqzy.flectoneplaceholdercontrol.common.config;

import org.misqzy.flectoneplaceholdercontrol.common.lang.MessageLookup;
import org.misqzy.flectoneplaceholdercontrol.common.module.ModuleStatus;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderPipeline;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.ConditionalPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.TimeCountdownPlaceholderModule;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Static & runtime configuration linter used by {@code /fpc validate} to surface
 * typos, invalid regex/date patterns, inverted thresholds, duplicate keys,
 * and dead {@code disabled-placeholders} entries — with full EN/RU localization.
 */
public final class ConfigValidator {

    public enum Severity {
        ERROR,
        WARNING
    }

    public record ValidationIssue(
            Severity severity,
            String location,
            String message,
            String messageKey,
            Map<String, String> args
    ) {
        public ValidationIssue(Severity severity, String location, String message) {
            this(severity, location, message, null, Map.of());
        }

        /** Formats this issue in the requested locale, falling back to English {@link #message()}. */
        public String localizedMessage(MessageLookup messages, String locale) {
            if (messages == null || messageKey == null || messageKey.isBlank()) return message;
            String template = messages.rawOrNull(locale, messageKey);
            if (template == null) return message;
            String out = template;
            for (Map.Entry<String, String> e : args.entrySet()) {
                out = out.replace("<" + e.getKey() + ">", e.getValue() != null ? e.getValue() : "");
            }
            return out;
        }
    }

    private static final Pattern IDENTIFIER_PATTERN = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final Set<String> VALID_DAYS = Set.of(
            "MON", "MONDAY", "TUE", "TUES", "TUESDAY", "WED", "WEDNESDAY",
            "THU", "THUR", "THURS", "THURSDAY", "FRI", "FRIDAY",
            "SAT", "SATURDAY", "SUN", "SUNDAY"
    );

    private ConfigValidator() {}

    public static List<ValidationIssue> validate(CoreConfig coreConfig,
                                                 PlaceholdersConfig placeholdersConfig,
                                                 PlaceholderModuleController controller) {
        List<ValidationIssue> issues = new ArrayList<>();

        if (coreConfig != null) {
            validateCoreConfig(coreConfig, issues);
        }
        if (placeholdersConfig != null) {
            validateServerModule(placeholdersConfig.moduleSection("server"), issues);
            validateTimeModule(placeholdersConfig.moduleSection("time"), issues);
            validateColoredStatsModule(placeholdersConfig.moduleSection("colored_stats"), issues);
            validateConditionalModule(placeholdersConfig.moduleSection("conditional"), issues);
            validateProxyModule(placeholdersConfig.moduleSection("proxy"), issues);
            validatePipelineModule(placeholdersConfig.moduleSection("pipeline"), issues);
            validateLookupModule(placeholdersConfig.moduleSection("lookup"), issues);
        }
        if (controller != null && placeholdersConfig != null) {
            validateLiveRegistrations(placeholdersConfig, controller, issues);
        }
        return List.copyOf(issues);
    }

    private static void add(List<ValidationIssue> issues, Severity severity, String loc,
                            String fallbackMsg, String key, Map<String, String> args) {
        issues.add(new ValidationIssue(severity, loc, fallbackMsg, key, args));
    }

    private static void validateCoreConfig(CoreConfig cfg, List<ValidationIssue> issues) {
        String id = cfg.placeholderIdentifier();
        if (id == null || !IDENTIFIER_PATTERN.matcher(id).matches()) {
            add(issues, Severity.ERROR, "config.yml:placeholder.identifier",
                    "Invalid identifier '" + id + "' (must match [a-z0-9_-]{1,32}).",
                    "validate.issue.invalid-identifier", Map.of("value", String.valueOf(id)));
        }
        if (cfg.rawMaxNestedPapiDepth() < 1 || cfg.rawMaxNestedPapiDepth() > 8) {
            add(issues, Severity.WARNING, "config.yml:placeholder.max-nested-depth",
                    "Unusual max-nested-depth: " + cfg.rawMaxNestedPapiDepth() + " (valid range 1..8, clamped to " + cfg.maxNestedPapiDepth() + ").",
                    "validate.issue.unusual-depth", Map.of(
                            "raw", String.valueOf(cfg.rawMaxNestedPapiDepth()),
                            "clamped", String.valueOf(cfg.maxNestedPapiDepth())
                    ));
        }
    }

    private static void validateServerModule(ConfigView cfg, List<ValidationIssue> issues) {
        if (cfg == null) return;
        checkStringFormat(cfg.getString("tps-format", "%.1f"), "placeholders.yml:modules.server.tps-format", issues);
        checkStringFormat(cfg.getString("mspt-format", "%.1f"), "placeholders.yml:modules.server.mspt-format", issues);
        checkStringFormat(cfg.getString("ram-percent-format", "%.0f"), "placeholders.yml:modules.server.ram-percent-format", issues);
    }

    private static void checkStringFormat(String fmt, String loc, List<ValidationIssue> issues) {
        try {
            String.format(Locale.US, fmt, 20.0);
        } catch (IllegalArgumentException e) {
            add(issues, Severity.ERROR, loc,
                    "Invalid String.format pattern '" + fmt + "': " + e.getMessage(),
                    "validate.issue.invalid-format", Map.of("value", fmt, "detail", String.valueOf(e.getMessage())));
        }
    }

    private static void validateTimeModule(ConfigView cfg, List<ValidationIssue> issues) {
        if (cfg == null) return;
        checkDatePattern(cfg.getString("date-format", "yyyy-MM-dd"), "modules.time.date-format", issues);
        checkDatePattern(cfg.getString("time-format", "HH:mm:ss"), "modules.time.time-format", issues);

        String tz = cfg.getString("timezone", "").trim();
        ZoneId defaultZone = ZoneId.systemDefault();
        if (!tz.isEmpty()) {
            ZoneId parsed = TimeCountdownPlaceholderModule.parseZone(tz, null);
            if (parsed == null) {
                add(issues, Severity.ERROR, "placeholders.yml:modules.time.timezone",
                        "Unknown timezone '" + tz + "'.",
                        "validate.issue.unknown-timezone", Map.of("value", tz));
            } else {
                defaultZone = parsed;
            }
        }

        ConfigView countdowns = cfg.getSection("countdowns");
        if (countdowns != null) {
            for (String name : countdowns.keys()) {
                ConfigView entry = countdowns.getDirectSection(name);
                String raw;
                ZoneId entryZone = defaultZone;
                if (entry != null) {
                    raw = entry.getString("target", "").trim();
                    String entryTz = entry.getString("timezone", "").trim();
                    if (!entryTz.isEmpty()) {
                        ZoneId parsed = TimeCountdownPlaceholderModule.parseZone(entryTz, null);
                        if (parsed == null) {
                            add(issues, Severity.ERROR, "modules.time.countdowns." + name + ".timezone",
                                    "Unknown timezone '" + entryTz + "'.",
                                    "validate.issue.unknown-timezone", Map.of("value", entryTz));
                        } else {
                            entryZone = parsed;
                        }
                    }
                } else {
                    raw = countdowns.getDirectString(name, "").trim();
                }
                if (raw.isEmpty()) {
                    add(issues, Severity.WARNING, "modules.time.countdowns." + name,
                            "Empty countdown timestamp.",
                            "validate.issue.empty-countdown", Map.of());
                    continue;
                }
                if (TimeCountdownPlaceholderModule.parseTargetInstant(raw, entryZone) == null) {
                    add(issues, Severity.ERROR, "modules.time.countdowns." + name,
                            "Unparseable countdown target '" + raw + "' (expected ISO-8601, yyyy-MM-dd HH:mm:ss, or epoch seconds).",
                            "validate.issue.invalid-countdown", Map.of("value", raw));
                }
            }
        }
    }

    private static void checkDatePattern(String pattern, String location, List<ValidationIssue> issues) {
        try {
            DateTimeFormatter.ofPattern(pattern, Locale.ROOT);
        } catch (IllegalArgumentException e) {
            add(issues, Severity.ERROR, "placeholders.yml:" + location,
                    "Invalid date/time pattern '" + pattern + "': " + e.getMessage(),
                    "validate.issue.invalid-date-pattern", Map.of("value", pattern, "detail", String.valueOf(e.getMessage())));
        }
    }

    private static void validateColoredStatsModule(ConfigView cfg, List<ValidationIssue> issues) {
        if (cfg == null) return;
        ConfigView thresholds = cfg.getSection("thresholds");
        if (thresholds == null) return;

        int pingGood = thresholds.getInt("ping.good-max", 60);
        int pingMedium = thresholds.getInt("ping.medium-max", 150);
        if (pingGood > pingMedium) {
            add(issues, Severity.WARNING, "modules.colored_stats.thresholds.ping",
                    "good-max (" + pingGood + ") is greater than medium-max (" + pingMedium + ").",
                    "validate.issue.threshold-order", Map.of("a", "good-max (" + pingGood + ")", "b", "medium-max (" + pingMedium + ")"));
        }
        double tpsGood = thresholds.getDouble("tps.good-min", 19.0);
        double tpsMedium = thresholds.getDouble("tps.medium-min", 16.0);
        if (tpsGood < tpsMedium) {
            add(issues, Severity.WARNING, "modules.colored_stats.thresholds.tps",
                    "good-min (" + tpsGood + ") is less than medium-min (" + tpsMedium + ").",
                    "validate.issue.threshold-order", Map.of("a", "good-min (" + tpsGood + ")", "b", "medium-min (" + tpsMedium + ")"));
        }
        double hpGood = thresholds.getDouble("health.good-ratio", 0.6);
        double hpMedium = thresholds.getDouble("health.medium-ratio", 0.3);
        if (hpGood < hpMedium) {
            add(issues, Severity.WARNING, "modules.colored_stats.thresholds.health",
                    "good-ratio (" + hpGood + ") is less than medium-ratio (" + hpMedium + ").",
                    "validate.issue.threshold-order", Map.of("a", "good-ratio (" + hpGood + ")", "b", "medium-ratio (" + hpMedium + ")"));
        }
        int foodGood = thresholds.getInt("food.good-min", 14);
        int foodMedium = thresholds.getInt("food.medium-min", 7);
        if (foodGood < foodMedium) {
            add(issues, Severity.WARNING, "modules.colored_stats.thresholds.food",
                    "good-min (" + foodGood + ") is less than medium-min (" + foodMedium + ").",
                    "validate.issue.threshold-order", Map.of("a", "good-min (" + foodGood + ")", "b", "medium-min (" + foodMedium + ")"));
        }
    }

    private static void validateConditionalModule(ConfigView cfg, List<ValidationIssue> issues) {
        if (cfg == null) return;
        ConfigView entries = cfg.getSection("entries");
        if (entries == null) return;
        for (String key : entries.keys()) {
            ConfigView entry = entries.getDirectSection(key);
            if (entry == null) continue;
            String base = "modules.conditional.entries." + key;
            List<ConfigView> cases = entry.getSectionList("cases");
            if (!cases.isEmpty()) {
                for (int i = 0; i < cases.size(); i++) {
                    validateConditionNode(cases.get(i), base + ".cases[" + i + "]", issues, 0);
                }
            } else {
                validateConditionNode(entry, base, issues, 0);
            }
        }
    }

    private static void validateConditionNode(ConfigView node, String loc, List<ValidationIssue> issues, int depth) {
        if (node == null || depth > 8) return;
        String expr = node.getString("placeholder", "").trim();
        String op = node.getString("operator", "equals").trim().toLowerCase(Locale.ROOT);
        String val = node.getString("value", "");
        if (!expr.isEmpty()) {
            if (!ConditionalPlaceholderModule.KNOWN_OPERATORS.contains(op)) {
                add(issues, Severity.ERROR, loc, "Unknown conditional operator '" + op + "'.",
                        "validate.issue.unknown-operator", Map.of("value", op));
            }
            boolean isRegex = "matches".equals(op) || "regex".equals(op) || "not-matches".equals(op) || "not-regex".equals(op);
            if (isRegex && !val.isEmpty() && val.indexOf('%') < 0 && val.indexOf('{') < 0 && val.indexOf('<') < 0) {
                try {
                    Pattern.compile(val);
                } catch (PatternSyntaxException e) {
                    add(issues, Severity.ERROR, loc, "Invalid regex '" + val + "': " + e.getDescription(),
                            "validate.issue.invalid-regex", Map.of("value", val, "detail", String.valueOf(e.getDescription())));
                }
            }
        }

        List<String> daysList = node.getStringList("days");
        if (daysList.isEmpty()) {
            String rawDays = node.getString("days", "").trim();
            if (!rawDays.isEmpty()) {
                daysList = List.of(rawDays.split(","));
            }
        }
        for (String d : daysList) {
            String norm = d.trim().toUpperCase(Locale.ROOT);
            if (!norm.isEmpty() && !VALID_DAYS.contains(norm)) {
                add(issues, Severity.ERROR, loc + ".days", "Invalid day of week '" + d + "'.",
                        "validate.issue.invalid-day", Map.of("value", d));
            }
        }

        String hours = node.getString("hours", "").trim();
        if (!hours.isEmpty()) {
            int dash = hours.indexOf('-');
            if (dash <= 0 || dash >= hours.length() - 1) {
                add(issues, Severity.ERROR, loc + ".hours",
                        "Invalid hours window '" + hours + "' (expected HH:mm-HH:mm).",
                        "validate.issue.invalid-hours", Map.of("value", hours));
            } else {
                try {
                    LocalTime.parse(hours.substring(0, dash).trim());
                    LocalTime.parse(hours.substring(dash + 1).trim());
                } catch (RuntimeException e) {
                    add(issues, Severity.ERROR, loc + ".hours",
                            "Invalid time format in hours '" + hours + "'.",
                            "validate.issue.invalid-hours-time", Map.of("value", hours));
                }
            }
        }

        String tz = node.getString("timezone", "").trim();
        if (!tz.isEmpty() && TimeCountdownPlaceholderModule.parseZone(tz, null) == null) {
            add(issues, Severity.ERROR, loc + ".timezone", "Unknown timezone '" + tz + "'.",
                    "validate.issue.unknown-timezone", Map.of("value", tz));
        }

        List<ConfigView> all = node.getSectionList("all");
        for (int i = 0; i < all.size(); i++) {
            validateConditionNode(all.get(i), loc + ".all[" + i + "]", issues, depth + 1);
        }
        List<ConfigView> any = node.getSectionList("any");
        for (int i = 0; i < any.size(); i++) {
            validateConditionNode(any.get(i), loc + ".any[" + i + "]", issues, depth + 1);
        }
        ConfigView not = node.getSection("not");
        if (not != null && !not.keys().isEmpty()) {
            validateConditionNode(not, loc + ".not", issues, depth + 1);
        }
    }

    private static void validateProxyModule(ConfigView cfg, List<ValidationIssue> issues) {
        if (cfg == null) return;
        long moduleTtl = Math.max(0L, cfg.getLong("cache-ttl-ms", 0L));
        if (cfg.getBoolean("parse-papi", false)) {
            add(issues, Severity.WARNING, "modules.proxy.parse-papi",
                    "parse-papi is enabled on proxy module; this double-parses external output and is unsafe.",
                    "validate.issue.proxy-parse-papi", Map.of());
        }
        ConfigView entries = cfg.getSection("entries");
        if (entries == null) return;
        for (String key : entries.keys()) {
            ConfigView entry = entries.getDirectSection(key);
            if (entry == null) continue;
            String loc = "modules.proxy.entries." + key;
            if (entry.getString("target", "").trim().isEmpty()) {
                add(issues, Severity.ERROR, loc, "Missing required 'target' placeholder.",
                        "validate.issue.missing-field", Map.of("field", "target"));
            }
            long entryTtl = Math.max(0L, entry.getLong("cache-ttl-ms", 0L));
            boolean entrySwr = entry.getBoolean("stale-while-revalidate", false);
            if (entrySwr && entryTtl <= 0L) {
                add(issues, Severity.WARNING, loc,
                        "stale-while-revalidate is true but cache-ttl-ms is 0 (SWR has no effect).",
                        "validate.issue.swr-no-ttl", Map.of());
            }
            if (moduleTtl > 0L && (entryTtl > 0L || entrySwr)) {
                add(issues, Severity.WARNING, loc,
                        "modules.proxy.cache-ttl-ms (" + moduleTtl + "ms) masks per-alias cache-ttl-ms/SWR; set modules.proxy.cache-ttl-ms to 0.",
                        "validate.issue.proxy-double-cache", Map.of("ttl", String.valueOf(moduleTtl)));
            }
            List<String> stepIssues = new ArrayList<>();
            PlaceholderPipeline.validate(entry.getStringList("pipeline"), loc, stepIssues);
            for (String msg : stepIssues) {
                issues.add(new ValidationIssue(Severity.ERROR, loc + ".pipeline", msg));
            }
        }
    }

    private static void validatePipelineModule(ConfigView cfg, List<ValidationIssue> issues) {
        if (cfg == null) return;
        ConfigView entries = cfg.getSection("entries");
        if (entries == null) return;
        for (String key : entries.keys()) {
            ConfigView entry = entries.getDirectSection(key);
            if (entry == null) continue;
            String loc = "modules.pipeline.entries." + key;
            if (entry.getString("source", "").trim().isEmpty()) {
                add(issues, Severity.ERROR, loc, "Missing required 'source' expression.",
                        "validate.issue.missing-field", Map.of("field", "source"));
            }
            List<String> steps = entry.getStringList("steps");
            if (steps.isEmpty()) {
                add(issues, Severity.WARNING, loc, "Pipeline has no steps configured.",
                        "validate.issue.empty-pipeline", Map.of());
            } else {
                List<String> stepIssues = new ArrayList<>();
                PlaceholderPipeline.validate(steps, loc, stepIssues);
                for (String msg : stepIssues) {
                    issues.add(new ValidationIssue(Severity.ERROR, loc + ".steps", msg));
                }
            }
        }
    }

    private static void validateLookupModule(ConfigView cfg, List<ValidationIssue> issues) {
        if (cfg == null) return;
        ConfigView entries = cfg.getSection("entries");
        if (entries == null) return;
        for (String key : entries.keys()) {
            ConfigView entry = entries.getDirectSection(key);
            if (entry == null) continue;
            String loc = "modules.lookup.entries." + key;
            if (entry.getString("source", "").trim().isEmpty()) {
                add(issues, Severity.ERROR, loc, "Missing required 'source' expression.",
                        "validate.issue.missing-field", Map.of("field", "source"));
            }
            ConfigView map = entry.getSection("map");
            if (map == null || map.keys().isEmpty()) {
                add(issues, Severity.WARNING, loc, "Lookup table 'map' is empty.",
                        "validate.issue.empty-lookup-map", Map.of());
            }
            List<String> pipelineSteps = entry.getStringList("pipeline");
            if (!pipelineSteps.isEmpty()) {
                List<String> stepIssues = new ArrayList<>();
                PlaceholderPipeline.validate(pipelineSteps, loc, stepIssues);
                for (String msg : stepIssues) {
                    issues.add(new ValidationIssue(Severity.ERROR, loc + ".pipeline", msg));
                }
            }
        }
    }

    private static void validateLiveRegistrations(PlaceholdersConfig placeholdersConfig,
                                                  PlaceholderModuleController controller,
                                                  List<ValidationIssue> issues) {
        Map<String, String> seenExact = new LinkedHashMap<>();
        Map<String, String> seenRelational = new LinkedHashMap<>();
        Map<String, ModuleStatus> statuses = controller.statuses();

        for (Map.Entry<String, PlaceholderModule> e : controller.allModules().entrySet()) {
            String modId = e.getKey();
            PlaceholderModule mod = e.getValue();
            if (statuses.get(modId) != ModuleStatus.ENABLED) continue;

            Set<String> disabled = placeholdersConfig.disabledPlaceholders(modId);
            for (String k : mod.exactKeys()) {
                String norm = k.toLowerCase(Locale.ROOT);
                if (disabled.contains(norm)) continue;
                String prev = seenExact.putIfAbsent(norm, modId);
                if (prev != null && !prev.equals(modId)) {
                    add(issues, Severity.WARNING, "modules." + modId,
                            "Duplicate exact placeholder key '" + norm + "' (also declared by module '" + prev + "').",
                            "validate.issue.duplicate-key", Map.of("key", norm, "other", prev));
                }
            }
            for (String rk : mod.relationalKeys()) {
                String norm = rk.toLowerCase(Locale.ROOT);
                if (disabled.contains(norm)) continue;
                String prev = seenRelational.putIfAbsent(norm, modId);
                if (prev != null && !prev.equals(modId)) {
                    add(issues, Severity.WARNING, "modules." + modId,
                            "Duplicate relational placeholder key '" + norm + "' (also declared by module '" + prev + "').",
                            "validate.issue.duplicate-key", Map.of("key", norm, "other", prev));
                }
            }

            for (String dis : disabled) {
                if (dis.endsWith("*")) continue;
                boolean known = mod.exactKeys().stream().anyMatch(k -> k.equalsIgnoreCase(dis))
                        || mod.relationalKeys().stream().anyMatch(k -> k.equalsIgnoreCase(dis))
                        || mod.keyPrefixes().stream().anyMatch(p -> dis.startsWith(p.toLowerCase(Locale.ROOT)) || p.equalsIgnoreCase(dis))
                        || mod.relationalPrefixes().stream().anyMatch(p -> dis.startsWith(p.toLowerCase(Locale.ROOT)) || p.equalsIgnoreCase(dis));
                if (!known) {
                    add(issues, Severity.WARNING, "modules." + modId + ".disabled-placeholders",
                            "Disabled entry '" + dis + "' does not match any key/prefix of module '" + modId + "'.",
                            "validate.issue.dead-disabled-key", Map.of("key", dis, "module", modId));
                }
            }
        }
    }
}
