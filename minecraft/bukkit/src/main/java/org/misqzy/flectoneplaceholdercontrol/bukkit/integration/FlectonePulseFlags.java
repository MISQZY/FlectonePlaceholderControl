package org.misqzy.flectoneplaceholdercontrol.bukkit.integration;

import net.flectone.pulse.constant.MessageFlag;
import net.flectone.pulse.model.event.message.context.MessageContext;

import java.util.Set;

/**
 * Version-resilient helper for configuring FlectonePulse {@link MessageFlag}s on
 * synthetic {@link MessageContext}s.
 *
 * <p>Instead of maintaining a brittle blacklist of flags to disable (which breaks
 * whenever FlectonePulse adds or renames a flag), this helper disables every
 * enum value by default and enables only an explicit allowlist of flag names.</p>
 */
final class FlectonePulseFlags {

    /** Flags enabled when dispatching plugin admin messages (colors + objects only). */
    private static final Set<String> DISPATCH_ALLOW = Set.of(
            "COLOR_CONTEXT_SENDER",
            "PLACEHOLDER_CONTEXT_SENDER",
            "OBJECT_DEFAULT_VALUE",
            "OBJECT_PLAYER_HEAD_PROCESSING",
            "OBJECT_RECEIVER_VALIDATION",
            "OBJECT_SPRITE_PROCESSING",
            "OBJECT_TEXTURE_PROCESSING"
    );

    /** Flags enabled when resolving a single FlectonePulse value tag (e.g. {@code <display_name>}). */
    private static final Set<String> TAG_EVAL_ALLOW = Set.of(
            "COLOR_CONTEXT_SENDER",
            "PLACEHOLDER_CONTEXT_SENDER",
            "PLAYER_NAME",
            "NICKNAME_MODULE",
            "INVISIBLE_NAME_DETECTION"
    );

    private FlectonePulseFlags() {}

    static void applyForDispatch(MessageContext context, java.util.function.BiConsumer<MessageFlag, Boolean> setter) {
        applyAllowlist(DISPATCH_ALLOW, setter);
    }

    static void applyForTagEvaluation(java.util.function.BiConsumer<MessageFlag, Boolean> setter) {
        applyAllowlist(TAG_EVAL_ALLOW, setter);
    }

    private static void applyAllowlist(Set<String> allowedNames,
                                       java.util.function.BiConsumer<MessageFlag, Boolean> setter) {
        for (MessageFlag flag : MessageFlag.values()) {
            setter.accept(flag, allowedNames.contains(flag.name()));
        }
    }
}
