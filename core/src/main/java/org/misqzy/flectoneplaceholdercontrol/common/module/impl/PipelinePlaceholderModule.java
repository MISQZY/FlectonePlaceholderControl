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
 * Declarative value transformation pipelines configured under
 * {@code modules.pipeline.entries} in {@code placeholders.yml}.
 *
 * <p>Resolves {@code source} (expanding nested placeholders) and passes the
 * result sequentially through {@code steps: [...]} such as {@code strip},
 * {@code replace}, {@code regex-replace}, {@code compact}, {@code trim},
 * {@code fallback}, {@code wrap}, {@code pad-left}, {@code split}.</p>
 */
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public final class PipelinePlaceholderModule implements PlaceholderModule {

    private record Entry(String source, PlaceholderPipeline pipeline, boolean relational) {}

    private final Provider<PlaceholderModuleController> controllerProvider;
    private final Provider<Messages> messagesProvider;
    private final Platform platform;

    private volatile Map<String, Entry> standardEntries = Map.of();
    private volatile Map<String, Entry> relationalEntries = Map.of();

    @Override public String id() { return "pipeline"; }
    @Override public String descriptionKey() { return "module.description.pipeline"; }
    @Override public Set<String> exactKeys() { return standardEntries.keySet(); }
    @Override public Set<String> relationalKeys() { return relationalEntries.keySet(); }

    @Override
    public void configure(ConfigView config) {
        Map<String, Entry> std = new LinkedHashMap<>();
        Map<String, Entry> rel = new LinkedHashMap<>();
        ConfigView section = config.getSection("entries");
        if (section != null) {
            for (String key : section.keys()) {
                ConfigView entry = section.getDirectSection(key);
                if (entry == null) continue;
                String source = entry.getString("source", "");
                boolean relational = entry.getBoolean("relational", false);
                String normKey = key.toLowerCase(Locale.ROOT);
                PlaceholderPipeline pipeline = PlaceholderPipeline.compile(
                        entry.getStringList("steps"),
                        platform != null ? platform.logger() : null,
                        "modules.pipeline.entries." + normKey
                );
                Entry parsed = new Entry(source, pipeline, relational);
                if (relational) rel.put(normKey, parsed);
                else std.put(normKey, parsed);
            }
        }
        this.standardEntries = Collections.unmodifiableMap(std);
        this.relationalEntries = Collections.unmodifiableMap(rel);
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        Entry entry = standardEntries.get(key);
        return entry != null ? evaluate(entry, context) : null;
    }

    @Override
    public String resolveRelational(String key, PlaceholderContext context) {
        Entry entry = relationalEntries.get(key);
        return entry != null ? evaluate(entry, context) : null;
    }

    private String evaluate(Entry entry, PlaceholderContext context) {
        String raw = PlaceholderInputUtil.resolveNestedInput(controllerProvider.get(), context, entry.source());
        if (raw == null) raw = "";
        Messages messages = messagesProvider != null ? messagesProvider.get() : null;
        return entry.pipeline().apply(raw, context.locale(), messages);
    }
}
