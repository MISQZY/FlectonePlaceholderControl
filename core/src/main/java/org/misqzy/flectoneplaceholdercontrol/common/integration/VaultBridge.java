package org.misqzy.flectoneplaceholdercontrol.common.integration;

import java.util.UUID;

/** Platform-agnostic read bridge for the optional Vault integration (Economy + Chat + Permissions). */
public interface VaultBridge {

    VaultBridge NO_OP = new VaultBridge() {
        @Override public boolean isAvailable() { return false; }
        @Override public double balance(UUID uuid) { return 0.0; }
        @Override public String formattedBalance(UUID uuid) { return "0"; }
        @Override public String prefix(UUID uuid) { return ""; }
        @Override public String suffix(UUID uuid) { return ""; }
        @Override public String primaryGroup(UUID uuid) { return ""; }
    };

    boolean isAvailable();

    default boolean hasEconomy() {
        return isAvailable();
    }

    default boolean hasChat() {
        return isAvailable();
    }

    default boolean hasPermission() {
        return isAvailable();
    }

    double balance(UUID uuid);

    String formattedBalance(UUID uuid);

    String prefix(UUID uuid);

    String suffix(UUID uuid);

    String primaryGroup(UUID uuid);
}
