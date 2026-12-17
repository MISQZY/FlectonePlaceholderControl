package org.misqzy.flectoneplaceholdercontrol.bukkit.command.admin;

import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.incendo.cloud.context.CommandContext;
import org.incendo.cloud.suggestion.BlockingSuggestionProvider;
import org.misqzy.flectoneplaceholdercontrol.api.extension.ExtensionInfo;
import org.misqzy.flectoneplaceholdercontrol.bukkit.AddonMessages;
import org.misqzy.flectoneplaceholdercontrol.bukkit.BukkitPlayerAdapter;
import org.misqzy.flectoneplaceholdercontrol.bukkit.config.IntegrationsConfigWriter;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.config.IntegrationsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.util.Paginator;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Shared command utilities (pagination, player/context lookup, formatting)
 * and Cloud tab-completion suggestion providers used by admin subcommands.
 */
@RequiredArgsConstructor
public final class CommandSupport {

    private static final Method PAPER_OFFLINE_CACHED = resolveOfflineCachedMethod();

    private final FlectonePlaceholderCore core;

    public int requestedPage(CommandContext<CommandSender> context) {
        Integer page = context.getOrDefault("page", null);
        return page != null ? page : 1;
    }

    public AddonMessages.Line footerLine(String baseCommand, Paginator.Page<?> page) {
        if (page.lastPage() <= 1) {
            return new AddonMessages.Line("list.footer-single", Map.of(
                    "current_page", page.currentPage(),
                    "last_page", page.lastPage()
            ));
        }
        return new AddonMessages.Line("list.footer", Map.of(
                "command", new Messages.TemplateText(baseCommand),
                "prev_page", page.prevPage(),
                "current_page", page.currentPage(),
                "last_page", page.lastPage(),
                "next_page", page.nextPage()
        ));
    }

    public Messages.TemplateText rootToken() {
        return new Messages.TemplateText(core.commandsConfig().displayName());
    }

    public boolean isSenderAvailable(CommandSender sender) {
        return !(sender instanceof Player p) || p.isOnline();
    }

    public Messages.RawMarkup boolLabel(Messages messages, String locale, boolean value) {
        return new Messages.RawMarkup(messages.raw(locale, value ? "status.on" : "status.off"));
    }

    public Messages.RawMarkup stateIcon(Messages messages, String locale, boolean active) {
        return new Messages.RawMarkup(messages.raw(locale, active ? "list.state.enabled" : "list.state.disabled"));
    }

    public String toggleActionLabel(Messages messages, String locale, boolean willEnable) {
        return messages.raw(locale, willEnable ? "list.action.enable" : "list.action.disable");
    }

    /** Counts active (non-disabled) documented standard + relational placeholders on a module consistently. */
    public int countActivePlaceholders(PlaceholderModule module, Set<String> disabledKeys) {
        int count = 0;
        for (String key : module.documentedPlaceholders()) {
            if (!isDisabledBySet(key, disabledKeys)) count++;
        }
        for (String relKey : module.relationalKeys()) {
            if (!isDisabledBySet(relKey, disabledKeys)) count++;
        }
        for (String relPrefix : module.relationalPrefixes()) {
            if (!isDisabledBySet(relPrefix, disabledKeys)) count++;
        }
        return count;
    }

    public boolean isDisabledBySet(String key, Set<String> disabledKeys) {
        if (disabledKeys == null || disabledKeys.isEmpty()) return false;
        String lower = key.toLowerCase(Locale.ROOT);
        if (disabledKeys.contains(lower)) return true;
        for (String entry : disabledKeys) {
            if (entry.endsWith("*")) {
                String prefix = entry.substring(0, entry.length() - 1);
                if (!prefix.isEmpty() && lower.startsWith(prefix)) return true;
            } else if (entry.endsWith("_") && lower.startsWith(entry)) {
                return true;
            }
        }
        return false;
    }

    /** Strips accidental {@code %<identifier>_...%} or {@code %rel_<identifier>_...%} wrappers. */
    public String normalizeKeyInput(String rawKey, boolean relational) {
        if (rawKey == null) return "";
        String key = rawKey.trim();
        if (key.length() >= 2 && key.startsWith("%") && key.endsWith("%")) {
            key = key.substring(1, key.length() - 1);
        }
        String id = core.config().placeholderIdentifier();
        String expectedPrefix = (relational ? "rel_" : "") + id + "_";
        if (key.length() > expectedPrefix.length()
                && key.regionMatches(true, 0, expectedPrefix, 0, expectedPrefix.length())) {
            key = key.substring(expectedPrefix.length());
        }
        return key;
    }

    public PlaceholderContext buildTargetContext(CommandSender sender, String targetName, String key) {
        if (targetName != null && !targetName.isBlank()) {
            Player online = Bukkit.getPlayerExact(targetName);
            if (online != null) {
                String locale = AddonMessages.resolveLocale(core, online);
                return PlaceholderContext.ofOnline(new BukkitPlayerAdapter(online), locale, key);
            }
            OfflinePlayer offline = resolveOfflineOrOnlinePlayer(targetName);
            if (offline != null) {
                String locale = AddonMessages.resolveLocale(core, sender);
                return PlaceholderContext.ofOffline(offline.getUniqueId(), offline.getName(), locale, key);
            }
            AddonMessages.send(core, sender, "parse.player-not-found", Map.of("player", targetName));
            return null;
        }
        if (sender instanceof Player player) {
            String locale = AddonMessages.resolveLocale(core, player);
            return PlaceholderContext.ofOnline(new BukkitPlayerAdapter(player), locale, key);
        }
        String locale = AddonMessages.resolveLocale(core, sender);
        return PlaceholderContext.anonymous(locale, key);
    }

    public OfflinePlayer resolveOfflineOrOnlinePlayer(String nameOrUuid) {
        if (nameOrUuid == null || nameOrUuid.isBlank()) return null;
        Player online = Bukkit.getPlayerExact(nameOrUuid);
        if (online != null) return online;
        try {
            UUID uuid = UUID.fromString(nameOrUuid);
            Player byId = Bukkit.getPlayer(uuid);
            return byId != null ? byId : Bukkit.getOfflinePlayer(uuid);
        } catch (IllegalArgumentException ignored) {
            // Try Paper's cached offline lookup (non-blocking)
        }
        if (PAPER_OFFLINE_CACHED != null) {
            try {
                Object result = PAPER_OFFLINE_CACHED.invoke(null, nameOrUuid);
                if (result instanceof OfflinePlayer offline) return offline;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Not found
            }
        }
        return null;
    }

    public BlockingSuggestionProvider.Strings<CommandSender> moduleIdSuggestions(Boolean onlyEnabled) {
        return (context, input) -> {
            List<String> matching = new ArrayList<>();
            List<String> all = new ArrayList<>();
            for (String id : core.moduleController().allModules().keySet()) {
                all.add(id);
                if (onlyEnabled == null || core.moduleController().isModuleEnabled(id) == onlyEnabled) {
                    matching.add(id);
                }
            }
            return matching.isEmpty() ? all : matching;
        };
    }

    public BlockingSuggestionProvider.Strings<CommandSender> moduleEnabledKeySuggestions() {
        return (context, input) -> {
            String id = context.getOrDefault("id", "");
            PlaceholderModule module = core.moduleController().allModules().get(id.toLowerCase(Locale.ROOT));
            if (module == null) return List.of();
            Set<String> disabled = core.placeholdersConfig().disabledPlaceholders(module.id());
            Set<String> out = new LinkedHashSet<>();
            for (String k : module.exactKeys()) {
                if (!isDisabledBySet(k, disabled)) out.add(k);
            }
            for (String p : module.keyPrefixes()) {
                if (!isDisabledBySet(p, disabled)) out.add(p);
            }
            for (String k : module.relationalKeys()) {
                if (!isDisabledBySet(k, disabled)) out.add(k);
            }
            return new ArrayList<>(out);
        };
    }

    public BlockingSuggestionProvider.Strings<CommandSender> moduleDisabledKeySuggestions() {
        return (context, input) -> {
            String id = context.getOrDefault("id", "");
            if (id.isBlank()) return List.of();
            return new ArrayList<>(core.placeholdersConfig().disabledPlaceholders(id.toLowerCase(Locale.ROOT)));
        };
    }

    public BlockingSuggestionProvider.Strings<CommandSender> modulePropertyValueSuggestions() {
        return (context, input) -> {
            String prop = context.getOrDefault("property", "").toLowerCase(Locale.ROOT);
            return switch (prop) {
                case "parse-papi" -> List.of("true", "false");
                case "ttl", "cache-ttl-ms" -> List.of("0", "500", "1000", "5000", "30000");
                case "permission", "viewer-permission", "no-permission-value" -> List.of("none", "clear");
                default -> List.of();
            };
        };
    }

    public BlockingSuggestionProvider.Strings<CommandSender> extensionIdSuggestions() {
        return (context, input) -> core.extensionManager().extensions().stream()
                .map(ExtensionInfo::id)
                .toList();
    }

    public BlockingSuggestionProvider.Strings<CommandSender> integrationTargetSuggestions(Boolean onlyEnabled) {
        return (context, input) -> {
            IntegrationsConfig cfg = core.integrations();
            List<String> matching = new ArrayList<>();
            List<String> all = new ArrayList<>();
            for (String target : IntegrationsConfigWriter.FLECTONEPULSE_TARGETS) {
                all.add(target);
                if (onlyEnabled == null || isFpTargetEnabled(cfg, target) == onlyEnabled) {
                    matching.add(target);
                }
            }
            for (String id : core.integrationRegistry().all().keySet()) {
                all.add(id);
                if (onlyEnabled == null || cfg.isExternalEnabled(id) == onlyEnabled) {
                    matching.add(id);
                }
            }
            return matching.isEmpty() ? all : matching;
        };
    }

    private static boolean isFpTargetEnabled(IntegrationsConfig cfg, String target) {
        return switch (target) {
            case "flectonepulse" -> cfg.flectonePulseEnabled();
            case "flectonepulse.colors" -> cfg.flectonePulseColors();
            case "flectonepulse.message-dispatch" -> cfg.flectonePulseMessageDispatch();
            case "flectonepulse.lifecycle-sync" -> cfg.flectonePulseLifecycleSync();
            case "flectonepulse.native-tags" -> cfg.flectonePulseNativeTags();
            default -> true;
        };
    }

    public BlockingSuggestionProvider.Strings<CommandSender> placeholderKeySuggestions() {
        return (context, input) -> {
            Set<String> keys = new LinkedHashSet<>();
            for (PlaceholderModule module : core.moduleController().allModules().values()) {
                if (!core.moduleController().isModuleEnabled(module.id())) continue;
                Set<String> disabled = core.placeholdersConfig().disabledPlaceholders(module.id());
                for (String key : module.exactKeys()) {
                    if (!isDisabledBySet(key, disabled)) keys.add(key);
                }
                for (String prefix : module.keyPrefixes()) {
                    if (!isDisabledBySet(prefix, disabled)) keys.add(prefix);
                }
            }
            return new ArrayList<>(keys);
        };
    }

    /** Includes disabled modules/keys so admins can trace why a placeholder is disabled. */
    public BlockingSuggestionProvider.Strings<CommandSender> allPlaceholderKeySuggestions() {
        return (context, input) -> {
            Set<String> keys = new LinkedHashSet<>();
            for (PlaceholderModule module : core.moduleController().allModules().values()) {
                keys.addAll(module.exactKeys());
                keys.addAll(module.keyPrefixes());
            }
            return new ArrayList<>(keys);
        };
    }

    public BlockingSuggestionProvider.Strings<CommandSender> relationalKeySuggestions() {
        return (context, input) -> {
            Set<String> keys = new LinkedHashSet<>();
            for (PlaceholderModule module : core.moduleController().allModules().values()) {
                if (!core.moduleController().isModuleEnabled(module.id())) continue;
                Set<String> disabled = core.placeholdersConfig().disabledPlaceholders(module.id());
                for (String key : module.relationalKeys()) {
                    if (!isDisabledBySet(key, disabled)) keys.add(key);
                }
                for (String prefix : module.relationalPrefixes()) {
                    if (!isDisabledBySet(prefix, disabled)) keys.add(prefix);
                }
            }
            return new ArrayList<>(keys);
        };
    }

    public BlockingSuggestionProvider.Strings<CommandSender> modulePropertySuggestions() {
        return (context, input) -> List.of("ttl", "parse-papi", "permission", "viewer-permission", "no-permission-value");
    }

    public BlockingSuggestionProvider.Strings<CommandSender> staticKeySuggestions() {
        return (context, input) -> {
            ConfigView entries = core.placeholdersConfig().moduleSection("static").getSection("entries");
            return entries != null ? new ArrayList<>(entries.keys()) : List.of();
        };
    }

    public BlockingSuggestionProvider.Strings<CommandSender> proxyAliasSuggestions() {
        return (context, input) -> {
            ConfigView entries = core.placeholdersConfig().moduleSection("proxy").getSection("entries");
            return entries != null ? new ArrayList<>(entries.keys()) : List.of();
        };
    }

    public BlockingSuggestionProvider.Strings<CommandSender> globalVarSuggestions() {
        return (context, input) -> new ArrayList<>(core.variableStore().listGlobal().keySet());
    }

    public BlockingSuggestionProvider.Strings<CommandSender> playerVarKeySuggestions() {
        return (context, input) -> {
            String targetName = context.getOrDefault("target", "");
            OfflinePlayer target = resolveOfflineOrOnlinePlayer(targetName);
            if (target == null) return List.of();
            return new ArrayList<>(core.variableStore().listPlayer(target.getUniqueId()).keySet());
        };
    }

    public BlockingSuggestionProvider.Strings<CommandSender> ttlSuggestions() {
        return (context, input) -> List.of("30s", "5m", "1h", "1d", "none");
    }

    public BlockingSuggestionProvider.Strings<CommandSender> deltaSuggestions() {
        return (context, input) -> List.of("1", "-1", "5", "10");
    }

    public static boolean isTemplateKey(String key) {
        return key != null && (key.indexOf('<') >= 0 || key.indexOf('>') >= 0);
    }

    public static String suggestKeyPrefix(String key) {
        if (key == null) return "";
        int idx = key.indexOf('<');
        return idx > 0 ? key.substring(0, idx) : key;
    }

    public BlockingSuggestionProvider.Strings<CommandSender> searchQuerySuggestions() {
        return (context, input) -> {
            Set<String> out = new LinkedHashSet<>();
            out.addAll(core.moduleController().allModules().keySet());
            out.addAll(List.of("tps", "ping", "fp_", "lp_", "vault_", "stat_", "var_", "pvar_", "color_", "format_"));
            return new ArrayList<>(out);
        };
    }

    public BlockingSuggestionProvider.Strings<CommandSender> watchExprSuggestions() {
        return (context, input) -> {
            Set<String> out = new LinkedHashSet<>();
            out.add("stop");
            out.add("every");
            for (PlaceholderModule module : core.moduleController().allModules().values()) {
                if (!core.moduleController().isModuleEnabled(module.id())) continue;
                Set<String> disabled = core.placeholdersConfig().disabledPlaceholders(module.id());
                for (String key : module.exactKeys()) {
                    if (!isDisabledBySet(key, disabled)) out.add(key);
                }
                for (String prefix : module.keyPrefixes()) {
                    if (!isDisabledBySet(prefix, disabled)) out.add(prefix);
                }
            }
            return new ArrayList<>(out);
        };
    }

    public BlockingSuggestionProvider.Strings<CommandSender> parseTextSuggestions() {
        return (context, input) -> {
            String raw = input != null ? input.remainingInput() : "";
            List<String> out = new ArrayList<>();
            if (raw.isEmpty() || (raw.startsWith("@") && raw.indexOf(' ') < 0)) {
                CommandSender sender = context.sender();
                Player viewer = sender instanceof Player p ? p : null;
                for (Player other : Bukkit.getOnlinePlayers()) {
                    if (viewer == null || viewer.canSee(other)) {
                        out.add("@" + other.getName());
                    }
                }
            }
            if (raw.isEmpty()) {
                String id = core.config().placeholderIdentifier();
                out.add("<" + id + ":server_tps>");
                out.add("%" + id + "_server_tps%");
            }
            return out;
        };
    }

    public BlockingSuggestionProvider.Strings<CommandSender> onlinePlayerSuggestions() {
        return (context, input) -> {
            CommandSender sender = context.sender();
            Player viewer = sender instanceof Player p ? p : null;
            return Bukkit.getOnlinePlayers().stream()
                    .filter(other -> viewer == null || viewer.canSee(other))
                    .map(Player::getName)
                    .toList();
        };
    }

    private static Method resolveOfflineCachedMethod() {
        try {
            return Bukkit.class.getMethod("getOfflinePlayerIfCached", String.class);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }
}
