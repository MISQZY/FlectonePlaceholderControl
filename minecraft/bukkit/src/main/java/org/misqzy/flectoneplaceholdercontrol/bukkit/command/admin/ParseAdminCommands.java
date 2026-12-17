package org.misqzy.flectoneplaceholdercontrol.bukkit.command.admin;

import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.incendo.cloud.Command;
import org.incendo.cloud.context.CommandContext;
import org.incendo.cloud.description.Description;
import org.incendo.cloud.parser.standard.LongParser;
import org.incendo.cloud.parser.standard.StringParser;
import org.incendo.cloud.suggestion.SuggestionProvider;
import org.misqzy.flectoneplaceholdercontrol.bukkit.AddonMessages;
import org.misqzy.flectoneplaceholdercontrol.bukkit.BukkitPlayerAdapter;
import org.misqzy.flectoneplaceholdercontrol.bukkit.FlectonePlaceholderControlPlugin;
import org.misqzy.flectoneplaceholdercontrol.bukkit.PlaceholderWatchService;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.CommandRegistry;
import org.misqzy.flectoneplaceholdercontrol.bukkit.command.Permissions;
import org.misqzy.flectoneplaceholdercontrol.common.config.CommandsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.module.NativeTagProcessor;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Placeholder evaluation and diagnostic commands: {@code parse},
 * {@code parserel}, {@code parsetext}, and {@code trace}.
 */
@RequiredArgsConstructor
public final class ParseAdminCommands {

    private final FlectonePlaceholderControlPlugin plugin;
    private final FlectonePlaceholderCore core;
    private final CommandSupport support;

    public void register(CommandRegistry registry, Command.Builder<CommandSender> root, CommandsConfig cfg) {
        if (cfg.parseEnabled()) {
            registry.registerCommand(root.literal("parse")
                    .commandDescription(Description.of("Resolve a standard placeholder key on demand for debugging."))
                    .permission(Permissions.PARSE)
                    .required("key", StringParser.quotedStringParser(), support.placeholderKeySuggestions())
                    .optional("target", StringParser.stringParser(), support.onlinePlayerSuggestions())
                    .handler(this::handleParse));
        }

        if (cfg.parseRelationalEnabled()) {
            registry.registerCommand(root.literal("parserel", "parse-rel")
                    .commandDescription(Description.of("Resolve a relational placeholder (%rel_<id>_<key>%) between two players."))
                    .permission(Permissions.PARSE)
                    .required("key", StringParser.quotedStringParser(), support.relationalKeySuggestions())
                    .required("target", StringParser.stringParser(), support.onlinePlayerSuggestions())
                    .optional("viewer", StringParser.stringParser(), support.onlinePlayerSuggestions())
                    .handler(this::handleParseRelational));
        }

        if (cfg.parseTextEnabled()) {
            registry.registerCommand(root.literal("parsetext", "parse-text")
                    .commandDescription(Description.of("Parse a full text line (optionally prefixed with @<player>) containing %...% and <fpc:...> tags."))
                    .permission(Permissions.PARSE)
                    .required("text", StringParser.greedyStringParser(), support.parseTextSuggestions())
                    .handler(this::handleParseText));
        }

        if (cfg.traceEnabled()) {
            registry.registerCommand(root.literal("trace")
                    .commandDescription(Description.of("Trace placeholder dispatch, cache state, permission check, and latency."))
                    .permission(Permissions.PARSE)
                    .required("key", StringParser.quotedStringParser(), support.allPlaceholderKeySuggestions())
                    .optional("target", StringParser.stringParser(), support.onlinePlayerSuggestions())
                    .optional("mode", StringParser.stringParser(), SuggestionProvider.suggestingStrings("nocache"))
                    .handler(this::handleTrace));
        }

        if (cfg.watchEnabled()) {
            registry.registerCommand(root.literal("watch")
                    .commandDescription(Description.of("Toggle off an active live ActionBar placeholder preview."))
                    .permission(Permissions.PARSE)
                    .handler(this::handleWatchStop));

            registry.registerCommand(root.literal("watch")
                    .literal("stop")
                    .commandDescription(Description.of("Stop your active live ActionBar placeholder preview."))
                    .permission(Permissions.PARSE)
                    .handler(this::handleWatchStop));

            registry.registerCommand(root.literal("watch")
                    .literal("every")
                    .commandDescription(Description.of("Live-preview a placeholder or text in ActionBar at a custom interval (ms)."))
                    .permission(Permissions.PARSE)
                    .required("interval", LongParser.longParser(PlaceholderWatchService.MIN_INTERVAL_MS, PlaceholderWatchService.MAX_INTERVAL_MS))
                    .required("expr", StringParser.greedyStringParser(), support.watchExprSuggestions())
                    .handler(this::handleWatchWithInterval));

            registry.registerCommand(root.literal("watch")
                    .commandDescription(Description.of("Live-preview a placeholder key or text line in ActionBar (500ms default)."))
                    .permission(Permissions.PARSE)
                    .required("expr", StringParser.greedyStringParser(), support.watchExprSuggestions())
                    .handler(this::handleWatchDefault));
        }
    }

    private void handleParse(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String key = support.normalizeKeyInput(context.get("key"), false);
        String targetName = context.getOrDefault("target", null);

        PlaceholderContext placeholderContext = support.buildTargetContext(sender, targetName, key);
        if (placeholderContext == null) return;

        String resolved = core.moduleController().resolve(key, placeholderContext);
        String fullPlaceholder = "%" + core.config().placeholderIdentifier() + "_" + key + "%";

        if (resolved == null) {
            String msgKey = (!(sender instanceof Player) && (targetName == null || targetName.isBlank()))
                    ? "parse.unresolved-console"
                    : "parse.unresolved";
            AddonMessages.send(core, sender, msgKey, Map.of("placeholder", fullPlaceholder));
        } else {
            AddonMessages.send(core, sender, "parse.result", Map.of("placeholder", fullPlaceholder, "value", resolved));
        }
    }

    private void handleParseRelational(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String key = support.normalizeKeyInput(context.get("key"), true);
        String targetName = context.get("target");
        String viewerName = context.getOrDefault("viewer", null);

        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null) {
            AddonMessages.send(core, sender, "parse.player-not-found", Map.of("player", targetName));
            return;
        }

        Player viewer;
        if (viewerName != null && !viewerName.isBlank()) {
            viewer = Bukkit.getPlayerExact(viewerName);
            if (viewer == null) {
                AddonMessages.send(core, sender, "parse.player-not-found", Map.of("player", viewerName));
                return;
            }
        } else if (sender instanceof Player player) {
            viewer = player;
        } else {
            AddonMessages.send(core, sender, "parse.viewer-required");
            return;
        }

        String locale = AddonMessages.resolveLocale(core, viewer);
        PlaceholderContext placeholderContext = PlaceholderContext.ofRelational(
                new BukkitPlayerAdapter(target),
                new BukkitPlayerAdapter(viewer),
                locale,
                key
        );

        String resolved = core.moduleController().resolveRelational(key, placeholderContext);
        String fullPlaceholder = "%rel_" + core.config().placeholderIdentifier() + "_" + key + "%";

        if (resolved == null) {
            AddonMessages.send(core, sender, "parse.unresolved", Map.of("placeholder", fullPlaceholder));
        } else {
            AddonMessages.send(core, sender, "parse.result", Map.of("placeholder", fullPlaceholder, "value", resolved));
        }
    }

    private void handleParseText(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String text = context.get("text");
        String targetName = null;

        // Optional leading "@<player> <text>" lets console or admins test a line for any player.
        if (text.startsWith("@") && text.length() > 2) {
            int space = text.indexOf(' ');
            if (space > 1 && space + 1 < text.length()) {
                targetName = text.substring(1, space);
                text = text.substring(space + 1);
            }
        }

        PlaceholderContext pCtx = support.buildTargetContext(sender, targetName, "");
        if (pCtx == null) return;

        String identifier = core.config().placeholderIdentifier();
        int passes = core.moduleController().maxNestedDepth();
        String withTags = NativeTagProcessor.process(
                text,
                identifier,
                key -> {
                    PlaceholderContext keyCtx = pCtx.player() != null
                            ? PlaceholderContext.ofOnline(pCtx.player(), pCtx.locale(), key)
                            : (pCtx.playerUuid() != null
                                ? PlaceholderContext.ofOffline(pCtx.playerUuid(), pCtx.playerName(), pCtx.locale(), key)
                                : PlaceholderContext.anonymous(pCtx.locale(), key));
                    return core.moduleController().resolve(key, keyCtx);
                },
                null,
                passes
        );
        String resolved = core.moduleController().parseNested(pCtx, withTags);
        if (resolved != null && resolved.indexOf('<') >= 0 && resolved.indexOf('>') >= 0) {
            resolved = core.moduleController().parsePlatformTags(pCtx, resolved);
        }
        AddonMessages.send(core, sender, "parsetext.result", Map.of("value", resolved != null ? resolved : ""));
    }

    private void handleTrace(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        String rawKey = context.get("key");
        String trimmed = rawKey.trim();
        boolean relational = trimmed.toLowerCase(Locale.ROOT).startsWith("%rel_") || trimmed.toLowerCase(Locale.ROOT).startsWith("rel_");
        String key = support.normalizeKeyInput(rawKey, relational);

        String targetArg = context.getOrDefault("target", null);
        String modeArg = context.getOrDefault("mode", null);
        boolean bypassCache = isNoCacheToken(modeArg);
        if (!bypassCache && isNoCacheToken(targetArg)) {
            bypassCache = true;
            targetArg = null;
        }

        PlaceholderContext placeholderContext = support.buildTargetContext(sender, targetArg, key);
        if (placeholderContext == null) return;

        PlaceholderModuleController.TraceResult trace = core.moduleController().trace(key, placeholderContext, relational, bypassCache);
        String locale = AddonMessages.resolveLocale(core, sender);
        Messages messages = core.messages();
        String fullPlaceholder = (relational ? "%rel_" : "%") + core.config().placeholderIdentifier() + "_" + key + "%";

        String cacheLabel = bypassCache
                ? messages.raw(locale, "trace.cache.bypass")
                : (trace.cacheHit()
                    ? messages.raw(locale, "trace.cache.hit")
                    : messages.raw(locale, "trace.cache.miss"));
        String contextLabel = placeholderContext.playerName() != null && !placeholderContext.playerName().isBlank()
                ? placeholderContext.playerName()
                : messages.raw(locale, "trace.context.console");

        List<AddonMessages.Line> lines = new ArrayList<>();
        lines.add(new AddonMessages.Line("trace.header", Map.of("placeholder", fullPlaceholder)));
        lines.add(new AddonMessages.Line("trace.meta", Map.of(
                "module", trace.moduleId() != null ? trace.moduleId() : "-",
                "match", trace.matchType(),
                "cache", new Messages.RawMarkup(cacheLabel),
                "elapsed_us", String.format(Locale.US, "%.1f", trace.elapsedNanos() / 1_000.0)
        )));
        lines.add(new AddonMessages.Line("trace.flags", Map.of(
                "context", contextLabel,
                "denied", support.boolLabel(messages, locale, trace.permissionDenied()),
                "disabled", support.boolLabel(messages, locale, trace.disabled()),
                "error", support.boolLabel(messages, locale, trace.error())
        )));
        lines.add(new AddonMessages.Line("trace.value", Map.of(
                "value", trace.value() != null ? trace.value() : messages.raw(locale, "trace.null")
        )));
        AddonMessages.sendLines(core, sender, lines);
    }

    private void handleWatchDefault(CommandContext<CommandSender> context) {
        startWatch(context.sender(), context.get("expr"), PlaceholderWatchService.DEFAULT_INTERVAL_MS);
    }

    private void handleWatchWithInterval(CommandContext<CommandSender> context) {
        startWatch(context.sender(), context.get("expr"), context.get("interval"));
    }

    private void startWatch(CommandSender sender, String expr, long intervalMs) {
        if (!(sender instanceof Player player)) {
            AddonMessages.send(core, sender, "command.players-only");
            return;
        }
        PlaceholderWatchService service = plugin.watchService();
        if (service == null) {
            AddonMessages.send(core, sender, "command.error");
            return;
        }
        String trimmed = expr != null ? expr.trim() : "";
        if (trimmed.equalsIgnoreCase("stop")) {
            handleWatchStop(player);
            return;
        }
        long clamped = service.start(player, trimmed, intervalMs);
        AddonMessages.send(core, sender, "watch.started", Map.of(
                "root", support.rootToken(),
                "expr", trimmed,
                "interval", clamped
        ));
    }

    private void handleWatchStop(CommandContext<CommandSender> context) {
        CommandSender sender = context.sender();
        if (!(sender instanceof Player player)) {
            AddonMessages.send(core, sender, "command.players-only");
            return;
        }
        handleWatchStop(player);
    }

    private void handleWatchStop(Player player) {
        PlaceholderWatchService service = plugin.watchService();
        boolean stopped = service != null && service.stop(player.getUniqueId());
        AddonMessages.send(core, player, stopped ? "watch.stopped" : "watch.not-running");
    }

    private static boolean isNoCacheToken(String token) {
        if (token == null || token.isBlank()) return false;
        String lower = token.trim().toLowerCase(Locale.ROOT);
        return "nocache".equals(lower) || "--nocache".equals(lower) || "fresh".equals(lower);
    }
}
