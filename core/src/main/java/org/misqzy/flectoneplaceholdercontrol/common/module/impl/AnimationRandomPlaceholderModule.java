package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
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
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Frame-based text animations and random value placeholders:
 * <ul>
 *   <li>{@code animate_<name>} — cycles configured frames at {@code interval-ms}</li>
 *   <li>{@code random_<min>_<max>} — inclusive random integer</li>
 *   <li>{@code random_list_<name>} — random item from a configured list</li>
 * </ul>
 */
@Singleton
public final class AnimationRandomPlaceholderModule implements PlaceholderModule {

    private static final String ANIMATE_PREFIX = "animate_";
    private static final String RANDOM_LIST_PREFIX = "random_list_";
    private static final String RANDOM_PREFIX = "random_";

    private record AnimationDef(long intervalMillis, List<String> frames) {}
    private record Config(Map<String, AnimationDef> animations, Map<String, List<String>> randomLists) {}

    private final Provider<PlaceholderModuleController> controllerProvider;
    private volatile Config config = new Config(Map.of(), Map.of());

    public AnimationRandomPlaceholderModule() {
        this(null);
    }

    @Inject
    public AnimationRandomPlaceholderModule(Provider<PlaceholderModuleController> controllerProvider) {
        this.controllerProvider = controllerProvider;
    }

    @Override public String id() { return "animation"; }
    @Override public String descriptionKey() { return "module.description.animation"; }
    @Override public Set<String> keyPrefixes() { return Set.of(ANIMATE_PREFIX, RANDOM_LIST_PREFIX, RANDOM_PREFIX); }

    @Override
    public CacheScope cacheScope(String key, boolean relational) {
        if (key != null && key.startsWith(ANIMATE_PREFIX)) return CacheScope.GLOBAL;
        return CacheScope.PER_PLAYER;
    }

    @Override
    public Set<String> documentedPlaceholders() {
        Config cfg = this.config;
        Set<String> out = new LinkedHashSet<>();
        out.add("random_<min>_<max>");
        for (String name : cfg.animations().keySet()) out.add(ANIMATE_PREFIX + name);
        for (String name : cfg.randomLists().keySet()) out.add(RANDOM_LIST_PREFIX + name);
        return Set.copyOf(out);
    }

    @Override
    public boolean handles(String key, boolean relational) {
        if (relational || key == null) return false;
        Config cfg = this.config;
        if (key.startsWith(ANIMATE_PREFIX)) {
            return cfg.animations().containsKey(key.substring(ANIMATE_PREFIX.length()));
        }
        if (key.startsWith(RANDOM_LIST_PREFIX)) {
            return cfg.randomLists().containsKey(key.substring(RANDOM_LIST_PREFIX.length()));
        }
        if (key.startsWith(RANDOM_PREFIX)) {
            String rest = key.substring(RANDOM_PREFIX.length());
            List<String> parts = PlaceholderInputUtil.splitAtDepthZero(rest, '_', 2);
            if (parts.size() < 2) return false;
            if (PlaceholderInputUtil.containsPlaceholderToken(parts.get(0))
                    || PlaceholderInputUtil.containsPlaceholderToken(parts.get(1))) {
                return true;
            }
            try {
                Integer.parseInt(parts.get(0));
                Integer.parseInt(parts.get(1));
                return true;
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return false;
    }

    @Override
    public void configure(ConfigView cfg) {
        Map<String, AnimationDef> parsedAnims = new LinkedHashMap<>();
        ConfigView animSection = cfg.getSection("animations");
        if (animSection != null) {
            for (String name : animSection.keys()) {
                ConfigView entry = animSection.getDirectSection(name);
                if (entry == null) continue;
                List<String> frames = entry.getStringList("frames");
                if (frames.isEmpty()) continue;
                long interval = Math.max(50L, entry.getLong("interval-ms", 1000L));
                parsedAnims.put(name.toLowerCase(Locale.ROOT), new AnimationDef(interval, List.copyOf(frames)));
            }
        }

        Map<String, List<String>> parsedLists = new LinkedHashMap<>();
        ConfigView listsSection = cfg.getSection("random-lists");
        if (listsSection != null) {
            for (String name : listsSection.keys()) {
                List<String> items = listsSection.getStringList(name);
                if (!items.isEmpty()) {
                    parsedLists.put(name.toLowerCase(Locale.ROOT), List.copyOf(items));
                }
            }
        }
        this.config = new Config(Collections.unmodifiableMap(parsedAnims), Collections.unmodifiableMap(parsedLists));
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        Config cfg = this.config;
        if (key.startsWith(ANIMATE_PREFIX)) {
            AnimationDef anim = cfg.animations().get(key.substring(ANIMATE_PREFIX.length()));
            if (anim == null || anim.frames().isEmpty()) return null;
            int idx = (int) Math.floorMod(System.currentTimeMillis() / anim.intervalMillis(), anim.frames().size());
            return anim.frames().get(idx);
        }
        if (key.startsWith(RANDOM_LIST_PREFIX)) {
            List<String> list = cfg.randomLists().get(key.substring(RANDOM_LIST_PREFIX.length()));
            if (list == null || list.isEmpty()) return null;
            return list.get(ThreadLocalRandom.current().nextInt(list.size()));
        }
        if (key.startsWith(RANDOM_PREFIX)) {
            String source = (context.rawParams() != null && context.rawParams().equalsIgnoreCase(key)) ? context.rawParams() : key;
            String rest = source.substring(RANDOM_PREFIX.length());
            List<String> parts = PlaceholderInputUtil.splitAtDepthZero(rest, '_', 2);
            if (parts.size() < 2) return null;
            PlaceholderModuleController ctrl = controllerProvider != null ? controllerProvider.get() : null;
            String rawMin = PlaceholderInputUtil.resolveNestedInput(ctrl, context, parts.get(0));
            String rawMax = PlaceholderInputUtil.resolveNestedInput(ctrl, context, parts.get(1));
            try {
                int min = Integer.parseInt(rawMin.trim());
                int max = Integer.parseInt(rawMax.trim());
                if (min > max) {
                    int tmp = min;
                    min = max;
                    max = tmp;
                }
                return String.valueOf(ThreadLocalRandom.current().nextLong(min, (long) max + 1L));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
}
