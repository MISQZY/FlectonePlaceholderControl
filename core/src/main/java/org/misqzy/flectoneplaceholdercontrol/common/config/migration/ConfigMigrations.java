package org.misqzy.flectoneplaceholdercontrol.common.config.migration;

import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.Tag;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Registry and runner for {@link ConfigMigrationStep}s plus comment-preserving
 * additive key merges, modeled on FlectonePulse's {@code FileMigrator} and
 * FlectoneGrowth's SnakeYAML {@code Node}-tree migrator.
 */
public final class ConfigMigrations {

    private static final List<ConfigMigrationStep> STEPS = List.of();

    private ConfigMigrations() {}

    /**
     * Applies any registered migration steps and optional additive key merge.
     *
     * @return {@code true} if at least one step ran or at least one missing key/section was merged
     */
    public static boolean apply(String resourceName, MappingNode disk, MappingNode bundled,
                                String fromVersion, String toVersion, boolean mergeMissingKeys) {
        return apply(resourceName, disk, bundled, fromVersion, toVersion, mergeMissingKeys, Set.of(), STEPS);
    }

    /**
     * Applies any registered migration steps and optional additive key merge, skipping recursive
     * descent into existing user-owned mapping sections named in {@code skipDescendKeys}
     * (so e.g. user-managed {@code entries}, {@code bars}, or {@code countdowns} are never polluted
     * with bundled example items while new module options are still added).
     */
    public static boolean apply(String resourceName, MappingNode disk, MappingNode bundled,
                                String fromVersion, String toVersion, boolean mergeMissingKeys,
                                Set<String> skipDescendKeys) {
        return apply(resourceName, disk, bundled, fromVersion, toVersion, mergeMissingKeys,
                skipDescendKeys != null ? skipDescendKeys : Set.of(), STEPS);
    }

    static boolean apply(String resourceName, MappingNode disk, MappingNode bundled,
                         String fromVersion, String toVersion, boolean mergeMissingKeys,
                         List<ConfigMigrationStep> steps) {
        return apply(resourceName, disk, bundled, fromVersion, toVersion, mergeMissingKeys, Set.of(), steps);
    }

    static boolean apply(String resourceName, MappingNode disk, MappingNode bundled,
                         String fromVersion, String toVersion, boolean mergeMissingKeys,
                         Set<String> skipDescendKeys, List<ConfigMigrationStep> steps) {
        boolean modified = false;
        for (ConfigMigrationStep step : steps) {
            if (!step.resourceName().equals(resourceName)) continue;
            if (VersionComparator.compare(step.targetVersion(), fromVersion) <= 0) continue;
            if (VersionComparator.compare(step.targetVersion(), toVersion) > 0) continue;
            step.apply(disk);
            modified = true;
        }

        if (mergeMissingKeys && mergeMissing(disk, bundled, skipDescendKeys)) {
            modified = true;
        }
        return modified;
    }

    private static boolean mergeMissing(MappingNode target, MappingNode source, Set<String> skipDescendKeys) {
        boolean changed = false;
        List<NodeTuple> merged = new ArrayList<>(target.getValue());
        List<NodeTuple> additions = new ArrayList<>();

        for (NodeTuple sourceTuple : source.getValue()) {
            String key = sourceTuple.getKeyNode() instanceof ScalarNode scalar ? scalar.getValue() : null;
            if (key == null) continue;

            int existingIndex = findTupleIndex(merged, key);
            if (existingIndex < 0) {
                additions.add(sourceTuple);
                changed = true;
            } else {
                if (skipDescendKeys.contains(key)) {
                    continue;
                }
                NodeTuple existing = merged.get(existingIndex);
                Node existingVal = existing.getValueNode();
                Node sourceVal = sourceTuple.getValueNode();
                if (existingVal instanceof MappingNode targetChild && sourceVal instanceof MappingNode sourceChild) {
                    if (mergeMissing(targetChild, sourceChild, skipDescendKeys)) {
                        changed = true;
                    }
                } else if (sourceVal instanceof MappingNode && existingVal instanceof ScalarNode scalarVal
                        && (Tag.NULL.equals(scalarVal.getTag()) || scalarVal.getValue() == null || scalarVal.getValue().isEmpty())) {
                    // Replace an empty/null parent section on disk with the bundled section, preserving comments.
                    sourceVal.setBlockComments(existingVal.getBlockComments());
                    sourceVal.setInLineComments(existingVal.getInLineComments());
                    sourceVal.setEndComments(existingVal.getEndComments());
                    merged.set(existingIndex, new NodeTuple(existing.getKeyNode(), sourceVal));
                    changed = true;
                }
            }
        }

        if (!additions.isEmpty() || changed) {
            merged.addAll(additions);
            target.setValue(merged);
        }
        return changed;
    }

    private static int findTupleIndex(List<NodeTuple> tuples, String key) {
        for (int i = 0; i < tuples.size(); i++) {
            Node keyNode = tuples.get(i).getKeyNode();
            if (keyNode instanceof ScalarNode scalar && key.equals(scalar.getValue())) {
                return i;
            }
        }
        return -1;
    }
}
