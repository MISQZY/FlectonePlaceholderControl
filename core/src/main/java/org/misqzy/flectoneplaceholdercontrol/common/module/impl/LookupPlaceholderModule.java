package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderInputUtil;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderPipeline;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Declarative key-to-value lookup/switch tables configured under
 * {@code modules.lookup.entries} in {@code placeholders.yml}.
 *
 * <p>Ideal for mapping worlds, biomes, ranks, gamemodes, or external status
 * codes to custom display labels without writing dozens of conditional cases.</p>
 */
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public final class LookupPlaceholderModule implements PlaceholderModule {

    private record LookupEntry(
            String source,
            boolean caseSensitive,
            Map<String, String> map,
            String defaultValue,
            PlaceholderPipeline pipeline
    ) {}

    private final Provider<PlaceholderModuleController> controllerProvider;
    private final Provider<Messages> messagesProvider;
    private final Platform platform;

    private volatile Map<String, LookupEntry> entries = Map.of();

    @Override public String id() { return "lookup"; }
    @Override public String descriptionKey() { return "module.description.lookup"; }
    @Override public Set<String> exactKeys() { return entries.keySet(); }

    @Override
    public void configure(ConfigView config) {
        Map<String, LookupEntry> parsed = new LinkedHashMap<>();
        ConfigView section = config.getSection("entries");
        if (section != null) {
            for (String key : section.keys()) {
                ConfigView entry = section.getDirectSection(key);
                if (entry == null) continue;
                String source = entry.getString("source", "");
                boolean caseSensitive = entry.getBoolean("case-sensitive", false);
                String def = entry.getString("default", "%value%");
                String normKey = key.toLowerCase(Locale.ROOT);

                Map<String, String> mapping = new LinkedHashMap<>();
                ConfigView mapSection = entry.getSection("map");
                if (mapSection != null) {
                    for (String mk : mapSection.keys()) {
                        String val = mapSection.getDirectString(mk, null);
                        if (val != null) {
                            mapping.put(caseSensitive ? mk : mk.toLowerCase(Locale.ROOT), val);
                        }
                    }
                }
                PlaceholderPipeline pipeline = PlaceholderPipeline.compile(
                        entry.getStringList("pipeline"),
                        platform != null ? platform.logger() : null,
                        "modules.lookup.entries." + normKey
                );
                parsed.put(normKey, new LookupEntry(source, caseSensitive, Collections.unmodifiableMap(mapping), def, pipeline));
            }
        }
        this.entries = Collections.unmodifiableMap(parsed);
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        LookupEntry entry = entries.get(key);
        if (entry == null) return null;

        String raw = PlaceholderInputUtil.resolveNestedInput(controllerProvider.get(), context, entry.source());
        if (raw == null) raw = "";
        String lookupKey = entry.caseSensitive() ? raw.trim() : raw.trim().toLowerCase(Locale.ROOT);
        String matched = entry.map().get(lookupKey);
        String out = (matched != null ? matched : entry.defaultValue()).replace("%value%", raw);

        if (!entry.pipeline().isEmpty()) {
            Messages messages = messagesProvider != null ? messagesProvider.get() : null;
            out = entry.pipeline().apply(out, context.locale(), messages);
        }
        return out;
    }
}
