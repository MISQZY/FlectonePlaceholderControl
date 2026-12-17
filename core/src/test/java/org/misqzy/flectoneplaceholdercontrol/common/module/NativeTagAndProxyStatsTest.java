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
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

final class NativeTagAndProxyStatsTest {

    @Test
    void processesNativeTagsAndRespectsEscapes() {
        String result = NativeTagProcessor.process(
                "Hi <fpc:server_name>, rel=<rel_fpc:fp_ignored>, escaped=\\<fpc:server_name>, unknown=<fpc:missing>, other=<gold>x</gold>",
                "fpc",
                key -> "server_name".equals(key) ? "Flectone" : null,
                key -> "fp_ignored".equals(key) ? "true" : null
        );
        assertEquals("Hi Flectone, rel=true, escaped=\\<fpc:server_name>, unknown=<fpc:missing>, other=<gold>x</gold>", result);
    }

    @Test
    void processesNestedNativeAndPlatformTagsSafely() {
        String nestedFpc = NativeTagProcessor.process(
                "Hello <fpc:format_upper_<fpc:player_world>> and <fpc:format_upper_<display_name>>!",
                "fpc",
                key -> switch (key) {
                    case "player_world" -> "nether";
                    case "format_upper_nether" -> "NETHER";
                    case "format_upper_<display_name>" -> "MISQZY";
                    default -> null;
                },
                null
        );
        assertEquals("Hello NETHER and MISQZY!", nestedFpc);

        // Unclosed outer <fpc: must still allow inner <fpc:ok> to resolve in linear time.
        String unbalanced = NativeTagProcessor.process("<fpc:broken <fpc:ok>", "fpc", k -> "ok".equals(k) ? "YES" : null, null);
        assertEquals("<fpc:broken YES", unbalanced);
    }

    @Test
    void resolvesNestedPlatformNativeAndBracketPlaceholdersInsideFormatModule() {
        NestedPlaceholderParser parser = new NestedPlaceholderParser() {
            @Override
            public String parse(PlatformPlayer player, UUID offlineUuid, String text) {
                return text.replace("%ext_name%", player != null ? player.name() : "");
            }

            @Override
            public String parsePlatformTags(PlatformPlayer player, PlatformPlayer viewer, UUID offlineUuid, String text) {
                return text.replace("<display_name>", player != null ? player.displayName() : "");
            }
        };

        FlectonePlaceholderCore core = FlectonePlaceholderCore.bootstrap(
                TEST_PLATFORM,
                new AbstractModule() {
                    @Override
                    protected void configure() {
                        bind(Scheduler.class).toInstance(NOOP_SCHEDULER);
                        bind(PlayerLookup.class).toInstance(new PlayerLookup() {
                            @Override public PlatformPlayer findOnline(UUID uuid) { return null; }
                            @Override public PlatformPlayer findOnlineByName(String name) { return null; }
                        });
                        bind(FlectonePulseBridge.class).toInstance(FlectonePulseBridge.NO_OP);
                        bind(LuckPermsBridge.class).toInstance(LuckPermsBridge.NO_OP);
                        bind(VaultBridge.class).toInstance(VaultBridge.NO_OP);
                        bind(MiniPlaceholdersBridge.class).toInstance(MiniPlaceholdersBridge.NO_OP);
                        bind(NestedPlaceholderParser.class).toInstance(parser);
                    }
                },
                new ConfigBundle(
                        parseYaml("version: '0.1.0'\nlocale: ru\nextensions:\n  enabled: false\n"),
                        parseYaml("""
                                enabled: true
                                modules:
                                  format:
                                    enabled: true
                                  player:
                                    enabled: true
                                """),
                        parseYaml("enabled: true\n"),
                        Map.of("en", ConfigView.EMPTY, "ru", ConfigView.EMPTY),
                        Map::of
                )
        );

        assertFalse(core.config().localeByPlayer());
        assertEquals("ru", core.config().locale());

        PlatformPlayer alice = new PermPlayer(UUID.randomUUID(), "alice", Set.of());
        PlaceholderModuleController ctrl = core.moduleController();

        assertEquals("ALICE", ctrl.resolve("format_upper_<display_name>", PlaceholderContext.ofOnline(alice, "ru", "format_upper_<display_name>")));
        assertEquals("ALICE", ctrl.resolve("format_upper_<fpc:player_name>", PlaceholderContext.ofOnline(alice, "ru", "format_upper_<fpc:player_name>")));
        assertEquals("ALICE", ctrl.resolve("format_upper_{ext_name}", PlaceholderContext.ofOnline(alice, "ru", "format_upper_{ext_name}")));
        assertEquals("alice", ctrl.resolve("format_fallback_Guest_<display_name>", PlaceholderContext.ofOnline(alice, "ru", "format_fallback_Guest_<display_name>")));
        assertEquals("\\<red>hi\\</red>", ctrl.resolve("format_escape_<red>hi</red>", PlaceholderContext.ofOnline(alice, "ru", "format_escape_<red>hi</red>")));
        assertEquals("alice", ctrl.resolve("player_display_name", PlaceholderContext.ofOnline(alice, "ru", "player_display_name")));

        core.shutdown();
    }

    @Test
    void enforcesModulePermissionsProxyAliasesAndTracksProfilerMetrics() {
        NestedPlaceholderParser parser = (player, uuid, text) -> text
                .replace("%ext_bal%", "$1,250")
                .replace("%ext_empty%", "");

        FlectonePlaceholderCore core = FlectonePlaceholderCore.bootstrap(
                TEST_PLATFORM,
                new AbstractModule() {
                    @Override
                    protected void configure() {
                        bind(Scheduler.class).toInstance(NOOP_SCHEDULER);
                        bind(PlayerLookup.class).toInstance(new PlayerLookup() {
                            @Override public PlatformPlayer findOnline(UUID uuid) { return null; }
                            @Override public PlatformPlayer findOnlineByName(String name) { return null; }
                        });
                        bind(FlectonePulseBridge.class).toInstance(FlectonePulseBridge.NO_OP);
                        bind(LuckPermsBridge.class).toInstance(LuckPermsBridge.NO_OP);
                        bind(VaultBridge.class).toInstance(VaultBridge.NO_OP);
                        bind(MiniPlaceholdersBridge.class).toInstance(MiniPlaceholdersBridge.NO_OP);
                        bind(NestedPlaceholderParser.class).toInstance(parser);
                    }
                },
                new ConfigBundle(
                        parseYaml("version: '0.1.0'\nlocale: en\nextensions:\n  enabled: false\n"),
                        parseYaml("""
                                enabled: true
                                modules:
                                  static:
                                    enabled: true
                                    cache-ttl-ms: 5000
                                    permission: 'fpc.vip'
                                    no-permission-value: 'LOCKED'
                                    entries:
                                      secret: 'TOP_SECRET'
                                  proxy:
                                    enabled: true
                                    cache-ttl-ms: 5000
                                    entries:
                                      bal:
                                        target: '%ext_bal%'
                                        fallback: '0'
                                      empty_alias:
                                        target: '%ext_empty%'
                                        fallback: 'N/A'
                                      unresolved_alias:
                                        target: '%ext_missing%'
                                        fallback: 'FALLBACK'
                                      vip_bal:
                                        target: '%ext_bal%'
                                        fallback: '0'
                                        permission: 'fpc.vip'
                                        no-permission-value: 'HIDDEN'
                                """),
                        parseYaml("enabled: true\n"),
                        Map.of("en", ConfigView.EMPTY),
                        Map::of
                )
        );

        PlatformPlayer vip = new PermPlayer(UUID.randomUUID(), "Vip", Set.of("fpc.vip"));
        PlatformPlayer guest = new PermPlayer(UUID.randomUUID(), "Guest", Set.of());
        PlaceholderModuleController ctrl = core.moduleController();

        // Module-level permission check
        assertEquals("TOP_SECRET", ctrl.resolve("secret", PlaceholderContext.ofOnline(vip, "en", "secret")));
        assertEquals("TOP_SECRET", ctrl.resolve("secret", PlaceholderContext.ofOnline(vip, "en", "secret"))); // cache hit
        assertEquals("LOCKED", ctrl.resolve("secret", PlaceholderContext.ofOnline(guest, "en", "secret")));

        // Proxy/alias module with fallback & per-alias permission
        assertEquals("$1,250", ctrl.resolve("bal", PlaceholderContext.ofOnline(guest, "en", "bal")));
        assertEquals("N/A", ctrl.resolve("empty_alias", PlaceholderContext.ofOnline(guest, "en", "empty_alias")));
        assertEquals("FALLBACK", ctrl.resolve("unresolved_alias", PlaceholderContext.ofOnline(guest, "en", "unresolved_alias")));
        assertEquals("HIDDEN", ctrl.resolve("vip_bal", PlaceholderContext.ofOnline(guest, "en", "vip_bal")));
        assertEquals("$1,250", ctrl.resolve("vip_bal", PlaceholderContext.ofOnline(vip, "en", "vip_bal")));

        // Profiler metrics verification
        ModuleMetrics.Snapshot staticStats = ctrl.metricsOf("static");
        assertEquals(3L, staticStats.calls());
        assertEquals(1L, staticStats.cacheHits());
        assertEquals(0L, staticStats.errors());
        assertTrue(staticStats.hitRatePercent() > 30.0);

        ctrl.resetMetrics();
        assertEquals(0L, ctrl.metricsOf("static").calls());

        core.shutdown();
    }

    private static ConfigView parseYaml(String yaml) {
        Object loaded = new Yaml().load(yaml);
        return new YamlConfigView(loaded instanceof Map<?, ?> map ? map : Map.of());
    }

    private record PermPlayer(UUID uuid, String name, Set<String> perms) implements PlatformPlayer {
        @Override public String locale() { return "en_us"; }
        @Override public boolean isOnline() { return true; }
        @Override public boolean hasPermission(String permission) { return perms.contains(permission); }
    }

    private static final Scheduler NOOP_SCHEDULER = new Scheduler() {
        @Override public void runAsync(Runnable task) { task.run(); }
        @Override public void runSync(Runnable task) { task.run(); }
        @Override public ScheduledTask runSyncTimer(Runnable task, long delayMillis, long periodMillis) { return () -> {}; }
    };

    private static final Platform TEST_PLATFORM = new Platform() {
        @Override public String name() { return "Test"; }
        @Override public File dataFolder() { return new File("."); }
        @Override public Logger logger() { return Logger.getLogger("NativeTagTest"); }
        @Override public Scheduler scheduler() { return NOOP_SCHEDULER; }
        @Override public boolean isPluginEnabled(String pluginName) { return false; }
    };
}
