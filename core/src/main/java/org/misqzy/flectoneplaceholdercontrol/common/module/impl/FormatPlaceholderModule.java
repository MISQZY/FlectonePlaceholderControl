package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Pluralizer;
import org.misqzy.flectoneplaceholdercontrol.common.lang.TimeFormatter;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderInputUtil;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;
import org.misqzy.flectoneplaceholdercontrol.common.module.ValueFormatter;

import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.Set;

/**
 * Dynamic text/number transformation placeholders:
 * {@code format_compact}, {@code format_number}, {@code format_duration},
 * {@code format_upper}, {@code format_lower}, {@code format_capitalize},
 * {@code format_strip}, {@code format_escape}, {@code format_trim},
 * {@code format_fallback}, and {@code format_plural}.
 *
 * <p>Shares formatting rules and configured suffixes/separators with
 * {@code PlaceholderPipeline} via {@link ValueFormatter}.</p>
 */
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public final class FormatPlaceholderModule implements PlaceholderModule {

    private static final String COMPACT = "format_compact_";
    private static final String NUMBER = "format_number_";
    private static final String DURATION = "format_duration_";
    private static final String UPPER = "format_upper_";
    private static final String LOWER = "format_lower_";
    private static final String CAPITALIZE = "format_capitalize_";
    private static final String STRIP = "format_strip_";
    private static final String ESCAPE = "format_escape_";
    private static final String TRIM = "format_trim_";
    private static final String FALLBACK = "format_fallback_";
    private static final String PLURAL = "format_plural_";

    private static final Set<String> PREFIXES = Set.of(
            COMPACT, NUMBER, DURATION, UPPER, LOWER, CAPITALIZE, STRIP, ESCAPE, TRIM, FALLBACK, PLURAL
    );

    private static final Set<String> DOCUMENTED = Set.of(
            "format_compact_<value>",
            "format_number_<decimals>_<value>",
            "format_duration_<seconds>",
            "format_upper_<value>",
            "format_lower_<value>",
            "format_capitalize_<value>",
            "format_strip_<value>",
            "format_escape_<value>",
            "format_trim_<length>_<value>",
            "format_fallback_<default>_<value>",
            "format_plural_<count>_<one>_<few>_<many>"
    );

    private final Provider<PlaceholderModuleController> controllerProvider;
    private final Provider<Messages> messagesProvider;

    private volatile ValueFormatter.Settings settings = ValueFormatter.Settings.DEFAULT;

    @Override public String id() { return "format"; }
    @Override public String descriptionKey() { return "module.description.format"; }
    @Override public Set<String> keyPrefixes() { return PREFIXES; }
    @Override public Set<String> documentedPlaceholders() { return DOCUMENTED; }

    @Override
    public void configure(ConfigView cfg) {
        String groupingRaw = cfg.getString("number-separators.grouping", ",");
        String decimalRaw = cfg.getString("number-separators.decimal", ".");
        char grouping = groupingRaw.isEmpty() ? ',' : groupingRaw.charAt(0);
        char decimal = decimalRaw.isEmpty() ? '.' : decimalRaw.charAt(0);

        ValueFormatter.Settings next = new ValueFormatter.Settings(
                cfg.getString("ellipsis", "..."),
                cfg.getString("compact-suffixes.thousand", "k"),
                cfg.getString("compact-suffixes.million", "M"),
                cfg.getString("compact-suffixes.billion", "B"),
                cfg.getString("compact-suffixes.trillion", "T"),
                grouping,
                decimal
        );
        this.settings = next;
        ValueFormatter.setDefaults(next);
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        ValueFormatter.Settings cfg = this.settings;
        String raw = (context.rawParams() != null && context.rawParams().equalsIgnoreCase(key)) ? context.rawParams() : key;
        String lower = raw.toLowerCase(Locale.ROOT);

        if (lower.startsWith(COMPACT)) {
            String value = resolveInput(context, raw.substring(COMPACT.length()));
            return ValueFormatter.formatCompact(value, cfg);
        }
        if (lower.startsWith(NUMBER)) {
            String rest = raw.substring(NUMBER.length());
            List<String> parts = PlaceholderInputUtil.splitAtDepthZero(rest, '_', 2);
            if (parts.size() < 2) return null;
            int decimals;
            try {
                decimals = Integer.parseInt(parts.get(0));
            } catch (NumberFormatException e) {
                return null;
            }
            if (decimals < 0 || decimals > 8) return null;
            String value = resolveInput(context, parts.get(1));
            return ValueFormatter.formatNumber(value, decimals, cfg);
        }
        if (lower.startsWith(DURATION)) {
            String value = resolveInput(context, raw.substring(DURATION.length()));
            OptionalDouble parsed = PlaceholderInputUtil.parseLocaleNumber(value);
            if (parsed.isEmpty()) return value;
            long seconds = Math.max(0L, Math.round(parsed.getAsDouble()));
            Messages messages = messagesProvider != null ? messagesProvider.get() : null;
            return TimeFormatter.formatDurationSeconds(seconds, messages, context.locale());
        }
        if (lower.startsWith(UPPER)) {
            return resolveInput(context, raw.substring(UPPER.length())).toUpperCase(Locale.ROOT);
        }
        if (lower.startsWith(LOWER)) {
            return resolveInput(context, raw.substring(LOWER.length())).toLowerCase(Locale.ROOT);
        }
        if (lower.startsWith(CAPITALIZE)) {
            return ValueFormatter.capitalizeWords(resolveInput(context, raw.substring(CAPITALIZE.length())));
        }
        if (lower.startsWith(STRIP)) {
            return ValueFormatter.stripFormatting(resolveInput(context, raw.substring(STRIP.length())));
        }
        if (lower.startsWith(ESCAPE)) {
            return ValueFormatter.escapeMiniMessage(resolveInput(context, raw.substring(ESCAPE.length())));
        }
        if (lower.startsWith(TRIM)) {
            String rest = raw.substring(TRIM.length());
            List<String> parts = PlaceholderInputUtil.splitAtDepthZero(rest, '_', 2);
            if (parts.size() < 2) return null;
            int maxLen;
            try {
                maxLen = Integer.parseInt(resolveInput(context, parts.get(0)).trim());
            } catch (NumberFormatException e) {
                return null;
            }
            if (maxLen < 0) return null;
            String value = resolveInput(context, parts.get(1));
            return ValueFormatter.trimCodePoints(value, maxLen, cfg.ellipsis());
        }
        if (lower.startsWith(FALLBACK)) {
            String rest = raw.substring(FALLBACK.length());
            List<String> parts = PlaceholderInputUtil.splitAtDepthZero(rest, '_', 2);
            if (parts.size() < 2) return null;
            String value = resolveInput(context, parts.get(1));
            if (value.isBlank()) {
                return resolveInput(context, parts.get(0));
            }
            return value;
        }
        if (lower.startsWith(PLURAL)) {
            String rest = raw.substring(PLURAL.length());
            List<String> parts = PlaceholderInputUtil.splitAtDepthZero(rest, '_', 4);
            if (parts.size() < 3) return null;
            String countRaw = resolveInput(context, parts.get(0));
            OptionalDouble parsed = PlaceholderInputUtil.parseLocaleNumber(countRaw);
            if (parsed.isEmpty()) return null;
            long count = Math.round(parsed.getAsDouble());
            String one = resolveInput(context, parts.get(1));
            String few = parts.size() >= 4 ? resolveInput(context, parts.get(2)) : "";
            String many = parts.size() >= 4 ? resolveInput(context, parts.get(3)) : resolveInput(context, parts.get(2));
            String locale = context.locale();
            if ((locale == null || locale.isBlank()) && messagesProvider != null && messagesProvider.get() != null) {
                locale = messagesProvider.get().defaultLocale();
            }
            return Pluralizer.select(locale, count, one, few, many);
        }
        return null;
    }

    private String resolveInput(PlaceholderContext context, String rawInput) {
        if (rawInput == null || rawInput.isEmpty()) return "";
        String parsed = PlaceholderInputUtil.resolveNestedInput(controllerProvider.get(), context, rawInput);
        return parsed != null ? parsed : "";
    }
}
