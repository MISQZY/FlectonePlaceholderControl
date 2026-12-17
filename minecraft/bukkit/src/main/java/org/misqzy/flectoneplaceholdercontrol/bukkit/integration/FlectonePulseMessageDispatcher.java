package org.misqzy.flectoneplaceholdercontrol.bukkit.integration;

import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.dispatcher.MessageDispatcher;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.EventMetadata;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.model.value.Range;
import net.flectone.pulse.service.FPlayerService;
import org.bukkit.entity.Player;

/**
 * Dispatches resolved MiniMessage strings through FlectonePulse's
 * {@link MessageDispatcher} under {@link ModuleName#ADDON}, disabling chat
 * moderation/sanitization flags while preserving {@code <fcolor:N>} resolution.
 */
public final class FlectonePulseMessageDispatcher {

    private FlectonePulseMessageDispatcher() {}

    public static boolean trySend(Player player, String resolvedMiniMessage) {
        if (player == null || resolvedMiniMessage == null || !FlectonePulseAccess.isPluginEnabled()) return false;
        try {
            return Send.send(player, resolvedMiniMessage);
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    private static final class Send {
        private Send() {}

        static boolean send(Player player, String message) {
            FPlayerService fPlayerService = FlectonePulseAccess.tryGet(FPlayerService.class);
            MessageDispatcher dispatcher = FlectonePulseAccess.tryGet(MessageDispatcher.class);
            if (fPlayerService == null || dispatcher == null) return false;

            FPlayer fPlayer = fPlayerService.getFPlayer(player.getUniqueId());
            if (fPlayer == null || fPlayer.isUnknown() || !fPlayer.isOnline()) return false;

            dispatcher.dispatch(EventMetadata.builder()
                    .messageContext(receiver -> {
                        var builder = MessageContext.builder()
                                .module(ModuleName.ADDON)
                                .sender(fPlayer)
                                .receiver(receiver)
                                .message(message);
                        FlectonePulseFlags.applyForDispatch(null, builder::flag);
                        return builder.build();
                    })
                    .filter(fPlayer)
                    .range(Range.Type.PLAYER)
                    .build());
            return true;
        }
    }
}
