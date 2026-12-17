package org.misqzy.flectoneplaceholdercontrol.common.integration;

/** Lifecycle state of an external integration managed by {@link IntegrationRegistry}. */
public enum IntegrationStatus {
    ACTIVE,
    DISABLED_BY_MASTER,
    DISABLED_BY_CONFIG,
    PLUGIN_MISSING,
    UNAVAILABLE
}
