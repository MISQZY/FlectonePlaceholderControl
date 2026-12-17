package org.misqzy.flectoneplaceholdercontrol.common.module;

/** Operational state of a {@link PlaceholderModule} managed by {@link PlaceholderModuleController}. */
public enum ModuleStatus {
    ENABLED,
    DISABLED_BY_MASTER,
    DISABLED_BY_CONFIG,
    DISABLED_BY_INTEGRATION,
    FAILED
}
