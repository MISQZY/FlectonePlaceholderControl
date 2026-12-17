package org.misqzy.flectoneplaceholdercontrol.common.lang;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Loads and renders MiniMessage localization strings into Adventure
 * {@link Component}s (for console / Spigot fallback) or resolved MiniMessage
 * markup (for FlectonePulse's {@code MessageDispatcher}), with deterministic
 * per-key locale fallback and {@code <primary>}/{@code <secondary>}/{@code <fcolor:N>} support.
 */
public final class Messages implements MessageLookup {

    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final Pattern FCOLOR_OPEN = Pattern.compile("(?i)<fcolor:(\\d{1,9})>");
    private static final Pattern FCOLOR_CLOSE = Pattern.compile("(?i)</fcolor(?::\\d{1,9})?>");
    private static final Pattern THEME_TAG = Pattern.compile("(?i)<(/?)(primary|secondary)>");
    private static final Pattern HEX6 = Pattern.compile("^#?([0-9a-fA-F]{6})$");
    private static final Pattern HEX3 = Pattern.compile("^#([0-9a-fA-F])([0-9a-fA-F])([0-9a-fA-F])$");
    private static final Map<Integer, String> FALLBACK_FCOLORS = Map.of(
            1, "<#a6d8ff>",
            2, "<#4da6ff>",
            3, "<#ffffff>",
            4, "<#d9eaff>"
    );

    /**
     * Placeholder value inlined as literal escaped text before MiniMessage
     * parses the string (needed inside quoted tag arguments such as
     * {@code <click:suggest_command:'<command>'>}).
     */
    public record TemplateText(String value) {}

    /**
     * Trusted MiniMessage markup (sourced exclusively from localization files,
     * never from untrusted user input) inlined without escaping tags.
     */
    public record RawMarkup(String markup) {}

    private final Map<String, ConfigView> locales;
    private final String defaultLocale;
    private final String primaryColor;
    private final String secondaryColor;
    private final Supplier<Map<Integer, String>> fcolors;

    public Messages(Map<String, ConfigView> locales, String defaultLocale,
                    String primaryColor, String secondaryColor, Supplier<Map<Integer, String>> fcolors) {
        Map<String, ConfigView> ordered = new LinkedHashMap<>();
        if (locales != null) {
            for (Map.Entry<String, ConfigView> e : locales.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    ordered.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
                }
            }
        }
        this.locales = Collections.unmodifiableMap(ordered);
        this.defaultLocale = defaultLocale != null ? defaultLocale.toLowerCase(Locale.ROOT) : "en";
        this.primaryColor = normalizeColorTag(primaryColor);
        this.secondaryColor = normalizeColorTag(secondaryColor);
        this.fcolors = fcolors != null ? fcolors : Map::of;
    }

    @Override
    public boolean hasLocale(String locale) {
        return locale != null && locales.containsKey(locale.toLowerCase(Locale.ROOT));
    }

    @Override
    public Set<String> loadedLocales() {
        return locales.keySet();
    }

    @Override
    public String defaultLocale() {
        return defaultLocale;
    }

    @Override
    public String raw(String key) {
        return raw(defaultLocale, key);
    }

    @Override
    public String raw(String locale, String key) {
        String value = rawOrNull(locale, key);
        return value != null ? value : "<red>Missing message: " + key + "</red>";
    }

    @Override
    public String rawOrNull(String key) {
        return rawOrNull(defaultLocale, key);
    }

    @Override
    public String rawOrNull(String locale, String key) {
        String norm = locale != null ? locale.toLowerCase(Locale.ROOT) : null;
        if (norm != null) {
            String v = lookup(norm, key);
            if (v != null) return v;
        }
        if (defaultLocale != null && !defaultLocale.equals(norm)) {
            String v = lookup(defaultLocale, key);
            if (v != null) return v;
        }
        if (!"en".equals(norm) && !"en".equals(defaultLocale)) {
            String v = lookup("en", key);
            if (v != null) return v;
        }
        return locales.isEmpty() ? null : locales.values().iterator().next().getString(key, null);
    }

    public Component get(String key) {
        return get(defaultLocale, key, Map.of());
    }

    public Component get(String locale, String key) {
        return get(locale, key, Map.of());
    }

    public Component get(String key, Map<String, Object> placeholders) {
        return get(defaultLocale, key, placeholders);
    }

    public Component get(String locale, String key, Map<String, Object> placeholders) {
        String expanded = expand(raw(locale, key), placeholders, false);
        return MINI.deserialize(expanded, buildResolver(placeholders));
    }

    public String rawForDispatch(String key, Map<String, Object> placeholders) {
        return rawForDispatch(defaultLocale, key, placeholders);
    }

    /**
     * Produces a resolved MiniMessage string for FlectonePulse's
     * {@code MessageDispatcher} (preserving {@code <fcolor:N>} tags so
     * FlectonePulse applies each player's personal color palette).
     */
    public String rawForDispatch(String locale, String key, Map<String, Object> placeholders) {
        return rawForDispatch(locale, key, placeholders, true);
    }

    /**
     * Produces a resolved MiniMessage string for FlectonePulse's
     * {@code MessageDispatcher}. When {@code preserveFcolors} is {@code true},
     * {@code <fcolor:N>} tags stay intact for FlectonePulse's personal palettes;
     * when {@code false}, {@code <fcolor:N>} tags are resolved locally to fallback hex.
     */
    public String rawForDispatch(String locale, String key, Map<String, Object> placeholders, boolean preserveFcolors) {
        return expand(raw(locale, key), placeholders, true, preserveFcolors);
    }

    /** Defangs raw section signs so MiniMessage does not reject them. */
    public static String neutralizeLegacy(String value) {
        if (value == null || value.isEmpty() || value.indexOf('§') < 0) return value;
        return value.replace("§", "§\u200B");
    }

    /** Deserializes arbitrary MiniMessage text (resolving {@code <primary>}, {@code <secondary>}, and {@code <fcolor:N>}). */
    public Component deserializeRich(String raw) {
        if (raw == null || raw.isEmpty()) return Component.empty();
        try {
            return MINI.deserialize(expand(raw, Map.of(), false, false));
        } catch (RuntimeException ignored) {
            return Component.text(raw);
        }
    }

    private String lookup(String locale, String key) {
        ConfigView view = locales.get(locale);
        return view != null ? view.getString(key, null) : null;
    }

    private String expand(String template, Map<String, Object> placeholders, boolean forDispatch) {
        return expand(template, placeholders, forDispatch, forDispatch);
    }

    private String expand(String template, Map<String, Object> placeholders, boolean forDispatch, boolean preserveFcolors) {
        if (template == null || template.isEmpty()) return "";
        String text = neutralizeLegacy(template);

        // 1. Inline trusted RawMarkup first so theme tags (<primary>/<secondary>) inside it are expanded.
        Map<String, Object> rawMarkupMap = collectRawMarkup(placeholders);
        if (!rawMarkupMap.isEmpty()) {
            text = substituteInline(text, rawMarkupMap);
        }

        // 2. Expand theme tags (<primary>/<secondary>) and <fcolor:N> BEFORE inlining untrusted values.
        String lowerText = text.toLowerCase(Locale.ROOT);
        boolean needsPalette = !preserveFcolors && (lowerText.contains("fcolor")
                || primaryColor.toLowerCase(Locale.ROOT).contains("fcolor")
                || secondaryColor.toLowerCase(Locale.ROOT).contains("fcolor"));
        Map<Integer, String> palette = needsPalette ? readPalette() : null;

        String pOpen = preserveFcolors ? primaryColor : resolveFcolors(primaryColor, palette);
        String sOpen = preserveFcolors ? secondaryColor : resolveFcolors(secondaryColor, palette);
        String pClose = closeTagFor(pOpen);
        String sClose = closeTagFor(sOpen);

        text = replaceThemeTags(text, pOpen, pClose, sOpen, sClose);

        if (preserveFcolors) {
            text = FCOLOR_CLOSE.matcher(text).replaceAll("");
        } else if (text.indexOf('<') >= 0 && text.toLowerCase(Locale.ROOT).contains("fcolor")) {
            text = resolveFcolors(text, palette != null ? palette : readPalette());
            text = FCOLOR_CLOSE.matcher(text).replaceAll("");
        }

        // 3. Inline TemplateText (and plain values when dispatching as raw MiniMessage).
        Map<String, Object> valueMap = collectValues(placeholders, forDispatch);
        if (!valueMap.isEmpty()) {
            text = substituteInline(text, valueMap);
        }
        return text;
    }

    private static Map<String, Object> collectRawMarkup(Map<String, Object> placeholders) {
        if (placeholders == null || placeholders.isEmpty()) return Map.of();
        Map<String, Object> out = new HashMap<>();
        for (Map.Entry<String, Object> e : placeholders.entrySet()) {
            if (e.getKey() != null && e.getValue() instanceof RawMarkup) {
                out.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
            }
        }
        return out;
    }

    private static Map<String, Object> collectValues(Map<String, Object> placeholders, boolean includePlain) {
        if (placeholders == null || placeholders.isEmpty()) return Map.of();
        Map<String, Object> out = new HashMap<>();
        for (Map.Entry<String, Object> e : placeholders.entrySet()) {
            if (e.getKey() == null) continue;
            Object v = e.getValue();
            if (v instanceof RawMarkup) continue;
            if (v instanceof TemplateText || includePlain) {
                out.put(e.getKey().toLowerCase(Locale.ROOT), v);
            }
        }
        return out;
    }

    /**
     * Context-aware inline substitution: tracks whether each {@code <key>} token
     * sits inside a quoted MiniMessage tag attribute (e.g. {@code <click:suggest_command:'<cmd>'>}
     * or {@code <hover:show_text:'...<desc>...'>}) or in ordinary body text.
     * Quotes and trailing backslashes are escaped ONLY inside quoted tag attributes,
     * never corrupting body text like {@code Don't panic}.
     */
    private static String substituteInline(String text, Map<String, Object> inlineMap) {
        if (text.indexOf('<') < 0) return text;
        StringBuilder sb = new StringBuilder(text.length() + 16);
        int len = text.length();
        boolean inTag = false;
        boolean literalAttrTag = false;
        char quoteChar = 0;
        int i = 0;

        while (i < len) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < len) {
                sb.append(c).append(text.charAt(i + 1));
                i += 2;
                continue;
            }
            if (inTag) {
                if (quoteChar != 0) {
                    if (c == quoteChar) {
                        quoteChar = 0;
                        sb.append(c);
                        i++;
                        continue;
                    }
                } else if (c == '\'' || c == '"') {
                    quoteChar = c;
                    sb.append(c);
                    i++;
                    continue;
                } else if (c == '>') {
                    inTag = false;
                    literalAttrTag = false;
                    sb.append(c);
                    i++;
                    continue;
                }
            }

            if (c == '<') {
                int end = text.indexOf('>', i + 1);
                if (end > i + 1) {
                    String candidate = text.substring(i + 1, end);
                    String lowerKey = candidate.toLowerCase(Locale.ROOT);
                    if (isSimplePlaceholderName(candidate) && inlineMap.containsKey(lowerKey)) {
                        Object val = inlineMap.get(lowerKey);
                        boolean insideQuotedAttr = inTag && quoteChar != 0;
                        sb.append(formatInlineValue(val, insideQuotedAttr, literalAttrTag, quoteChar));
                        i = end + 1;
                        continue;
                    }
                }
                if (!inTag) {
                    inTag = true;
                    // Click payloads (<click:copy_to_clipboard:'...'>, <click:run_command:'...'>) are raw strings,
                    // not MiniMessage, so '<' must stay literal rather than becoming '\<'.
                    literalAttrTag = text.regionMatches(true, i + 1, "click:", 0, 6);
                }
            }

            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    private static boolean isSimplePlaceholderName(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_' || c == '.' || c == '-';
            if (!ok) return false;
        }
        return !s.isEmpty();
    }

    private static String formatInlineValue(Object val, boolean insideQuotedAttr, boolean literalAttrTag, char quoteChar) {
        if (val instanceof RawMarkup r) {
            return neutralizeLegacy(r.markup() != null ? r.markup() : "");
        }
        String raw = val instanceof TemplateText t ? (t.value() != null ? t.value() : "") : String.valueOf(val);
        String escaped = neutralizeLegacy(raw).replace("\\", "\\\\");
        if (!(insideQuotedAttr && literalAttrTag)) {
            // Escape ALL '<' (not just standard MiniMessage tags) so custom FlectonePulse tags
            // like <fcolor:2> or <display_name> inside untrusted values cannot inject markup.
            escaped = escaped.replace("<", "\\<");
        }
        if (insideQuotedAttr) {
            if (quoteChar == '\'') return escaped.replace("'", "\\'");
            if (quoteChar == '"') return escaped.replace("\"", "\\\"");
            return escaped.replace("'", "\\'").replace("\"", "\\\"");
        }
        return escaped;
    }

    private static String replaceThemeTags(String text, String pOpen, String pClose, String sOpen, String sClose) {
        Matcher m = THEME_TAG.matcher(text);
        if (!m.find()) return text;
        Deque<String> openStack = new ArrayDeque<>();
        StringBuilder sb = new StringBuilder(text.length() + 16);
        do {
            boolean closing = !m.group(1).isEmpty();
            boolean primary = "primary".equalsIgnoreCase(m.group(2));
            String openTag = primary ? pOpen : sOpen;
            String closeTag = primary ? pClose : sClose;
            String repl;
            if (!closing) {
                openStack.push(openTag);
                repl = openTag;
            } else {
                if (!openStack.isEmpty()) {
                    openStack.pop();
                }
                if (!closeTag.isEmpty()) {
                    repl = closeTag;
                } else if (!openStack.isEmpty()) {
                    // Self-closing / non-closable tag (e.g. <fcolor:2>): restore enclosing theme color (<fcolor:1>).
                    repl = openStack.peek();
                } else {
                    repl = "";
                }
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(repl));
        } while (m.find());
        m.appendTail(sb);
        return sb.toString();
    }

    private static String resolveFcolors(String text, Map<Integer, String> palette) {
        if (text == null || text.isEmpty() || text.indexOf('<') < 0) return text != null ? text : "";
        Matcher m = FCOLOR_OPEN.matcher(text);
        if (!m.find()) return text;
        StringBuilder sb = new StringBuilder(text.length() + 16);
        do {
            int idx = Integer.parseInt(m.group(1));
            String color = palette != null ? palette.get(idx) : null;
            if (color == null) color = FALLBACK_FCOLORS.get(idx);
            String repl = color != null ? normalizeColorTag(color) : "";
            m.appendReplacement(sb, Matcher.quoteReplacement(repl));
        } while (m.find());
        m.appendTail(sb);
        return sb.toString();
    }

    private Map<Integer, String> readPalette() {
        try {
            Map<Integer, String> map = fcolors.get();
            return map != null ? map : Map.of();
        } catch (RuntimeException e) {
            return Map.of();
        }
    }

    private static TagResolver buildResolver(Map<String, Object> placeholders) {
        if (placeholders == null || placeholders.isEmpty()) return TagResolver.empty();
        TagResolver.Builder builder = TagResolver.builder();
        for (Map.Entry<String, Object> entry : placeholders.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof TemplateText || value instanceof RawMarkup || entry.getKey() == null) continue;
            try {
                builder.resolver(Placeholder.unparsed(entry.getKey().toLowerCase(Locale.ROOT), String.valueOf(value)));
            } catch (IllegalArgumentException ignored) {
                // Skip invalid MiniMessage tag names
            }
        }
        return builder.build();
    }

    static String normalizeColorTag(String raw) {
        if (raw == null) return "";
        String v = raw.trim();
        if (v.isEmpty() || v.indexOf('§') >= 0) return "";
        if (v.startsWith("<") && v.endsWith(">")) return v;
        Matcher h6 = HEX6.matcher(v);
        if (h6.matches()) return "<#" + h6.group(1).toLowerCase(Locale.ROOT) + ">";
        Matcher h3 = HEX3.matcher(v);
        if (h3.matches()) {
            return "<#" + h3.group(1) + h3.group(1) + h3.group(2) + h3.group(2) + h3.group(3) + h3.group(3) + ">";
        }
        if (v.matches("[a-zA-Z0-9_:#-]+")) return "<" + v + ">";
        return "";
    }

    private static String closeTagFor(String opening) {
        if (opening == null || !opening.startsWith("<") || !opening.endsWith(">") || opening.length() < 3) return "";
        String inner = opening.substring(1, opening.length() - 1).trim();
        if (inner.isEmpty() || inner.startsWith("/") || inner.startsWith("!")) return "";
        int colon = inner.indexOf(':');
        String name = (colon < 0 ? inner : inner.substring(0, colon)).trim();
        if (name.equalsIgnoreCase("fcolor") || name.equalsIgnoreCase("reset")) return "";
        return "</" + name + ">";
    }
}
