package org.misqzy.flectoneplaceholdercontrol.common.config;

import java.util.List;
import java.util.Set;

/**
 * Read-only view over a nested YAML-like structure, independent of any
 * platform configuration API.
 */
public interface ConfigView {

    ConfigView EMPTY = new ConfigView() {
        @Override public String getString(String path, String def) { return def; }
        @Override public int getInt(String path, int def) { return def; }
        @Override public long getLong(String path, long def) { return def; }
        @Override public double getDouble(String path, double def) { return def; }
        @Override public boolean getBoolean(String path, boolean def) { return def; }
        @Override public List<String> getStringList(String path) { return List.of(); }
        @Override public List<ConfigView> getSectionList(String path) { return List.of(); }
        @Override public ConfigView getSection(String path) { return null; }
        @Override public Set<String> keys() { return Set.of(); }
    };

    String getString(String path, String def);

    int getInt(String path, int def);

    long getLong(String path, long def);

    double getDouble(String path, double def);

    boolean getBoolean(String path, boolean def);

    List<String> getStringList(String path);

    /** List of nested map entries at {@code path}, or an empty list if absent. */
    List<ConfigView> getSectionList(String path);

    /** Sub-section at {@code path}, or {@code null} if absent/not a map. */
    ConfigView getSection(String path);

    /** Direct child keys of this section (non-recursive). */
    Set<String> keys();

    /**
     * Direct child scalar string lookup without splitting {@code key} on {@code '.'}.
     * Use when iterating {@link #keys()} on user-defined maps where keys may contain dots.
     */
    default String getDirectString(String key, String def) {
        return getString(key, def);
    }

    /**
     * Direct child sub-section lookup without splitting {@code key} on {@code '.'}.
     * Use when iterating {@link #keys()} on user-defined maps where keys may contain dots.
     */
    default ConfigView getDirectSection(String key) {
        return getSection(key);
    }
}
