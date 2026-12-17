package org.misqzy.flectoneplaceholdercontrol.bukkit.integration;

import me.clip.placeholderapi.expansion.Cacheable;
import me.clip.placeholderapi.expansion.Cleanable;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.clip.placeholderapi.expansion.Relational;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.misqzy.flectoneplaceholdercontrol.bukkit.AddonMessages;
import org.misqzy.flectoneplaceholdercontrol.bukkit.BuildVersion;
import org.misqzy.flectoneplaceholdercontrol.bukkit.BukkitPlayerAdapter;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;

import java.util.List;

/**
 * PlaceholderAPI expansion exposing all enabled standard ({@code %<id>_<key>%})
 * and relational ({@code %rel_<id>_<key>%}) modular placeholders.
 *
 * <p>Implements PAPI's native {@link Cleanable} (automatic per-player cache
 * invalidation on quit) and {@link Cacheable} (automatic cache clear on
 * {@code /papi reload}).</p>
 */
public final class PlaceholderAPIHook extends PlaceholderExpansion implements Relational, Cleanable, Cacheable {

    private final FlectonePlaceholderCore core;
    private final String identifier;

    public PlaceholderAPIHook(FlectonePlaceholderCore core, String identifier) {
        this.core = core;
        this.identifier = identifier;
    }

    @Override
    public @NotNull String getIdentifier() {
        return identifier;
    }

    @Override
    public @NotNull String getName() {
        return "FlectonePlaceholderControl";
    }

    @Override
    public @NotNull String getAuthor() {
        return "MISQZY";
    }

    @Override
    public @NotNull String getVersion() {
        return BuildVersion.VERSION;
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public boolean canRegister() {
        return true;
    }

    @Override
    public @NotNull List<String> getPlaceholders() {
        return core.moduleController().formattedPlaceholders(identifier);
    }

    @Override
    public String onRequest(OfflinePlayer offlinePlayer, @NotNull String params) {
        PlaceholderContext context;
        Player online = offlinePlayer != null ? offlinePlayer.getPlayer() : null;
        if (online != null && online.isOnline()) {
            String locale = AddonMessages.resolveLocale(core, online);
            context = PlaceholderContext.ofOnline(new BukkitPlayerAdapter(online), locale, params);
        } else if (offlinePlayer != null) {
            context = PlaceholderContext.ofOffline(offlinePlayer.getUniqueId(), offlinePlayer.getName(), null, params);
        } else {
            context = PlaceholderContext.anonymous(null, params);
        }
        return core.moduleController().resolve(params, context);
    }

    @Override
    public String onPlaceholderRequest(Player one, Player two, String identifier) {
        if (one == null || two == null || identifier == null) return null;
        String locale = AddonMessages.resolveLocale(core, two);
        PlaceholderContext context = PlaceholderContext.ofRelational(
                new BukkitPlayerAdapter(one),
                new BukkitPlayerAdapter(two),
                locale,
                identifier
        );
        return core.moduleController().resolveRelational(identifier, context);
    }

    @Override
    public void cleanup(Player player) {
        if (player != null) {
            core.moduleController().invalidatePlayer(player.getUniqueId());
        }
    }

    @Override
    public void clear() {
        core.moduleController().invalidateAllCaches();
    }
}
