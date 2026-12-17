package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.integration.VaultBridge;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;

import java.util.Locale;
import java.util.Set;

/**
 * Vault-backed placeholders ({@code vault_balance}, {@code vault_balance_formatted},
 * {@code vault_prefix}, {@code vault_suffix}, {@code vault_group}). Automatically
 * gated on {@code integrations.vault.enabled} in {@code integrations.yml}.
 */
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public final class VaultPlaceholderModule implements PlaceholderModule {

    private static final Set<String> KEYS = Set.of(
            "vault_balance",
            "vault_balance_formatted",
            "vault_prefix",
            "vault_suffix",
            "vault_group"
    );

    private final VaultBridge bridge;
    private volatile String balanceFormat = "%.2f";

    @Override
    public String id() {
        return "vault";
    }

    @Override
    public String descriptionKey() {
        return "module.description.vault";
    }

    @Override
    public Set<String> requiredIntegrations() {
        return Set.of("vault");
    }

    @Override
    public Set<String> exactKeys() {
        return KEYS;
    }

    @Override
    public CacheScope cacheScope(String key, boolean relational) {
        return CacheScope.PER_PLAYER;
    }

    @Override
    public void configure(ConfigView cfg) {
        String fmt = cfg.getString("balance-format", "%.2f");
        try {
            String.format(Locale.US, fmt, 0.0);
            this.balanceFormat = fmt;
        } catch (IllegalArgumentException e) {
            this.balanceFormat = "%.2f";
        }
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        if (!bridge.isAvailable() || context.playerUuid() == null) return null;
        return switch (key) {
            case "vault_balance" -> {
                if (!bridge.hasEconomy()) yield null;
                double bal = bridge.balance(context.playerUuid());
                if (!Double.isFinite(bal) || Math.abs(bal) < 0.005) bal = 0.0;
                yield String.format(Locale.US, balanceFormat, bal);
            }
            case "vault_balance_formatted" -> bridge.hasEconomy() ? nullToEmpty(bridge.formattedBalance(context.playerUuid())) : null;
            case "vault_prefix" -> bridge.hasChat() ? nullToEmpty(bridge.prefix(context.playerUuid())) : null;
            case "vault_suffix" -> bridge.hasChat() ? nullToEmpty(bridge.suffix(context.playerUuid())) : null;
            case "vault_group" -> bridge.hasPermission() ? nullToEmpty(bridge.primaryGroup(context.playerUuid())) : null;
            default -> null;
        };
    }

    private static String nullToEmpty(String value) {
        return value != null ? value : "";
    }
}
