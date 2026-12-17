package org.misqzy.flectoneplaceholdercontrol.bukkit.integration;

import me.clip.placeholderapi.PlaceholderAPI;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.service.FPlayerService;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.misqzy.flectoneplaceholdercontrol.bukkit.BukkitPlayerAdapter;
import org.misqzy.flectoneplaceholdercontrol.common.module.NestedPlaceholderParser;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlatformPlayer;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves nested PlaceholderAPI placeholders (standard and relational) and
 * FlectonePulse message tags (such as {@code <display_name>}) inside dynamic
 * module inputs, templates, or conditional rules. Recursion depth is bounded
 * by {@code PlaceholderModuleController}.
 */
public final class BukkitNestedPlaceholderParser implements NestedPlaceholderParser {

    private static final Pattern SIMPLE_PLATFORM_TAG = Pattern.compile("<([a-zA-Z_][a-zA-Z0-9_:-]*)>");

    /** Standard MiniMessage / formatting tags that must NOT be evaluated as FlectonePulse value tags. */
    private static final Set<String> FORMATTING_TAGS = Set.of(
            "black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple",
            "gold", "gray", "grey", "dark_gray", "dark_grey", "blue", "green", "aqua",
            "red", "light_purple", "yellow", "white",
            "color", "colour", "c", "gradient", "rainbow", "pride", "transition", "shadow",
            "bold", "b", "italic", "em", "i", "underlined", "u", "strikethrough", "st",
            "obfuscated", "obf", "reset", "r",
            "hover", "click", "insertion", "font", "newline", "br", "pre",
            "key", "lang", "tr", "translate", "lang_or", "tr_or", "translate_or",
            "score", "selector", "nbt", "head", "sprite", "sprite_or", "fcolor"
    );

    @Override
    public String parse(PlatformPlayer player, UUID offlineUuid, String text) {
        if (text == null || text.isEmpty()) return text;
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return text;
        OfflinePlayer target = null;
        if (player instanceof BukkitPlayerAdapter adapter) {
            target = adapter.bukkit();
        } else if (offlineUuid != null) {
            target = Bukkit.getOfflinePlayer(offlineUuid);
        }
        return PlaceholderAPI.setPlaceholders(target, text);
    }

    @Override
    public String parseRelational(PlatformPlayer target, PlatformPlayer viewer, String text) {
        if (text == null || text.isEmpty()) return text;
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return text;
        Player one = target instanceof BukkitPlayerAdapter a ? a.bukkit() : null;
        Player two = viewer instanceof BukkitPlayerAdapter b ? b.bukkit() : null;
        String result = text;
        if (one != null && two != null) {
            result = PlaceholderAPI.setRelationalPlaceholders(one, two, result);
        }
        return PlaceholderAPI.setPlaceholders(one, result);
    }

    @Override
    public String parsePlatformTags(PlatformPlayer player, PlatformPlayer viewer, UUID offlineUuid, String text) {
        if (text == null || text.isEmpty() || text.indexOf('<') < 0 || text.indexOf('>') < 0) return text;
        if (!FlectonePulseAccess.isReady()) return text;
        UUID senderUuid = player != null ? player.uuid() : offlineUuid;
        UUID viewerUuid = viewer != null ? viewer.uuid() : senderUuid;
        try {
            return FlectoneTags.resolve(senderUuid, viewerUuid, text);
        } catch (RuntimeException | LinkageError e) {
            return text;
        }
    }

    private static boolean isFormattingTag(String rawInside) {
        int colon = rawInside.indexOf(':');
        String name = (colon < 0 ? rawInside : rawInside.substring(0, colon)).toLowerCase(Locale.ROOT);
        return FORMATTING_TAGS.contains(name);
    }

    private static final class FlectoneTags {
        private FlectoneTags() {}

        static String resolve(UUID senderUuid, UUID viewerUuid, String text) {
            Matcher m = SIMPLE_PLATFORM_TAG.matcher(text);
            if (!m.find()) return text;

            MessagePipeline pipeline = null;
            FPlayer fSender = null;
            FPlayer fReceiver = null;
            StringBuilder sb = null;

            do {
                String inside = m.group(1);
                if (isFormattingTag(inside)) {
                    if (sb != null) m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
                    continue;
                }
                if (pipeline == null) {
                    pipeline = FlectonePulseAccess.tryGet(MessagePipeline.class);
                    FPlayerService playerService = FlectonePulseAccess.tryGet(FPlayerService.class);
                    if (pipeline == null || playerService == null) return text;
                    fSender = senderUuid != null ? playerService.getFPlayer(senderUuid) : FPlayer.UNKNOWN;
                    if (fSender == null) fSender = FPlayer.UNKNOWN;
                    fReceiver = viewerUuid != null ? playerService.getFPlayer(viewerUuid) : fSender;
                    if (fReceiver == null) fReceiver = fSender;
                }

                String token = m.group(0);
                var builder = MessageContext.builder()
                        .module(ModuleName.ADDON)
                        .sender(fSender)
                        .receiver(fReceiver)
                        .message(token);
                FlectonePulseFlags.applyForTagEvaluation(builder::flag);
                String resolved = pipeline.buildPlain(builder.build());
                if (resolved != null && !resolved.equals(token)) {
                    if (sb == null) sb = new StringBuilder(text.length() + 16);
                    m.appendReplacement(sb, Matcher.quoteReplacement(resolved));
                } else if (sb != null) {
                    m.appendReplacement(sb, Matcher.quoteReplacement(token));
                }
            } while (m.find());

            if (sb == null) return text;
            m.appendTail(sb);
            return sb.toString();
        }
    }
}
