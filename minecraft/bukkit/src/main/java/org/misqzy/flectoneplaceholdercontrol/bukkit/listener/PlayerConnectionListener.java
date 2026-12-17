package org.misqzy.flectoneplaceholdercontrol.bukkit.listener;

import lombok.RequiredArgsConstructor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.misqzy.flectoneplaceholdercontrol.bukkit.PlaceholderWatchService;
import org.misqzy.flectoneplaceholdercontrol.bukkit.UpdateNotifier;

/**
 * Handles delayed admin update notifications on player join and stops active
 * {@code /fpc watch} ActionBar previews on player quit.
 * Per-player placeholder cache cleanup on quit is delegated natively to
 * PlaceholderAPI's {@code Cleanable} expansion contract.
 */
@RequiredArgsConstructor
public final class PlayerConnectionListener implements Listener {

    private final UpdateNotifier updateNotifier;
    private final PlaceholderWatchService watchService;

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        updateNotifier.notifyIfPending(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (watchService != null) {
            watchService.stop(event.getPlayer().getUniqueId());
        }
    }
}
