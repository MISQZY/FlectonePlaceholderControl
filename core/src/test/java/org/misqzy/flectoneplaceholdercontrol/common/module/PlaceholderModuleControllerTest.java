package org.misqzy.flectoneplaceholdercontrol.common.module;

import com.google.inject.AbstractModule;
import org.junit.jupiter.api.Test;
import org.misqzy.flectoneplaceholdercontrol.api.FlectonePlaceholderControlAPI;
import org.misqzy.flectoneplaceholdercontrol.api.FlectonePlaceholderControlAPIImpl;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

final class PlaceholderModuleControllerTest {

    @Test
    void resolvesStandardRelationalNestedAndDynamicApiModules() {
        UUID alexId = UUID.randomUUID();
        UUID steveId = UUID.randomUUID();

        TestPlatform platform = new TestPlatform(Set.of("FlectonePulse"));
        FlectonePulseBridge bridge = new FlectonePulseBridge() {
            @Override public boolean isReady() { return true; }
            @Override public String serverId() { return "survival-1"; }
            @Override public Map<Integer, String> defaultColors() { return Map.of(1, "<#A6D8FF>"); }
            @Override public Map<Integer, String> playerColors(UUID playerUuid, ColorScope scope) {
                if (scope == ColorScope.SEE) return Map.of(1, "<#00FF00>");
                if (scope == ColorScope.OUT) return Map.of(1, "<#FF0000>");
                return Map.of(1, "<#A6D8FF>");
            }
            @Override public boolean isVanished(UUID playerUuid) { return alexId.equals(playerUuid); }
            @Override public boolean isIgnored(UUID viewerUuid, UUID targetUuid) {
                return steveId.equals(viewerUuid) && alexId.equals(targetUuid);
            }
            @Override public boolean canSeeVanished(UUID viewerUuid, UUID targetUuid) { return false; }
        };

        NestedPlaceholderParser nestedParser = (player, uuid, text) ->
                text.replace("%ext_name%", player != null ? player.name() : "console");

        FlectonePlaceholderCore core = FlectonePlaceholderCore.bootstrap(
                platform,
                testPlatformModule(bridge, nestedParser),
                bundle(
                        """
                        version: '0.1.0'
                        locale: en
                        placeholder:
                          identifier: fpc
                          max-nested-depth: 3
                        """,
                        """
                        enabled: true
                        fallback-value: ''
                        modules:
                          static:
                            enabled: true
                            parse-papi: true
                            disabled-placeholders:
                              - website
                            entries:
                              server_name: 'Hello %ext_name%'
                              website: 'https://flectone.net'
                          conditional:
                            enabled: true
                            entries:
                              staff_badge:
                                permission: 'fpc.staff'
                                require-online: true
                                when-true: '[Staff]'
                                when-false: '[Player]'
                          player:
                            enabled: true
                          server:
                            enabled: true
                            status-label: 'Live'
                            tps-format: '%.1f'
                          flectonepulse:
                            enabled: true
                        """,
                        """
                        enabled: true
                        flectonepulse:
                          enabled: true
                          colors: true
                        """
                )
        );

        PlatformPlayer staff = new FakePlayer(alexId, "Alex", "ru_ru", true, Set.of("fpc.staff"), "world_nether", "CREATIVE");
        PlatformPlayer regular = new FakePlayer(steveId, "Steve", "en_us", true, Set.of(), "world", "SURVIVAL");

        PlaceholderModuleController controller = core.moduleController();
        assertEquals("Hello Alex", controller.resolve("server_name", PlaceholderContext.ofOnline(staff, "ru", "server_name")));
        assertNull(controller.resolve("website", PlaceholderContext.ofOnline(staff, "ru", "website")));
        assertEquals("[Staff]", controller.resolve("staff_badge", PlaceholderContext.ofOnline(staff, "ru", "staff_badge")));
        assertEquals("[Player]", controller.resolve("staff_badge", PlaceholderContext.ofOnline(regular, "en", "staff_badge")));
        assertEquals("В сети", controller.resolve("player_status", PlaceholderContext.ofOnline(staff, "ru", "player_status")));
        assertEquals("world_nether", controller.resolve("player_world", PlaceholderContext.ofOnline(staff, "ru", "player_world")));
        assertEquals("CREATIVE", controller.resolve("player_gamemode", PlaceholderContext.ofOnline(staff, "ru", "player_gamemode")));
        assertEquals("Live", controller.resolve("server_status", PlaceholderContext.anonymous("en", "server_status")));
        assertEquals("19.8", controller.resolve("server_tps", PlaceholderContext.anonymous("en", "server_tps")));

        // FlectonePulse standard + per-player SEE/OUT colors + relational placeholders
        assertEquals("survival-1", controller.resolve("fp_server_id", PlaceholderContext.ofOnline(staff, "en", "fp_server_id")));
        assertEquals("true", controller.resolve("fp_vanished", PlaceholderContext.ofOnline(staff, "en", "fp_vanished")));
        assertEquals("<#00FF00>", controller.resolve("fp_fcolor_see_1", PlaceholderContext.ofOnline(staff, "en", "fp_fcolor_see_1")));
        assertEquals("<#FF0000>", controller.resolve("fp_fcolor_out_1", PlaceholderContext.ofOnline(staff, "en", "fp_fcolor_out_1")));
        assertEquals("true", controller.resolveRelational("fp_ignored", PlaceholderContext.ofRelational(staff, regular, "en", "fp_ignored")));
        assertEquals("false", controller.resolveRelational("fp_can_see", PlaceholderContext.ofRelational(staff, regular, "en", "fp_can_see")));

        // Public service API dynamic module registration & unregistration
        FlectonePlaceholderControlAPI api = new FlectonePlaceholderControlAPIImpl(core);
        AtomicInteger enabledCalls = new AtomicInteger();
        AtomicInteger disabledCalls = new AtomicInteger();
        PlaceholderModule dynamicModule = new PlaceholderModule() {
            @Override public String id() { return "custom_api"; }
            @Override public String descriptionKey() { return "module.description.static"; }
            @Override public Set<String> exactKeys() { return Set.of("api_ping"); }
            @Override public void onEnable() { enabledCalls.incrementAndGet(); }
            @Override public void onDisable() { disabledCalls.incrementAndGet(); }
            @Override public String resolve(String key, PlaceholderContext context) { return "pong"; }
        };

        assertTrue(api.registerModule(dynamicModule));
        assertFalse(api.registerModule(dynamicModule)); // duplicate rejected
        assertEquals(1, enabledCalls.get());
        assertEquals("pong", api.resolve("api_ping", PlaceholderContext.anonymous("en", "api_ping")));
        assertTrue(api.unregisterModule("custom_api"));
        assertEquals(1, disabledCalls.get());
        assertNull(api.resolve("api_ping", PlaceholderContext.anonymous("en", "api_ping")));

        // Disable static module and disable flectonepulse in integrations.yaml on hot reload
        core.reload(bundle(
                """
                version: '0.1.0'
                locale: en
                placeholder:
                  identifier: fpc
                """,
                """
                enabled: true
                modules:
                  static:
                    enabled: false
                  conditional:
                    enabled: true
                  player:
                    enabled: true
                  flectonepulse:
                    enabled: true
                """,
                """
                enabled: true
                flectonepulse:
                  enabled: false
                """
        ));

        assertEquals(ModuleStatus.DISABLED_BY_CONFIG, controller.statusOf("static"));
        assertEquals(ModuleStatus.DISABLED_BY_INTEGRATION, controller.statusOf("flectonepulse"));
        assertEquals(ModuleStatus.ENABLED, controller.statusOf("player"));
        assertNull(controller.resolve("server_name", PlaceholderContext.ofOnline(staff, "en", "server_name")));
        assertNull(controller.resolve("fp_server_id", PlaceholderContext.ofOnline(staff, "en", "fp_server_id")));
        assertNull(controller.resolveRelational("fp_ignored", PlaceholderContext.ofRelational(staff, regular, "en", "fp_ignored")));

        // Master switch off disables everything
        core.reload(bundle(
                "version: '0.1.0'\nlocale: en\n",
                "enabled: false\nmodules:\n  player:\n    enabled: true\n",
                "enabled: true\nflectonepulse:\n  enabled: true\n"
        ));
        assertEquals(ModuleStatus.DISABLED_BY_MASTER, controller.statusOf("player"));
        assertNull(controller.resolve("player_online", PlaceholderContext.ofOnline(staff, "en", "player_online")));

        core.shutdown();
    }

    @Test
    void recursionGuardStopsInfiniteNestedPlaceholders() {
        AtomicInteger parserCalls = new AtomicInteger();
        final FlectonePlaceholderCore[] coreRef = new FlectonePlaceholderCore[1];

        NestedPlaceholderParser recursiveParser = (player, uuid, text) -> {
            parserCalls.incrementAndGet();
            if (text.contains("%fpc_loop%")) {
                String nested = coreRef[0].moduleController().resolve("loop", PlaceholderContext.anonymous("en", "loop"));
                return text.replace("%fpc_loop%", nested != null ? nested : "");
            }
            return text;
        };

        coreRef[0] = FlectonePlaceholderCore.bootstrap(
                new TestPlatform(Set.of()),
                testPlatformModule(FlectonePulseBridge.NO_OP, recursiveParser),
                bundle(
                        "version: '0.1.0'\nlocale: en\nplaceholder:\n  max-nested-depth: 2\n",
                        """
                        enabled: true
                        modules:
                          static:
                            enabled: true
                            parse-papi: true
                            entries:
                              loop: 'X-%fpc_loop%'
                        """,
                        "enabled: true\n"
                )
        );

        String resolved = coreRef[0].moduleController().resolve("loop", PlaceholderContext.anonymous("en", "loop"));
        assertNotNull(resolved);
        assertEquals(2, parserCalls.get(), "Recursion must stop at max-nested-depth=2");
        coreRef[0].shutdown();
    }

    private static AbstractModule testPlatformModule(FlectonePulseBridge bridge, NestedPlaceholderParser nestedParser) {
        return new AbstractModule() {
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
                bind(NestedPlaceholderParser.class).toInstance(nestedParser);
            }
        };
    }

    private static ConfigBundle bundle(String mainYaml, String placeholdersYaml, String integrationsYaml) {
        Map<String, ConfigView> messages = Map.of(
                "en", parseYaml("placeholder:\n  status:\n    online: 'Online'\n    offline: 'Offline'\n"),
                "ru", parseYaml("placeholder:\n  status:\n    online: 'В сети'\n    offline: 'Не в сети'\n")
        );
        return new ConfigBundle(
                parseYaml(mainYaml),
                parseYaml(placeholdersYaml),
                parseYaml(integrationsYaml),
                messages,
                Map::of
        );
    }

    private static ConfigView parseYaml(String yaml) {
        Object loaded = new Yaml().load(yaml);
        return new YamlConfigView(loaded instanceof Map<?, ?> map ? map : Map.of());
    }

    private static final Scheduler NOOP_SCHEDULER = new Scheduler() {
        @Override public void runAsync(Runnable task) { task.run(); }
        @Override public void runSync(Runnable task) { task.run(); }
        @Override public ScheduledTask runSyncTimer(Runnable task, long delayMillis, long periodMillis) { return () -> {}; }
    };

    private record FakePlayer(
            UUID uuid,
            String name,
            String locale,
            boolean isOnline,
            Set<String> perms,
            String worldName,
            String gameMode
    ) implements PlatformPlayer {
        @Override public boolean hasPermission(String permission) { return perms.contains(permission); }
    }

    private static final class TestPlatform implements Platform {
        private final Set<String> enabledPlugins;

        TestPlatform(Set<String> enabledPlugins) {
            this.enabledPlugins = enabledPlugins;
        }

        @Override public String name() { return "Test"; }
        @Override public File dataFolder() { return new File("."); }
        @Override public Logger logger() { return Logger.getLogger("Test"); }
        @Override public Scheduler scheduler() { return NOOP_SCHEDULER; }
        @Override public boolean isPluginEnabled(String pluginName) { return enabledPlugins.contains(pluginName); }
        @Override public int onlinePlayers() { return 12; }
        @Override public int maxPlayers() { return 100; }
        @Override public double tps() { return 19.8; }
    }
}
