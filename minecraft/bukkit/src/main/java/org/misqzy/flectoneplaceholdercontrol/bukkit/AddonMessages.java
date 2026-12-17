package org.misqzy.flectoneplaceholdercontrol.bukkit;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.FlectonePulseMessageDispatcher;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Unified message delivery entry point: resolves the recipient's locale,
 * dispatches single player messages through FlectonePulse's pipeline when
 * {@code flectonepulse.message-dispatch} is enabled in {@code integrations.yml},
 * and falls back cleanly to local Adventure / {@link LegacyText} rendering.
 */
public final class AddonMessages {

    private AddonMessages() {}

    public static void send(FlectonePlaceholderCore core, CommandSender sender, String key) {
        send(core, sender, key, Map.of());
    }

    public static void send(FlectonePlaceholderCore core, CommandSender sender, String key, Map<String, Object> placeholders) {
        Messages messages = core.messages();

        if (sender instanceof Player player) {
            String locale = resolveLocale(core, player);
            if (shouldUseFlectonePulseDispatch(core)
                    && tryFlectonePulseSend(core, player, messages, locale, key, placeholders)) {
                return;
            }
            LegacyText.send(sender, messages.get(locale, key, placeholders));
            return;
        }

        LegacyText.send(sender, messages.get(key, placeholders));
    }

    public record Line(String key, Map<String, Object> placeholders) {
        public Line(String key) {
            this(key, Map.of());
        }
    }

    public static void sendLines(FlectonePlaceholderCore core, CommandSender sender, List<Line> lines) {
        if (lines.isEmpty()) return;
        Messages messages = core.messages();
        String locale = sender instanceof Player player ? resolveLocale(core, player) : null;

        if (sender instanceof Player player && shouldUseFlectonePulseDispatch(core)) {
            boolean fpColors = core.integrations().flectonePulseColors();
            StringBuilder joined = new StringBuilder();
            for (int i = 0; i < lines.size(); i++) {
                Line line = lines.get(i);
                if (i > 0) joined.append('\n');
                joined.append(messages.rawForDispatch(locale, line.key(), line.placeholders(), fpColors));
            }
            if (tryFlectonePulseRawSend(core, player, joined.toString())) {
                return;
            }
        }

        List<Component> rendered = lines.stream()
                .map(line -> messages.get(locale, line.key(), line.placeholders()))
                .toList();
        LegacyText.send(sender, Component.join(JoinConfiguration.newlines(), rendered));
    }

    public static String resolveLocale(FlectonePlaceholderCore core, CommandSender sender) {
        return sender instanceof Player player ? resolveLocale(core, player) : null;
    }

    public static String resolveLocale(FlectonePlaceholderCore core, Player player) {
        if (player == null || !core.config().localeByPlayer()) {
            return null;
        }
        Messages messages = core.messages();
        // Prefer FlectonePulse per-player locale (/locale) if configured, falling back to Minecraft client locale.
        String fpLocale = core.flectonePulseBridge().fpLocale(player.getUniqueId());
        String matched = matchLocale(messages, fpLocale);
        if (matched != null) return matched;
        return matchLocale(messages, player.getLocale());
    }

    private static boolean shouldUseFlectonePulseDispatch(FlectonePlaceholderCore core) {
        return core.integrations().flectonePulseMessageDispatch();
    }

    static String matchLocale(Messages messages, String rawLocale) {
        if (rawLocale == null || rawLocale.isBlank()) return null;
        String full = rawLocale.trim().replace('-', '_').toLowerCase(Locale.ROOT);
        if (messages.hasLocale(full)) return full;

        int underscore = full.indexOf('_');
        if (underscore > 0) {
            String language = full.substring(0, underscore);
            if (messages.hasLocale(language)) return language;
        }
        return null;
    }

    private static boolean tryFlectonePulseSend(FlectonePlaceholderCore core, Player player, Messages messages,
                                                String locale, String key, Map<String, Object> placeholders) {
        return tryFlectonePulseRawSend(core, player,
                messages.rawForDispatch(locale, key, placeholders, core.integrations().flectonePulseColors()));
    }

    private static boolean tryFlectonePulseRawSend(FlectonePlaceholderCore core, Player player, String rawMiniMessage) {
        try {
            return FlectonePulseMessageDispatcher.trySend(player, rawMiniMessage);
        } catch (RuntimeException | LinkageError e) {
            if (core.config().debug()) {
                org.bukkit.Bukkit.getLogger().info("[DEBUG] FlectonePulse message dispatch fallback: " + e.getMessage());
            }
            return false;
        }
    }
}
