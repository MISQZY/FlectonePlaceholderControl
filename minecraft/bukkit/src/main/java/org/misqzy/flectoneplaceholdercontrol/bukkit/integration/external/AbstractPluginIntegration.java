package org.misqzy.flectoneplaceholdercontrol.bukkit.integration.external;

import org.bukkit.Bukkit;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.integration.ExternalIntegration;

/**
 * Base class for optional third-party plugin integrations controlled via
 * {@code integrations.yml}. Subclasses override {@link #onHook(ConfigView)}
 * and {@link #onUnhook()} to bind plugin-specific APIs while keeping third-party
 * types isolated behind {@link LinkageError} guards.
 */
public abstract class AbstractPluginIntegration implements ExternalIntegration {

    private volatile boolean hooked;

    @Override
    public final boolean hook(ConfigView config) {
        if (!Bukkit.getPluginManager().isPluginEnabled(pluginName())) {
            this.hooked = false;
            return false;
        }
        boolean success = onHook(config);
        this.hooked = success;
        return success;
    }

    @Override
    public final void unhook() {
        if (!hooked) return;
        try {
            onUnhook();
        } finally {
            this.hooked = false;
        }
    }

    @Override
    public final boolean isHooked() {
        return hooked;
    }

    protected boolean onHook(ConfigView config) {
        return true;
    }

    protected void onUnhook() {
    }
}
