package org.misqzy.flectoneplaceholdercontrol.bukkit;

import lombok.RequiredArgsConstructor;
import org.bukkit.entity.Player;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.Permissions;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Scheduler;
import org.misqzy.flectoneplaceholdercontrol.common.update.UpdateChecker;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

/**
 * Checks GitHub tags once asynchronously on startup and notifies admins
 * holding {@code flectoneplaceholdercontrol.update-notify} shortly after join
 * (once the client locale packet has arrived).
 */
@RequiredArgsConstructor
public final class UpdateNotifier {

    private static final String REPO_OWNER = "MISQZY";
    private static final String REPO_NAME = "FlectonePlaceholderControl";
    private static final String TAGS_URL = "https://github.com/" + REPO_OWNER + "/" + REPO_NAME + "/tags";
    private static final long JOIN_NOTIFY_DELAY_MILLIS = 1_500L;

    private final FlectonePlaceholderCore core;
    private final Scheduler scheduler;
    private final Logger logger;

    private final AtomicBoolean checked = new AtomicBoolean(false);
    private volatile String latestVersion;

    public void checkAsync() {
        if (!core.config().updateCheckerEnabled()) return;
        if (!checked.compareAndSet(false, true)) return;
        scheduler.runAsync(() -> UpdateChecker
                .latestVersionIfNewer(REPO_OWNER, REPO_NAME, BuildVersion.VERSION, logger)
                .ifPresent(latest -> {
                    this.latestVersion = latest;
                    logger.warning("A new version of FlectonePlaceholderControl is available: " + latest
                            + " (current: " + BuildVersion.VERSION + ") -> " + TAGS_URL);
                }));
    }

    public void notifyIfPending(Player player) {
        String latest = this.latestVersion;
        if (latest == null || player == null) return;
        if (!core.config().updateCheckerEnabled()) return;
        if (!player.hasPermission(Permissions.UPDATE_NOTIFY)) return;

        // Delay briefly so the client's locale packet arrives and the notice appears below join MOTD.
        scheduler.runSyncLater(() -> {
            if (!player.isOnline() || !core.config().updateCheckerEnabled()) return;
            String pending = this.latestVersion;
            if (pending == null || !player.hasPermission(Permissions.UPDATE_NOTIFY)) return;
            AddonMessages.send(core, player, "admin.update-available", Map.of(
                    "latest", pending,
                    "current", BuildVersion.VERSION,
                    "url", new Messages.TemplateText(TAGS_URL)
            ));
        }, JOIN_NOTIFY_DELAY_MILLIS);
    }
}
