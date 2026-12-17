package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Exposes admin-defined static key/value placeholders declared under
 * {@code modules.static.entries} in {@code placeholders.yml}.
 *
 * <p>Each entry can be either a plain scalar string or a per-locale map
 * (e.g. {@code { en: "Welcome", ru: "Добро пожаловать", default: "Welcome" }}).</p>
 */
@Singleton
public final class StaticPlaceholderModule implements PlaceholderModule {

    private record StaticEntry(String scalar, Map<String, String> localized) {
        boolean isLocalized() {
            return localized != null && !localized.isEmpty();
        }
    }

    private record Config(Map<String, StaticEntry> entries, boolean parsePapi) {}

    private final Provider<Messages> messagesProvider;
    private volatile Config config = new Config(Map.of(), false);

    public StaticPlaceholderModule() {
        this(null);
    }

    @Inject
    public StaticPlaceholderModule(Provider<Messages> messagesProvider) {
        this.messagesProvider = messagesProvider;
    }

    @Override
    public String id() {
        return "static";
    }

    @Override
    public String descriptionKey() {
        return "module.description.static";
    }

    @Override
    public CacheScope cacheScope(String key, boolean relational) {
        Config cfg = this.config;
        if (cfg.parsePapi()) return CacheScope.PER_PLAYER_LOCALE;
        StaticEntry entry = key != null ? cfg.entries().get(key) : null;
        return (entry != null && entry.isLocalized()) ? CacheScope.PER_LOCALE : CacheScope.GLOBAL;
    }

    @Override
    public void configure(ConfigView cfg) {
        boolean parsePapi = cfg.getBoolean("parse-papi", false);
        Map<String, StaticEntry> parsed = new LinkedHashMap<>();
        ConfigView section = cfg.getSection("entries");
        if (section != null) {
            for (String key : section.keys()) {
                String normKey = key.toLowerCase(Locale.ROOT);
                ConfigView localeSection = section.getDirectSection(key);
                if (localeSection != null && !localeSection.keys().isEmpty()) {
                    Map<String, String> locMap = new LinkedHashMap<>();
                    for (String locKey : localeSection.keys()) {
                        String val = localeSection.getDirectString(locKey, null);
                        if (val != null) {
                            locMap.put(locKey.trim().replace('-', '_').toLowerCase(Locale.ROOT), val);
                        }
                    }
                    if (!locMap.isEmpty()) {
                        parsed.put(normKey, new StaticEntry(null, Collections.unmodifiableMap(locMap)));
                        continue;
                    }
                }
                String value = section.getDirectString(key, null);
                if (value != null) {
                    parsed.put(normKey, new StaticEntry(value, null));
                }
            }
        }
        this.config = new Config(Collections.unmodifiableMap(parsed), parsePapi);
    }

    @Override
    public Set<String> exactKeys() {
        return config.entries().keySet();
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        StaticEntry entry = config.entries().get(key);
        if (entry == null) return null;
        if (!entry.isLocalized()) return entry.scalar();
        String defaultLocale = messagesProvider != null && messagesProvider.get() != null
                ? messagesProvider.get().defaultLocale()
                : "en";
        return pickLocalized(entry.localized(), context != null ? context.locale() : null, defaultLocale);
    }

    public static String pickLocalized(Map<String, String> map, String locale, String defaultLocale) {
        if (map == null || map.isEmpty()) return "";
        if (locale != null && !locale.isBlank()) {
            String lower = locale.trim().toLowerCase(Locale.ROOT).replace('-', '_');
            String exact = map.get(lower);
            if (exact != null) return exact;
            int sep = lower.indexOf('_');
            if (sep > 0) {
                String lang = map.get(lower.substring(0, sep));
                if (lang != null) return lang;
            }
        }
        if (defaultLocale != null && !defaultLocale.isBlank()) {
            String defLoc = map.get(defaultLocale.trim().toLowerCase(Locale.ROOT));
            if (defLoc != null) return defLoc;
        }
        String fallback = map.get("default");
        if (fallback != null) return fallback;
        String en = map.get("en");
        if (en != null) return en;
        return map.values().iterator().next();
    }
}
