package org.misqzy.flectoneplaceholdercontrol.common.config;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@link ConfigView} backed by a plain {@code Map<?, ?>} produced by SnakeYAML.
 */
public final class YamlConfigView implements ConfigView {

    private final Map<?, ?> root;

    public YamlConfigView(Map<?, ?> root) {
        this.root = root != null ? root : Map.of();
    }

    private static Object lookupKey(Map<?, ?> map, String key) {
        if (map.containsKey(key)) return map.get(key);
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            Object k = entry.getKey();
            if (k != null && !(k instanceof String) && key.equals(String.valueOf(k))) {
                return entry.getValue();
            }
        }
        return null;
    }

    private Object resolve(String path) {
        if (path == null || path.isEmpty()) return null;
        Object direct = lookupKey(root, path);
        if (direct != null) return direct;
        if (path.indexOf('.') < 0) return null;

        Object current = root;
        int start = 0;
        int len = path.length();
        while (true) {
            if (!(current instanceof Map<?, ?> map)) return null;
            int dot = path.indexOf('.', start);
            int end = dot < 0 ? len : dot;
            current = lookupKey(map, path.substring(start, end));
            if (dot < 0) return current;
            start = dot + 1;
        }
    }

    private static String toScalarString(Object v, String def) {
        if (v == null || v instanceof Map<?, ?> || v instanceof List<?>) return def;
        return String.valueOf(v);
    }

    @Override
    public String getString(String path, String def) {
        return toScalarString(resolve(path), def);
    }

    @Override
    public String getDirectString(String key, String def) {
        if (key == null || key.isEmpty()) return def;
        return toScalarString(lookupKey(root, key), def);
    }

    @Override
    public int getInt(String path, int def) {
        Object v = resolve(path);
        if (v instanceof Number n) return n.intValue();
        if (v instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
                return def;
            }
        }
        return def;
    }

    @Override
    public long getLong(String path, long def) {
        Object v = resolve(path);
        if (v instanceof Number n) return n.longValue();
        if (v instanceof String s) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                return def;
            }
        }
        return def;
    }

    @Override
    public double getDouble(String path, double def) {
        Object v = resolve(path);
        if (v instanceof Number n) return n.doubleValue();
        if (v instanceof String s) {
            try {
                double parsed = Double.parseDouble(s.trim());
                return Double.isFinite(parsed) ? parsed : def;
            } catch (NumberFormatException ignored) {
                return def;
            }
        }
        return def;
    }

    @Override
    public boolean getBoolean(String path, boolean def) {
        Object v = resolve(path);
        if (v instanceof Boolean b) return b;
        if (v instanceof String s) {
            String trimmed = s.trim();
            if ("true".equalsIgnoreCase(trimmed)) return true;
            if ("false".equalsIgnoreCase(trimmed)) return false;
        }
        return def;
    }

    @Override
    public List<String> getStringList(String path) {
        Object v = resolve(path);
        if (!(v instanceof List<?> list)) return List.of();
        List<String> out = new ArrayList<>(list.size());
        for (Object o : list) {
            if (o != null && !(o instanceof Map<?, ?>) && !(o instanceof List<?>)) {
                out.add(String.valueOf(o));
            }
        }
        return out;
    }

    @Override
    public List<ConfigView> getSectionList(String path) {
        Object v = resolve(path);
        if (!(v instanceof List<?> list)) return List.of();
        List<ConfigView> out = new ArrayList<>(list.size());
        for (Object o : list) {
            if (o instanceof Map<?, ?> map) {
                out.add(new YamlConfigView(map));
            }
        }
        return out;
    }

    @Override
    public ConfigView getSection(String path) {
        Object v = resolve(path);
        return v instanceof Map<?, ?> map ? new YamlConfigView(map) : null;
    }

    @Override
    public ConfigView getDirectSection(String key) {
        if (key == null || key.isEmpty()) return null;
        Object v = lookupKey(root, key);
        return v instanceof Map<?, ?> map ? new YamlConfigView(map) : null;
    }

    @Override
    public Set<String> keys() {
        Set<String> out = new LinkedHashSet<>();
        for (Object k : root.keySet()) {
            if (k != null) out.add(String.valueOf(k));
        }
        return out;
    }
}
