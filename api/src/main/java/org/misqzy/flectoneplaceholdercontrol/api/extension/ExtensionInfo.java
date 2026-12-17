package org.misqzy.flectoneplaceholdercontrol.api.extension;

import java.util.List;

/**
 * Immutable diagnostic descriptor for a discovered extension JAR.
 */
public record ExtensionInfo(
        String id,
        String name,
        String version,
        String author,
        String jarFileName,
        ExtensionStatus status,
        List<String> moduleIds,
        String detail
) {
    public ExtensionInfo {
        moduleIds = moduleIds == null ? List.of() : List.copyOf(moduleIds);
        detail = detail == null ? "" : detail;
    }
}
