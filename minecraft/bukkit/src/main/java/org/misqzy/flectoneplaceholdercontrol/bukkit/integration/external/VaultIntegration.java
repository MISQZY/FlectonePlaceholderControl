package org.misqzy.flectoneplaceholdercontrol.bukkit.integration.external;

import com.google.inject.Singleton;
import net.milkbowl.vault.chat.Chat;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.permission.Permission;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.integration.VaultBridge;

import java.util.List;
import java.util.UUID;

/**
 * Real Vault integration (Economy, Chat, Permission) controlled via
 * {@code integrations.yml} ({@code integrations.vault.enabled}), supporting
 * both online and offline player lookups.
 */
@Singleton
public final class VaultIntegration extends AbstractPluginIntegration implements VaultBridge {

    private volatile Object economyRef;
    private volatile Object chatRef;
    private volatile Object permissionRef;

    @Override
    public String id() {
        return "vault";
    }

    @Override
    public String pluginName() {
        return "Vault";
    }

    @Override
    protected boolean onHook(ConfigView config) {
        try {
            this.economyRef = Live.getService(Economy.class);
            this.chatRef = Live.getService(Chat.class);
            this.permissionRef = Live.getService(Permission.class);
            return economyRef != null || chatRef != null || permissionRef != null;
        } catch (RuntimeException | LinkageError e) {
            onUnhook();
            return false;
        }
    }

    @Override
    protected void onUnhook() {
        this.economyRef = null;
        this.chatRef = null;
        this.permissionRef = null;
    }

    private static String defaultWorldName() {
        List<World> worlds = Bukkit.getWorlds();
        return worlds.isEmpty() ? null : worlds.getFirst().getName();
    }

    @Override
    public boolean isAvailable() {
        return isHooked() && (economyRef != null || chatRef != null || permissionRef != null);
    }

    @Override
    public boolean hasEconomy() {
        return isHooked() && economyRef != null;
    }

    @Override
    public boolean hasChat() {
        return isHooked() && chatRef != null;
    }

    @Override
    public boolean hasPermission() {
        return isHooked() && permissionRef != null;
    }

    @Override
    public double balance(UUID uuid) {
        Object econ = economyRef;
        if (!isHooked() || econ == null || uuid == null) return 0.0;
        try {
            return Live.balance(econ, uuid);
        } catch (RuntimeException | LinkageError e) {
            return 0.0;
        }
    }

    @Override
    public String formattedBalance(UUID uuid) {
        Object econ = economyRef;
        if (!isHooked() || econ == null || uuid == null) return "0";
        try {
            return Live.formattedBalance(econ, uuid);
        } catch (RuntimeException | LinkageError e) {
            return "0";
        }
    }

    @Override
    public String prefix(UUID uuid) {
        Object chat = chatRef;
        if (!isHooked() || chat == null || uuid == null) return "";
        try {
            return Live.prefix(chat, uuid, defaultWorldName());
        } catch (RuntimeException | LinkageError e) {
            return "";
        }
    }

    @Override
    public String suffix(UUID uuid) {
        Object chat = chatRef;
        if (!isHooked() || chat == null || uuid == null) return "";
        try {
            return Live.suffix(chat, uuid, defaultWorldName());
        } catch (RuntimeException | LinkageError e) {
            return "";
        }
    }

    @Override
    public String primaryGroup(UUID uuid) {
        Object perm = permissionRef;
        if (!isHooked() || perm == null || uuid == null) return "";
        try {
            return Live.primaryGroup(perm, uuid, defaultWorldName());
        } catch (RuntimeException | LinkageError e) {
            return "";
        }
    }

    private static final class Live {
        private Live() {}

        static <T> T getService(Class<T> serviceType) {
            RegisteredServiceProvider<T> rsp = Bukkit.getServicesManager().getRegistration(serviceType);
            return rsp != null ? rsp.getProvider() : null;
        }

        static double balance(Object rawEcon, UUID uuid) {
            Economy econ = (Economy) rawEcon;
            OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
            if (!econ.hasAccount(player)) return 0.0;
            return econ.getBalance(player);
        }

        static String formattedBalance(Object rawEcon, UUID uuid) {
            Economy econ = (Economy) rawEcon;
            OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
            double bal = econ.hasAccount(player) ? econ.getBalance(player) : 0.0;
            String formatted = econ.format(bal);
            return formatted != null ? formatted : "0";
        }

        static String prefix(Object rawChat, UUID uuid, String defaultWorld) {
            Chat chat = (Chat) rawChat;
            Player online = Bukkit.getPlayer(uuid);
            String prefix = online != null
                    ? chat.getPlayerPrefix(online)
                    : chat.getPlayerPrefix(defaultWorld, Bukkit.getOfflinePlayer(uuid));
            return prefix != null ? prefix : "";
        }

        static String suffix(Object rawChat, UUID uuid, String defaultWorld) {
            Chat chat = (Chat) rawChat;
            Player online = Bukkit.getPlayer(uuid);
            String suffix = online != null
                    ? chat.getPlayerSuffix(online)
                    : chat.getPlayerSuffix(defaultWorld, Bukkit.getOfflinePlayer(uuid));
            return suffix != null ? suffix : "";
        }

        static String primaryGroup(Object rawPerm, UUID uuid, String defaultWorld) {
            Permission perm = (Permission) rawPerm;
            Player online = Bukkit.getPlayer(uuid);
            String group = online != null
                    ? perm.getPrimaryGroup(online)
                    : perm.getPrimaryGroup(defaultWorld, Bukkit.getOfflinePlayer(uuid));
            return group != null ? group : "";
        }
    }
}
