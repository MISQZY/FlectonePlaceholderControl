package org.misqzy.flectoneplaceholdercontrol.common.module;

import com.google.inject.AbstractModule;
import org.junit.jupiter.api.Test;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigBundle;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.config.YamlConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.integration.FlectonePulseBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.LuckPermsBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.MiniPlaceholdersBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.VaultBridge;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlatformPlayer;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlayerLookup;
import org.misqzy.flectoneplaceholdercontrol.common.platform.ScheduledTask;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Scheduler;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

final class FlectonePulseModulesTest {

    @Test
    void resolvesModerationSocialPlaytimeAndStatusModules() {
        UUID playerId = UUID.randomUUID();
        FlectonePulseBridge bridge = new FlectonePulseBridge() {
            @Override public boolean isReady() { return true; }
            @Override public String serverId() { return "main"; }
            @Override public Map<Integer, String> defaultColors() { return Map.of(); }

            @Override public ModerationEntry activeMute(UUID uuid) {
                return new ModerationEntry(true, false, 3_665_000L, "Spam", "Admin");
            }
            @Override public ModerationEntry activeBan(UUID uuid) {
                return new ModerationEntry(true, true, -1L, "Griefing", "Owner");
            }
            @Override public int activeWarnCount(UUID uuid) { return 2; }
            @Override public String lastWarnReason(UUID uuid) { return "Caps"; }

            @Override public int mailCount(UUID uuid) { return 4; }
            @Override public int ignoreCount(UUID uuid) { return 1; }
            @Override public String nickname(UUID uuid) { return "CoolAlex"; }
            @Override public String chatName(UUID uuid) { return "global"; }
            @Override public String fpLocale(UUID uuid) { return "ru_ru"; }
            @Override public boolean isAfk(UUID uuid) { return true; }
            @Override public boolean isStream(UUID uuid) { return true; }

            @Override public PlaytimeEntry playtime(UUID uuid) {
                return new PlaytimeEntry(1_700_000_000_000L, 1_700_010_000_000L, 7_200_000L, 15);
            }
            @Override public Optional<Long> topOnlineMillis(int pos) {
                return pos == 1 ? Optional.of(90_000_000L) : Optional.empty();
            }

            @Override public boolean isMaintenance() { return true; }
            @Override public boolean isFpModuleEnabled(String name) { return "chat".equalsIgnoreCase(name); }
            @Override public int visibleOnlineCount() { return 18; }
        };

        FlectonePlaceholderCore core = FlectonePlaceholderCore.bootstrap(
                testPlatform(),
                new AbstractModule() {
                    @Override
                    protected void configure() {
                        bind(Scheduler.class).toInstance(NOOP_SCHEDULER);
                        bind(PlayerLookup.class).toInstance(new PlayerLookup() {
                            @Override public PlatformPlayer findOnline(UUID uuid) { return null; }
                            @Override public PlatformPlayer findOnlineByName(String name) { return null; }
                        });
                        bind(FlectonePulseBridge.class).toInstance(bridge);
                        bind(LuckPermsBridge.class).toInstance(LuckPermsBridge.NO_OP);
                        bind(VaultBridge.class).toInstance(VaultBridge.NO_OP);
                        bind(MiniPlaceholdersBridge.class).toInstance(MiniPlaceholdersBridge.NO_OP);
                        bind(NestedPlaceholderParser.class).toInstance(NestedPlaceholderParser.NO_OP);
                    }
                },
                new ConfigBundle(
                        parseYaml("version: '0.1.0'\nlocale: en\nextensions:\n  enabled: false\n"),
                        parseYaml("""
                                enabled: true
                                modules:
                                  fp_moderation:
                                    enabled: true
                                  fp_social:
                                    enabled: true
                                    badges:
                                      afk: '[AFK]'
                                      stream: '[LIVE]'
                                  fp_playtime:
                                    enabled: true
                                    timezone: 'UTC'
                                    date-format: 'yyyy-MM-dd'
                                  fp_status:
                                    enabled: true
                                    maintenance-badge: '[MAINT]'
                                """),
                        parseYaml("enabled: true\nflectonepulse:\n  enabled: true\n"),
                        Map.of(
                                "en", parseYaml("placeholder:\n  permanent: 'Permanent'\ntime:\n  days: 'd'\n  hours: 'h'\n  mins: 'm'\n  seconds: 's'\n"),
                                "ru", parseYaml("placeholder:\n  permanent: 'Навсегда'\ntime:\n  days: 'д'\n  hours: 'ч'\n  mins: 'м'\n  seconds: 'с'\n")
                        ),
                        Map::of
                )
        );

        PlaceholderModuleController ctrl = core.moduleController();
        PlaceholderContext ruCtx = PlaceholderContext.ofOffline(playerId, "Alex", "ru", "");
        PlaceholderContext enCtx = PlaceholderContext.ofOffline(playerId, "Alex", "en", "");

        // Moderation
        assertEquals("true", ctrl.resolve("fp_is_muted", enCtx));
        assertEquals("Spam", ctrl.resolve("fp_mute_reason", enCtx));
        assertEquals("1h 1m 5s", ctrl.resolve("fp_mute_remaining", enCtx));
        assertEquals("Admin", ctrl.resolve("fp_mute_moderator", enCtx));
        assertEquals("Навсегда", ctrl.resolve("fp_ban_remaining", ruCtx));
        assertEquals("2", ctrl.resolve("fp_warns_count", enCtx));
        assertEquals("Caps", ctrl.resolve("fp_last_warn_reason", enCtx));

        // Social
        assertEquals("4", ctrl.resolve("fp_mail_count", enCtx));
        assertEquals("1", ctrl.resolve("fp_ignore_count", enCtx));
        assertEquals("CoolAlex", ctrl.resolve("fp_nickname", enCtx));
        assertEquals("global", ctrl.resolve("fp_chat_name", enCtx));
        assertEquals("ru_ru", ctrl.resolve("fp_locale", enCtx));
        assertEquals("true", ctrl.resolve("fp_is_afk", enCtx));
        assertEquals("[AFK]", ctrl.resolve("fp_afk_badge", enCtx));
        assertEquals("[LIVE]", ctrl.resolve("fp_stream_badge", enCtx));

        // Playtime
        assertEquals("7200", ctrl.resolve("fp_playtime_seconds", enCtx));
        assertEquals("2.0", ctrl.resolve("fp_playtime_hours", enCtx));
        assertEquals("2ч", ctrl.resolve("fp_playtime_formatted", ruCtx));
        assertEquals("15", ctrl.resolve("fp_playtime_sessions", enCtx));
        assertEquals("2023-11-14", ctrl.resolve("fp_first_join", enCtx));
        assertEquals("1d 1h", ctrl.resolve("fp_toponline_time_1", enCtx));

        // Status
        assertEquals("18", ctrl.resolve("fp_online_visible", enCtx));
        assertEquals("true", ctrl.resolve("fp_maintenance", enCtx));
        assertEquals("[MAINT]", ctrl.resolve("fp_maintenance_badge", enCtx));
        assertEquals("true", ctrl.resolve("fp_module_enabled_chat", enCtx));
        assertEquals("false", ctrl.resolve("fp_module_enabled_unknown", enCtx));

        core.shutdown();
    }

    private static ConfigView parseYaml(String yaml) {
        Object loaded = new Yaml().load(yaml);
        return new YamlConfigView(loaded instanceof Map<?, ?> map ? map : Map.of());
    }

    private static Platform testPlatform() {
        return new Platform() {
            @Override public String name() { return "Test"; }
            @Override public File dataFolder() { return new File("."); }
            @Override public Logger logger() { return Logger.getLogger("FpTest"); }
            @Override public Scheduler scheduler() { return NOOP_SCHEDULER; }
            @Override public boolean isPluginEnabled(String pluginName) { return "FlectonePulse".equals(pluginName); }
        };
    }

    private static final Scheduler NOOP_SCHEDULER = new Scheduler() {
        @Override public void runAsync(Runnable task) { task.run(); }
        @Override public void runSync(Runnable task) { task.run(); }
        @Override public ScheduledTask runSyncTimer(Runnable task, long delayMillis, long periodMillis) { return () -> {}; }
    };
}
