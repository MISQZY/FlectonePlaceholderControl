package org.misqzy.flectoneplaceholdercontrol.api.extension;

/** Load outcome for a JAR extension discovered in {@code extensions/}. */
public enum ExtensionStatus {
    LOADED,
    DISABLED,
    MISSING_DEPENDENCY,
    DISABLED_BY_INTEGRATION,
    DUPLICATE_ID,
    FAILED
}
