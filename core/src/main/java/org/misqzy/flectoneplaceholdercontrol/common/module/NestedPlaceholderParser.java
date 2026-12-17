package org.misqzy.flectoneplaceholdercontrol.common.module;

import org.misqzy.flectoneplaceholdercontrol.common.platform.PlatformPlayer;

import java.util.UUID;

/**
 * Platform-agnostic hook for resolving nested external PlaceholderAPI
 * placeholders inside configured module templates or conditional rules.
 */
@FunctionalInterface
public interface NestedPlaceholderParser {

    NestedPlaceholderParser NO_OP = (player, offlineUuid, text) -> text;

    /** Resolves external placeholders inside {@code text} for the given player context. */
    String parse(PlatformPlayer player, UUID offlineUuid, String text);

    /**
     * Resolves relational (and standard) external placeholders inside {@code text}
     * for {@code target} as viewed by {@code viewer}.
     */
    default String parseRelational(PlatformPlayer target, PlatformPlayer viewer, String text) {
        return parse(target, target != null ? target.uuid() : null, text);
    }

    /**
     * Resolves platform/FlectonePulse message tags (such as {@code <display_name>},
     * {@code <player>}, {@code <nickname>}) inside {@code text} into plain text,
     * leaving standard MiniMessage styling tags intact.
     */
    default String parsePlatformTags(PlatformPlayer player, PlatformPlayer viewer, UUID offlineUuid, String text) {
        return text;
    }
}
