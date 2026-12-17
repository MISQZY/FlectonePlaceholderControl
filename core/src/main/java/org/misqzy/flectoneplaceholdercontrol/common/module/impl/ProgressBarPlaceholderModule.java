package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderInputUtil;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;

/**
 * Configurable progress bar placeholders:
 * <ul>
 *   <li>Named bars from {@code placeholders.yml} ({@code %fpc_bar_<name>%})</li>
 *   <li>Inline bars ({@code %fpc_bar_<current>_<max>_<length>%})</li>
 * </ul>
 * Supports nested {@code {...}} bracket PAPI expressions inside current/max values.
 */
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public final class ProgressBarPlaceholderModule implements PlaceholderModule {

    private static final String PREFIX = "bar_";

    private record BarDef(
            String currentExpr,
            String maxExpr,
            int length,
            String symbol,
            String completedColor,
            String remainingColor,
            String rounding,
            String resetTag
    ) {}

    private record Config(
            String defaultSymbol,
            String defaultCompletedColor,
            String defaultRemainingColor,
            String defaultRounding,
            String defaultResetTag,
            Map<String, BarDef> namedBars
    ) {}

    private final Provider<PlaceholderModuleController> controllerProvider;

    private volatile Config config = new Config("|", "<green>", "<gray>", "round", "", Map.of());

    @Override public String id() { return "progress"; }
    @Override public String descriptionKey() { return "module.description.progress"; }
    @Override public Set<String> keyPrefixes() { return Set.of(PREFIX); }

    @Override
    public Set<String> documentedPlaceholders() {
        Set<String> out = new LinkedHashSet<>();
        out.add("bar_<current>_<max>_<length>");
        for (String name : config.namedBars().keySet()) {
            out.add(PREFIX + name);
        }
        return Set.copyOf(out);
    }

    @Override
    public boolean handles(String key, boolean relational) {
        if (relational || key == null || !key.startsWith(PREFIX)) return false;
        String rest = key.substring(PREFIX.length());
        if (rest.isEmpty()) return false;
        if (config.namedBars().containsKey(rest)) return true;
        List<String> parts = PlaceholderInputUtil.splitAtDepthZero(rest, '_', 0);
        return parts.size() == 3
                && isNumericOrPlaceholder(parts.get(0))
                && isNumericOrPlaceholder(parts.get(1))
                && isNumericOrPlaceholder(parts.get(2));
    }

    @Override
    public void configure(ConfigView cfg) {
        String sym = cfg.getString("defaults.symbol", "|");
        if (sym == null || sym.isEmpty()) sym = "|";
        String completedColor = cfg.getString("defaults.completed-color", "<green>");
        String remainingColor = cfg.getString("defaults.remaining-color", "<gray>");
        String rounding = cfg.getString("defaults.rounding", "round").trim().toLowerCase(Locale.ROOT);
        String resetTag = cfg.getString("defaults.reset-tag", "");

        Map<String, BarDef> parsed = new LinkedHashMap<>();
        ConfigView bars = cfg.getSection("bars");
        if (bars != null) {
            for (String name : bars.keys()) {
                ConfigView entry = bars.getDirectSection(name);
                if (entry == null) continue;
                String barSym = entry.getString("symbol", sym);
                if (barSym == null || barSym.isEmpty()) barSym = sym;
                parsed.put(name.toLowerCase(Locale.ROOT), new BarDef(
                        entry.getString("current", "0"),
                        entry.getString("max", "100"),
                        clampLength(entry.getInt("length", 10)),
                        barSym,
                        entry.getString("completed-color", completedColor),
                        entry.getString("remaining-color", remainingColor),
                        entry.getString("rounding", rounding).trim().toLowerCase(Locale.ROOT),
                        entry.getString("reset-tag", resetTag)
                ));
            }
        }
        this.config = new Config(sym, completedColor, remainingColor, rounding, resetTag, Collections.unmodifiableMap(parsed));
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        if (!key.startsWith(PREFIX)) return null;
        Config cfg = this.config;
        String source = (context.rawParams() != null && context.rawParams().equalsIgnoreCase(key)) ? context.rawParams() : key;
        String rest = source.substring(PREFIX.length());
        if (rest.isEmpty()) return null;

        BarDef named = cfg.namedBars().get(rest.toLowerCase(Locale.ROOT));
        if (named != null) {
            double current = evalDouble(context, named.currentExpr());
            double max = evalDouble(context, named.maxExpr());
            return renderBar(current, max, named.length(), named.symbol(),
                    named.completedColor(), named.remainingColor(), named.rounding(), named.resetTag());
        }

        // Inline syntax: bar_<current>_<max>_<length>
        List<String> parts = PlaceholderInputUtil.splitAtDepthZero(rest, '_', 0);
        if (parts.size() != 3) return null;
        if (!isNumericOrPlaceholder(parts.get(0))
                || !isNumericOrPlaceholder(parts.get(1))
                || !isNumericOrPlaceholder(parts.get(2))) {
            return null;
        }
        double current = evalDouble(context, parts.get(0));
        double max = evalDouble(context, parts.get(1));
        int length = clampLength((int) Math.round(evalDouble(context, parts.get(2))));
        return renderBar(current, max, length, cfg.defaultSymbol(),
                cfg.defaultCompletedColor(), cfg.defaultRemainingColor(), cfg.defaultRounding(), cfg.defaultResetTag());
    }

    private static boolean isNumericOrPlaceholder(String token) {
        if (token == null || token.isBlank()) return false;
        return PlaceholderInputUtil.containsPlaceholderToken(token)
                || PlaceholderInputUtil.parseLocaleNumber(token).isPresent();
    }

    private double evalDouble(PlaceholderContext context, String expr) {
        if (expr == null || expr.isBlank()) return 0.0;
        String expanded = PlaceholderInputUtil.resolveNestedInput(controllerProvider.get(), context, expr);
        OptionalDouble parsed = PlaceholderInputUtil.parseLocaleNumber(expanded);
        return parsed.orElse(0.0);
    }

    private static int clampLength(int len) {
        return Math.max(1, Math.min(100, len));
    }

    private static String renderBar(double current, double max, int length, String symbol,
                                    String completedColor, String remainingColor, String rounding, String resetTag) {
        double ratio = max <= 0.0 ? 0.0 : Math.max(0.0, Math.min(1.0, current / max));
        int filled = switch (rounding) {
            case "floor" -> (int) Math.floor(ratio * length);
            case "ceil" -> (int) Math.ceil(ratio * length);
            default -> (int) Math.round(ratio * length);
        };
        filled = Math.max(0, Math.min(length, filled));
        int empty = length - filled;

        StringBuilder sb = new StringBuilder();
        if (filled > 0) {
            sb.append(completedColor);
            for (int i = 0; i < filled; i++) sb.append(symbol);
        }
        if (empty > 0) {
            sb.append(remainingColor);
            for (int i = 0; i < empty; i++) sb.append(symbol);
        }
        if (resetTag != null && !resetTag.isEmpty()) {
            sb.append(resetTag);
        }
        return sb.toString();
    }
}
