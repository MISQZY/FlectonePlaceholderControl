package org.misqzy.flectoneplaceholdercontrol.common.module;

/**
 * Shared configurable boolean labels ({@code boolean-labels.true} /
 * {@code boolean-labels.false} in {@code placeholders.yml}) used consistently
 * across all built-in boolean placeholders, with optional per-module overrides.
 */
public final class BooleanLabels {

    private static volatile String defaultTrue = "true";
    private static volatile String defaultFalse = "false";

    private BooleanLabels() {}

    public static void setDefaults(String trueLabel, String falseLabel) {
        defaultTrue = (trueLabel != null && !trueLabel.isEmpty()) ? trueLabel : "true";
        defaultFalse = (falseLabel != null && !falseLabel.isEmpty()) ? falseLabel : "false";
    }

    public static String format(boolean value) {
        return value ? defaultTrue : defaultFalse;
    }

    public static String format(boolean value, String trueOverride, String falseOverride) {
        if (value) {
            return (trueOverride != null && !trueOverride.isEmpty()) ? trueOverride : defaultTrue;
        }
        return (falseOverride != null && !falseOverride.isEmpty()) ? falseOverride : defaultFalse;
    }
}
