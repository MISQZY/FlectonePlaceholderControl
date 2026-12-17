package org.misqzy.flectoneplaceholdercontrol.common.config.migration;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;
import org.yaml.snakeyaml.nodes.Tag;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Comment-preserving helpers over SnakeYAML's composed {@link MappingNode} tree.
 */
public final class YamlNodeOps {

    private YamlNodeOps() {}

    /** Standard comment-preserving serializer options that never force-wrap long MiniMessage lines. */
    public static DumperOptions defaultDumperOptions() {
        DumperOptions dumper = new DumperOptions();
        dumper.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        dumper.setProcessComments(true);
        dumper.setSplitLines(false);
        dumper.setWidth(Integer.MAX_VALUE);
        return dumper;
    }

    public static Optional<NodeTuple> find(MappingNode map, String key) {
        for (NodeTuple tuple : map.getValue()) {
            if (key.equals(scalarValue(tuple.getKeyNode()))) return Optional.of(tuple);
        }
        return Optional.empty();
    }

    public static Optional<NodeTuple> findIgnoreCase(MappingNode map, String key) {
        for (NodeTuple tuple : map.getValue()) {
            String v = scalarValue(tuple.getKeyNode());
            if (v != null && key.equalsIgnoreCase(v)) return Optional.of(tuple);
        }
        return Optional.empty();
    }

    public static boolean has(MappingNode map, String key) {
        return find(map, key).isPresent();
    }

    public static boolean hasIgnoreCase(MappingNode map, String key) {
        return findIgnoreCase(map, key).isPresent();
    }

    public static void remove(MappingNode map, String key) {
        List<NodeTuple> tuples = new ArrayList<>(map.getValue());
        tuples.removeIf(t -> key.equals(scalarValue(t.getKeyNode())));
        map.setValue(tuples);
    }

    public static boolean removeIgnoreCase(MappingNode map, String key) {
        List<NodeTuple> tuples = new ArrayList<>(map.getValue());
        boolean removed = tuples.removeIf(t -> {
            String v = scalarValue(t.getKeyNode());
            return v != null && key.equalsIgnoreCase(v);
        });
        if (removed) map.setValue(tuples);
        return removed;
    }

    public static MappingNode getMapping(MappingNode map, String key) {
        return find(map, key)
                .map(NodeTuple::getValueNode)
                .filter(MappingNode.class::isInstance)
                .map(MappingNode.class::cast)
                .orElse(null);
    }

    public static MappingNode getMappingIgnoreCase(MappingNode map, String key) {
        return findIgnoreCase(map, key)
                .map(NodeTuple::getValueNode)
                .filter(MappingNode.class::isInstance)
                .map(MappingNode.class::cast)
                .orElse(null);
    }

    /**
     * Returns child mapping {@code key}, creating an empty block mapping if absent
     * or replacing an existing non-mapping value (e.g. an empty YAML null scalar)
     * in place without creating duplicate keys.
     */
    public static MappingNode getOrCreateMapping(MappingNode parent, String key) {
        return getOrCreateMapping(parent, key, false);
    }

    public static MappingNode getOrCreateMappingIgnoreCase(MappingNode parent, String key) {
        return getOrCreateMapping(parent, key, true);
    }

    private static MappingNode getOrCreateMapping(MappingNode parent, String key, boolean ignoreCase) {
        MappingNode existing = ignoreCase ? getMappingIgnoreCase(parent, key) : getMapping(parent, key);
        if (existing != null) return existing;

        MappingNode created = new MappingNode(Tag.MAP, new ArrayList<>(), DumperOptions.FlowStyle.BLOCK);
        List<NodeTuple> tuples = new ArrayList<>(parent.getValue());
        for (int i = 0; i < tuples.size(); i++) {
            NodeTuple tuple = tuples.get(i);
            if (!matchesKey(scalarValue(tuple.getKeyNode()), key, ignoreCase)) continue;

            Node oldValue = tuple.getValueNode();
            created.setBlockComments(oldValue.getBlockComments());
            created.setInLineComments(oldValue.getInLineComments());
            created.setEndComments(oldValue.getEndComments());
            tuples.set(i, new NodeTuple(tuple.getKeyNode(), created));
            parent.setValue(tuples);
            return created;
        }

        tuples.add(new NodeTuple(scalar(Tag.STR, key, DumperOptions.ScalarStyle.PLAIN), created));
        parent.setValue(tuples);
        return created;
    }

    public static SequenceNode getSequence(MappingNode map, String key) {
        return find(map, key)
                .map(NodeTuple::getValueNode)
                .filter(SequenceNode.class::isInstance)
                .map(SequenceNode.class::cast)
                .orElse(null);
    }

    public static SequenceNode getOrCreateSequenceIgnoreCase(MappingNode parent, String key) {
        Optional<NodeTuple> existing = findIgnoreCase(parent, key);
        if (existing.isPresent() && existing.get().getValueNode() instanceof SequenceNode seq) {
            return seq;
        }
        SequenceNode created = new SequenceNode(Tag.SEQ, new ArrayList<>(), DumperOptions.FlowStyle.BLOCK);
        List<NodeTuple> tuples = new ArrayList<>(parent.getValue());
        if (existing.isPresent()) {
            for (int i = 0; i < tuples.size(); i++) {
                if (tuples.get(i) == existing.get()) {
                    tuples.set(i, new NodeTuple(existing.get().getKeyNode(), created));
                    parent.setValue(tuples);
                    return created;
                }
            }
        }
        tuples.add(new NodeTuple(scalar(Tag.STR, key, DumperOptions.ScalarStyle.PLAIN), created));
        parent.setValue(tuples);
        return created;
    }

    public static boolean addSequenceStringIgnoreCase(SequenceNode seq, String value) {
        List<Node> items = seq.getValue();
        for (Node item : items) {
            String v = scalarValue(item);
            if (v != null && v.equalsIgnoreCase(value)) return false;
        }
        items.add(scalar(Tag.STR, value, chooseStyle(Tag.STR, value)));
        return true;
    }

    public static boolean removeSequenceStringIgnoreCase(SequenceNode seq, String value) {
        return seq.getValue().removeIf(n -> {
            String v = scalarValue(n);
            return v != null && v.equalsIgnoreCase(value);
        });
    }

    public static String getScalarString(MappingNode map, String key) {
        return find(map, key)
                .map(NodeTuple::getValueNode)
                .filter(ScalarNode.class::isInstance)
                .map(n -> ((ScalarNode) n).getValue())
                .orElse(null);
    }

    public static void putScalarString(MappingNode map, String key, String value) {
        setOrAppend(map, key, Tag.STR, value, false);
    }

    public static void putScalarStringIgnoreCase(MappingNode map, String key, String value) {
        setOrAppend(map, key, Tag.STR, value, true);
    }

    public static void putScalarBoolean(MappingNode map, String key, boolean value) {
        setOrAppend(map, key, Tag.BOOL, String.valueOf(value), false);
    }

    public static void putScalarBooleanIgnoreCase(MappingNode map, String key, boolean value) {
        setOrAppend(map, key, Tag.BOOL, String.valueOf(value), true);
    }

    public static void putScalarLongIgnoreCase(MappingNode map, String key, long value) {
        setOrAppend(map, key, Tag.INT, String.valueOf(value), true);
    }

    public static void putScalarBooleanIfAbsent(MappingNode map, String key, boolean value) {
        if (!has(map, key)) putScalarBoolean(map, key, value);
    }

    public static void putScalarBooleanIfAbsentIgnoreCase(MappingNode map, String key, boolean value) {
        if (!hasIgnoreCase(map, key)) putScalarBooleanIgnoreCase(map, key, value);
    }

    private static void setOrAppend(MappingNode map, String key, Tag tag, String rawValue, boolean ignoreCase) {
        List<NodeTuple> tuples = new ArrayList<>(map.getValue());
        for (int i = 0; i < tuples.size(); i++) {
            NodeTuple existing = tuples.get(i);
            if (!matchesKey(scalarValue(existing.getKeyNode()), key, ignoreCase)) continue;

            Node oldValue = existing.getValueNode();
            DumperOptions.ScalarStyle style = oldValue instanceof ScalarNode oldScalar
                    ? oldScalar.getScalarStyle()
                    : chooseStyle(tag, rawValue);
            if (Tag.BOOL.equals(tag) || Tag.INT.equals(tag)) {
                style = DumperOptions.ScalarStyle.PLAIN;
            }
            ScalarNode newValue = scalar(tag, rawValue, style);
            newValue.setBlockComments(oldValue.getBlockComments());
            newValue.setInLineComments(oldValue.getInLineComments());
            newValue.setEndComments(oldValue.getEndComments());
            tuples.set(i, new NodeTuple(existing.getKeyNode(), newValue));
            map.setValue(tuples);
            return;
        }

        tuples.add(new NodeTuple(
                scalar(Tag.STR, key, DumperOptions.ScalarStyle.PLAIN),
                scalar(tag, rawValue, chooseStyle(tag, rawValue))
        ));
        map.setValue(tuples);
    }

    private static DumperOptions.ScalarStyle chooseStyle(Tag tag, String value) {
        if (!Tag.STR.equals(tag)) return DumperOptions.ScalarStyle.PLAIN;
        if (value == null || value.isEmpty()) return DumperOptions.ScalarStyle.SINGLE_QUOTED;
        if (needsQuoting(value)) return DumperOptions.ScalarStyle.SINGLE_QUOTED;
        return DumperOptions.ScalarStyle.PLAIN;
    }

    private static boolean needsQuoting(String s) {
        if (s.charAt(0) == ' ' || s.charAt(s.length() - 1) == ' ') return true;
        String lower = s.toLowerCase(java.util.Locale.ROOT);
        if ("true".equals(lower) || "false".equals(lower) || "null".equals(lower) || "~".equals(lower)
                || "yes".equals(lower) || "no".equals(lower) || "on".equals(lower) || "off".equals(lower)) {
            return true;
        }
        // Pure numeric/float-like strings (e.g. "1.0") would otherwise get !!str in PLAIN style.
        boolean numericLike = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ':' || c == '#' || c == '\n' || c == '\r' || c == '\'' || c == '"'
                    || c == '{' || c == '}' || c == '[' || c == ']' || c == '&' || c == '*'
                    || c == '!' || c == '|' || c == '>' || c == '%' || c == '@' || c == '`') {
                return true;
            }
            if (!((c >= '0' && c <= '9') || c == '.' || c == '-' || c == '+')) {
                numericLike = false;
            }
        }
        return numericLike;
    }

    private static boolean matchesKey(String candidate, String key, boolean ignoreCase) {
        if (candidate == null) return false;
        return ignoreCase ? key.equalsIgnoreCase(candidate) : key.equals(candidate);
    }

    private static ScalarNode scalar(Tag tag, String value, DumperOptions.ScalarStyle style) {
        return new ScalarNode(tag, value, null, null, style);
    }

    private static String scalarValue(Node node) {
        return node instanceof ScalarNode scalar ? scalar.getValue() : null;
    }
}
