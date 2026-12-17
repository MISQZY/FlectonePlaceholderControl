package org.misqzy.flectoneplaceholdercontrol.bukkit.integration;

import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Config;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.value.FColor;
import net.flectone.pulse.model.value.Moderation;
import net.flectone.pulse.model.value.PlayTime;
import net.flectone.pulse.module.command.maintenance.MaintenanceModule;
import net.flectone.pulse.module.message.afk.AfkModule;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.service.ModerationService;
import net.flectone.pulse.service.PlaytimeService;
import net.flectone.pulse.service.SocialService;
import org.misqzy.flectoneplaceholdercontrol.common.config.IntegrationsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.integration.FlectonePulseBridge;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Bukkit implementation of {@link FlectonePulseBridge} backed by FlectonePulse's
 * public API ({@code FileFacade}, {@code SocialService}, {@code ModerationService},
 * {@code PlaytimeService}, {@code MaintenanceModule}, {@code AfkModule},
 * {@code ModuleController}).
 */
@RequiredArgsConstructor
public final class BukkitFlectonePulseBridge implements FlectonePulseBridge {

    private final Supplier<IntegrationsConfig> integrationsSupplier;

    private boolean enabled() {
        IntegrationsConfig cfg = integrationsSupplier.get();
        return cfg != null && cfg.flectonePulseEnabled();
    }

    @Override
    public boolean isReady() {
        return enabled() && FlectonePulseAccess.isReady();
    }

    @Override
    public String serverId() {
        if (!enabled()) return "";
        try {
            return Live.serverId();
        } catch (RuntimeException | LinkageError e) {
            return "";
        }
    }

    @Override
    public Map<Integer, String> defaultColors() {
        return FlectonePulseColorResolver.resolveDefaultColors(integrationsSupplier.get());
    }

    @Override
    public Map<Integer, String> playerColors(UUID playerUuid, ColorScope scope) {
        IntegrationsConfig cfg = integrationsSupplier.get();
        if (cfg == null || !cfg.flectonePulseColors()) return Map.of();
        Map<Integer, String> base = new LinkedHashMap<>(defaultColors());
        if (playerUuid == null || scope == ColorScope.DEFAULT) return base;
        try {
            Live.overlayPlayerColors(base, playerUuid, scope);
        } catch (RuntimeException | LinkageError ignored) {
            // Fall back to default palette
        }
        return base;
    }

    @Override
    public boolean isVanished(UUID playerUuid) {
        if (!enabled() || playerUuid == null) return false;
        try { return Live.isVanished(playerUuid); } catch (RuntimeException | LinkageError e) { return false; }
    }

    @Override
    public boolean isIgnored(UUID viewerUuid, UUID targetUuid) {
        if (!enabled() || viewerUuid == null || targetUuid == null) return false;
        try { return Live.isIgnored(viewerUuid, targetUuid); } catch (RuntimeException | LinkageError e) { return false; }
    }

    @Override
    public boolean canSeeVanished(UUID viewerUuid, UUID targetUuid) {
        if (!enabled() || viewerUuid == null || targetUuid == null) return true;
        try { return Live.canSeeVanished(viewerUuid, targetUuid); } catch (RuntimeException | LinkageError e) { return true; }
    }

    @Override
    public ModerationEntry activeMute(UUID playerUuid) {
        if (!enabled() || playerUuid == null) return ModerationEntry.NONE;
        try { return Live.activeModeration(playerUuid, Moderation.Type.MUTE); } catch (RuntimeException | LinkageError e) { return ModerationEntry.NONE; }
    }

    @Override
    public ModerationEntry activeBan(UUID playerUuid) {
        if (!enabled() || playerUuid == null) return ModerationEntry.NONE;
        try { return Live.activeModeration(playerUuid, Moderation.Type.BAN); } catch (RuntimeException | LinkageError e) { return ModerationEntry.NONE; }
    }

    @Override
    public int activeWarnCount(UUID playerUuid) {
        if (!enabled() || playerUuid == null) return 0;
        try { return Live.activeWarnCount(playerUuid); } catch (RuntimeException | LinkageError e) { return 0; }
    }

    @Override
    public String lastWarnReason(UUID playerUuid) {
        if (!enabled() || playerUuid == null) return "";
        try { return Live.lastWarnReason(playerUuid); } catch (RuntimeException | LinkageError e) { return ""; }
    }

    @Override
    public int mailCount(UUID playerUuid) {
        if (!enabled() || playerUuid == null) return 0;
        try { return Live.mailCount(playerUuid); } catch (RuntimeException | LinkageError e) { return 0; }
    }

    @Override
    public int ignoreCount(UUID playerUuid) {
        if (!enabled() || playerUuid == null) return 0;
        try { return Live.ignoreCount(playerUuid); } catch (RuntimeException | LinkageError e) { return 0; }
    }

    @Override
    public String nickname(UUID playerUuid) {
        if (!enabled() || playerUuid == null) return "";
        try { return Live.setting(playerUuid, SettingText.NICKNAME); } catch (RuntimeException | LinkageError e) { return ""; }
    }

    @Override
    public String chatName(UUID playerUuid) {
        if (!enabled() || playerUuid == null) return "default";
        try {
            String v = Live.setting(playerUuid, SettingText.CHAT_NAME);
            return v.isEmpty() ? "default" : v;
        } catch (RuntimeException | LinkageError e) {
            return "default";
        }
    }

    @Override
    public String fpLocale(UUID playerUuid) {
        if (!enabled() || playerUuid == null) return "";
        try { return Live.setting(playerUuid, SettingText.LOCALE); } catch (RuntimeException | LinkageError e) { return ""; }
    }

    @Override
    public boolean isAfk(UUID playerUuid) {
        if (!enabled() || playerUuid == null) return false;
        try { return Live.isAfk(playerUuid); } catch (RuntimeException | LinkageError e) { return false; }
    }

    @Override
    public boolean isStream(UUID playerUuid) {
        if (!enabled() || playerUuid == null) return false;
        try { return Live.isStream(playerUuid); } catch (RuntimeException | LinkageError e) { return false; }
    }

    @Override
    public PlaytimeEntry playtime(UUID playerUuid) {
        if (!enabled() || playerUuid == null) return PlaytimeEntry.EMPTY;
        try { return Live.playtime(playerUuid); } catch (RuntimeException | LinkageError e) { return PlaytimeEntry.EMPTY; }
    }

    @Override
    public Optional<Long> topOnlineMillis(int positionOneBased) {
        if (!enabled() || positionOneBased < 1) return Optional.empty();
        try { return Live.topOnlineMillis(positionOneBased); } catch (RuntimeException | LinkageError e) { return Optional.empty(); }
    }

    @Override
    public Optional<String> topOnlineName(int positionOneBased) {
        if (!enabled() || positionOneBased < 1) return Optional.empty();
        try { return Live.topOnlineName(positionOneBased); } catch (RuntimeException | LinkageError e) { return Optional.empty(); }
    }

    @Override
    public boolean isMaintenance() {
        if (!enabled()) return false;
        try { return Live.isMaintenance(); } catch (RuntimeException | LinkageError e) { return false; }
    }

    @Override
    public boolean isFpModuleEnabled(String moduleName) {
        if (!enabled() || moduleName == null || moduleName.isBlank()) return false;
        try { return Live.isFpModuleEnabled(moduleName); } catch (RuntimeException | LinkageError e) { return false; }
    }

    @Override
    public int visibleOnlineCount() {
        if (!enabled()) return 0;
        try { return Live.visibleOnlineCount(); } catch (RuntimeException | LinkageError e) { return 0; }
    }

    private static final class Live {
        private Live() {}

        static String serverId() {
            FileFacade facade = FlectonePulseAccess.tryGet(FileFacade.class);
            if (facade == null) return "";
            Config config = facade.config();
            return config != null && config.server() != null ? config.server() : "";
        }

        static void overlayPlayerColors(Map<Integer, String> target, UUID playerUuid, ColorScope scope) {
            FPlayer fPlayer = lookupPlayer(playerUuid);
            SocialService socialService = FlectonePulseAccess.tryGet(SocialService.class);
            if (fPlayer == null || socialService == null) return;

            switch (scope) {
                case SEE -> putNonNull(target, socialService.loadColors(fPlayer, FColor.Type.SEE));
                case OUT -> putNonNull(target, socialService.loadColors(fPlayer, FColor.Type.OUT));
                case MERGED -> {
                    putNonNull(target, socialService.loadColors(fPlayer, FColor.Type.SEE));
                    putNonNull(target, socialService.loadColors(fPlayer, FColor.Type.OUT));
                }
                case DEFAULT -> {}
            }
        }

        static boolean isVanished(UUID playerUuid) {
            FPlayer fPlayer = lookupPlayer(playerUuid);
            SocialService social = FlectonePulseAccess.tryGet(SocialService.class);
            return fPlayer != null && social != null && social.isVanished(fPlayer);
        }

        static boolean isIgnored(UUID viewerUuid, UUID targetUuid) {
            FPlayer viewer = lookupPlayer(viewerUuid);
            FPlayer target = lookupPlayer(targetUuid);
            SocialService social = FlectonePulseAccess.tryGet(SocialService.class);
            return viewer != null && target != null && social != null && social.isIgnored(viewer, target);
        }

        static boolean canSeeVanished(UUID viewerUuid, UUID targetUuid) {
            FPlayer viewer = lookupPlayer(viewerUuid);
            FPlayer target = lookupPlayer(targetUuid);
            SocialService social = FlectonePulseAccess.tryGet(SocialService.class);
            return viewer == null || target == null || social == null || social.canSeeVanished(viewer, target);
        }

        static ModerationEntry activeModeration(UUID playerUuid, Moderation.Type type) {
            FPlayer fPlayer = lookupPlayer(playerUuid);
            ModerationService modService = FlectonePulseAccess.tryGet(ModerationService.class);
            FPlayerService playerService = FlectonePulseAccess.tryGet(FPlayerService.class);
            if (fPlayer == null || modService == null) return ModerationEntry.NONE;

            Optional<Moderation> opt = modService.getValid(fPlayer, type);
            if (opt.isEmpty()) return ModerationEntry.NONE;

            Moderation mod = opt.get();
            if (!mod.isActive()) return ModerationEntry.NONE;

            String moderatorName = "";
            if (playerService != null) {
                FPlayer moderator = playerService.getFPlayer(mod.moderator());
                if (moderator != null && moderator.name() != null) moderatorName = moderator.name();
            }
            return new ModerationEntry(
                    true,
                    mod.isPermanent(),
                    mod.isPermanent() ? -1L : Math.max(0L, mod.getRemainingTime()),
                    mod.reason() != null ? mod.reason() : "",
                    moderatorName
            );
        }

        static int activeWarnCount(UUID playerUuid) {
            FPlayer fPlayer = lookupPlayer(playerUuid);
            ModerationService modService = FlectonePulseAccess.tryGet(ModerationService.class);
            if (fPlayer == null || modService == null) return 0;
            try {
                return modService.getTotalValidCount(fPlayer, Moderation.Type.WARN, modService.getServer(Moderation.Type.WARN));
            } catch (RuntimeException | LinkageError e) {
                List<Moderation> warns = modService.getValid(fPlayer, Moderation.Type.WARN, 100, 0);
                return warns != null ? warns.size() : 0;
            }
        }

        static String lastWarnReason(UUID playerUuid) {
            FPlayer fPlayer = lookupPlayer(playerUuid);
            ModerationService modService = FlectonePulseAccess.tryGet(ModerationService.class);
            if (fPlayer == null || modService == null) return "";
            List<Moderation> warns = modService.getValid(fPlayer, Moderation.Type.WARN, 1, 0);
            if (warns == null || warns.isEmpty() || warns.getFirst().reason() == null) return "";
            return warns.getFirst().reason();
        }

        static int mailCount(UUID playerUuid) {
            FPlayer fPlayer = lookupPlayer(playerUuid);
            SocialService social = FlectonePulseAccess.tryGet(SocialService.class);
            if (fPlayer == null || social == null) return 0;
            var mails = social.getReceiverMails(fPlayer);
            return mails != null ? mails.size() : 0;
        }

        static int ignoreCount(UUID playerUuid) {
            FPlayer fPlayer = lookupPlayer(playerUuid);
            SocialService social = FlectonePulseAccess.tryGet(SocialService.class);
            if (fPlayer == null || social == null) return 0;
            var ignores = social.loadIgnores(fPlayer);
            return ignores != null ? ignores.size() : 0;
        }

        static String setting(UUID playerUuid, SettingText setting) {
            FPlayer fPlayer = lookupPlayer(playerUuid);
            SocialService social = FlectonePulseAccess.tryGet(SocialService.class);
            if (fPlayer == null || social == null) return "";
            String value = social.getSetting(fPlayer, setting);
            return value != null ? value : "";
        }

        static boolean isAfk(UUID playerUuid) {
            FPlayer fPlayer = lookupPlayer(playerUuid);
            AfkModule afk = FlectonePulseAccess.tryGet(AfkModule.class);
            if (fPlayer == null || afk == null) return false;
            return afk.getAfkDuration(fPlayer) > 0;
        }

        static boolean isStream(UUID playerUuid) {
            FPlayer fPlayer = lookupPlayer(playerUuid);
            SocialService social = FlectonePulseAccess.tryGet(SocialService.class);
            if (fPlayer == null || social == null) return false;
            try {
                if (social.isSetting(fPlayer, ModuleName.COMMAND_STREAM)) return true;
            } catch (RuntimeException | LinkageError ignored) {
                // Fall back to STREAM_PREFIX check below
            }
            String prefix = social.getSetting(fPlayer, SettingText.STREAM_PREFIX);
            return prefix != null && !prefix.isEmpty();
        }

        static PlaytimeEntry playtime(UUID playerUuid) {
            FPlayer fPlayer = lookupPlayer(playerUuid);
            PlaytimeService service = FlectonePulseAccess.tryGet(PlaytimeService.class);
            if (fPlayer == null || service == null) return PlaytimeEntry.EMPTY;
            PlayTime pt = service.getPlayTime(fPlayer);
            if (pt == null) return PlaytimeEntry.EMPTY;
            return new PlaytimeEntry(pt.first(), pt.last(), pt.total(), pt.sessions());
        }

        static Optional<Long> topOnlineMillis(int positionOneBased) {
            PlaytimeService service = FlectonePulseAccess.tryGet(PlaytimeService.class);
            if (service == null) return Optional.empty();
            List<PlayTime> top = service.getAllPlayTimes(1, positionOneBased - 1);
            if (top == null || top.isEmpty()) return Optional.empty();
            return Optional.of(top.getFirst().total());
        }

        static Optional<String> topOnlineName(int positionOneBased) {
            PlaytimeService service = FlectonePulseAccess.tryGet(PlaytimeService.class);
            FPlayerService playerService = FlectonePulseAccess.tryGet(FPlayerService.class);
            if (service == null || playerService == null) return Optional.empty();
            List<PlayTime> top = service.getAllPlayTimes(1, positionOneBased - 1);
            if (top == null || top.isEmpty()) return Optional.empty();
            FPlayer fp = playerService.getFPlayer(top.getFirst().playerId());
            if (fp == null || fp.isUnknown() || fp.name() == null || fp.name().isBlank()) return Optional.empty();
            return Optional.of(fp.name());
        }

        static boolean isMaintenance() {
            MaintenanceModule maintenance = FlectonePulseAccess.tryGet(MaintenanceModule.class);
            return maintenance != null && maintenance.isTurnedOn();
        }

        static boolean isFpModuleEnabled(String rawName) {
            ModuleController controller = FlectonePulseAccess.tryGet(ModuleController.class);
            if (controller == null) return false;
            try {
                String normalized = rawName.trim().replace('-', '_').toUpperCase(Locale.ROOT);
                ModuleName name = ModuleName.valueOf(normalized);
                return controller.isEnable(name);
            } catch (IllegalArgumentException e) {
                return false;
            }
        }

        static int visibleOnlineCount() {
            FPlayerService playerService = FlectonePulseAccess.tryGet(FPlayerService.class);
            SocialService social = FlectonePulseAccess.tryGet(SocialService.class);
            if (playerService == null) return 0;
            List<FPlayer> online = playerService.getOnlineFPlayers();
            if (online == null) return 0;
            if (social == null) return online.size();
            int count = 0;
            for (FPlayer p : online) {
                if (!social.isVanished(p)) count++;
            }
            return count;
        }

        private static FPlayer lookupPlayer(UUID uuid) {
            FPlayerService playerService = FlectonePulseAccess.tryGet(FPlayerService.class);
            if (playerService == null) return null;
            FPlayer fPlayer = playerService.getFPlayer(uuid);
            return fPlayer != null && !fPlayer.isUnknown() ? fPlayer : null;
        }

        private static void putNonNull(Map<Integer, String> target, Map<Integer, String> source) {
            if (source != null) target.putAll(source);
        }
    }
}
