package org.misqzy.flectoneplaceholdercontrol.common.lang;

import java.util.Map;
import java.util.Set;

/**
 * Pure-JDK, relocation-safe view of the active localization catalog exposed
 * to external extensions via {@code ExtensionContext#messages()}.
 *
 * <p>Exposes only plain strings and MiniMessage markup so zero shaded Adventure
 * types ever cross the plugin/extension boundary.</p>
 */
public interface MessageLookup {

    boolean hasLocale(String locale);

    Set<String> loadedLocales();

    String defaultLocale();

    String raw(String key);

    String raw(String locale, String key);

    String rawOrNull(String key);

    String rawOrNull(String locale, String key);

    String rawForDispatch(String key, Map<String, Object> placeholders);

    String rawForDispatch(String locale, String key, Map<String, Object> placeholders);
}
