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

final class UniversalModulesTest {

    @Test
    void resolvesProgressMathTimeColoredStatsPlayerStatsAndAnimationModules() {
        NestedPlaceholderParser parser = (player, uuid, text) -> text
                .replace("%bal%", "1250")
                .replace("%hp%", "15")
                .replace("%max_hp%", "20");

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
                                  progress:
                                    enabled: true
                                    defaults:
                                      symbol: '#'
                                      completed-color: '<g>'
                                      remaining-color: '<r>'
                                    bars:
                                      hp:
                                        current: '{hp}'
                                        max: '{max_hp}'
                                        length: 4
                                        symbol: '='
                                        completed-color: '<red>'
                                        remaining-color: '<gray>'
                                  math:
                                    enabled: true
                                    default-precision: 2
                                  time:
                                    enabled: true
                                    timezone: 'UTC'
                                    countdowns:
                                      past_event:
                                        target: '2020-01-01 00:00:00'
                                        timezone: 'UTC'
                                        finished-text: 'STARTED!'
                                      future_event:
                                        target: '2099-01-01 00:00:00'
                                        timezone: 'UTC'
                                        finished-text: 'DONE'
                                  colored_stats:
                                    enabled: true
                                  player_stats:
                                    enabled: true
                                  animation:
                                    enabled: true
                                    animations:
                                      banner:
                                        interval-ms: 500
                                        frames:
                                          - 'FrameA'
                                          - 'FrameB'
                                    random-lists:
                                      colors:
                                        - 'red'
                                        - 'blue'
                                """),
                        parseYaml("enabled: true\n"),
                        Map.of("en", parseYaml("time:\n  days: 'd'\n  hours: 'h'\n  mins: 'm'\n  seconds: 's'\n")),
                        Map::of
                )
        );

        PlaceholderModuleController ctrl = core.moduleController();
        PlatformPlayer player = new RichPlayer();
        PlaceholderContext ctx = PlaceholderContext.ofOnline(player, "en", "");

        // Progress bars (named & inline)
        assertEquals("<red>===<gray>=", ctrl.resolve("bar_hp", PlaceholderContext.ofOnline(player, "en", "bar_hp")));
        assertEquals("<g>#####<r>#####", ctrl.resolve("bar_50_100_10", PlaceholderContext.ofOnline(player, "en", "bar_50_100_10")));

        // Math
        assertEquals("12.5", ctrl.resolve("math_{bal}/100", PlaceholderContext.ofOnline(player, "en", "math_{bal}/100")));
        assertEquals("13", ctrl.resolve("math_0_round(12.6)", PlaceholderContext.ofOnline(player, "en", "math_0_round(12.6)")));
        assertEquals("25", ctrl.resolve("math_max(10,5^2)", PlaceholderContext.ofOnline(player, "en", "math_max(10,5^2)")));
        assertEquals("0", ctrl.resolve("math_10/0", PlaceholderContext.ofOnline(player, "en", "math_10/0")));

        // Time & countdown
        assertNotNull(ctrl.resolve("time_now", ctx));
        assertNotNull(ctrl.resolve("time_date", ctx));
        assertNotNull(ctrl.resolve("time_zone_UTC", PlaceholderContext.ofOnline(player, "en", "time_zone_UTC")));
        assertEquals("STARTED!", ctrl.resolve("countdown_past_event", ctx));
        assertTrue(ctrl.resolve("countdown_future_event", ctx).contains("d"));

        // Colored stats
        assertEquals("<green>19.5", ctrl.resolve("color_tps", ctx));
        assertEquals("<yellow>120", ctrl.resolve("color_ping", ctx));
        assertEquals("<red>4.0", ctrl.resolve("color_health", ctx));
        assertEquals("<green>18", ctrl.resolve("color_food", ctx));

        // Player stats
        assertEquals("4.0", ctrl.resolve("stat_health", ctx));
        assertEquals("20.0", ctrl.resolve("stat_max_health", ctx));
        assertEquals("18", ctrl.resolve("stat_food", ctx));
        assertEquals("30", ctrl.resolve("stat_xp_level", ctx));
        assertEquals("120", ctrl.resolve("stat_ping", ctx));
        assertEquals("10", ctrl.resolve("stat_x", ctx));
        assertEquals("64", ctrl.resolve("stat_y", ctx));
        assertEquals("-25", ctrl.resolve("stat_z", ctx));
        assertEquals("plains", ctrl.resolve("stat_biome", ctx));
        assertEquals("N", ctrl.resolve("stat_direction", ctx));
        assertEquals("DIAMOND_SWORD", ctrl.resolve("stat_hand", ctx));

        // Animation & Random
        String frame = ctrl.resolve("animate_banner", ctx);
        assertTrue("FrameA".equals(frame) || "FrameB".equals(frame));
        int rand = Integer.parseInt(ctrl.resolve("random_5_10", ctx));
        assertTrue(rand >= 5 && rand <= 10);
        String pick = ctrl.resolve("random_list_colors", ctx);
        assertTrue("red".equals(pick) || "blue".equals(pick));

        core.shutdown();
    }

    private static ConfigView parseYaml(String yaml) {
        Object loaded = new Yaml().load(yaml);
        return new YamlConfigView(loaded instanceof Map<?, ?> map ? map : Map.of());
    }

    private static final class RichPlayer implements PlatformPlayer {
        private final UUID id = UUID.randomUUID();
        @Override public UUID uuid() { return id; }
        @Override public String name() { return "Alex"; }
        @Override public String locale() { return "en_us"; }
        @Override public boolean isOnline() { return true; }
        @Override public boolean hasPermission(String permission) { return false; }
        @Override public double health() { return 4.0; }
        @Override public double maxHealth() { return 20.0; }
        @Override public int foodLevel() { return 18; }
        @Override public int xpLevel() { return 30; }
        @Override public int ping() { return 120; }
        @Override public int blockX() { return 10; }
        @Override public int blockY() { return 64; }
        @Override public int blockZ() { return -25; }
        @Override public float yaw() { return 180.0f; }
        @Override public String biome() { return "plains"; }
        @Override public String itemInHand() { return "DIAMOND_SWORD"; }
    }

    private static final Scheduler NOOP_SCHEDULER = new Scheduler() {
        @Override public void runAsync(Runnable task) { task.run(); }
        @Override public void runSync(Runnable task) { task.run(); }
        @Override public ScheduledTask runSyncTimer(Runnable task, long delayMillis, long periodMillis) { return () -> {}; }
    };

    private static final Platform TEST_PLATFORM = new Platform() {
        @Override public String name() { return "Test"; }
        @Override public File dataFolder() { return new File("."); }
        @Override public Logger logger() { return Logger.getLogger("UniversalTest"); }
        @Override public Scheduler scheduler() { return NOOP_SCHEDULER; }
        @Override public boolean isPluginEnabled(String pluginName) { return false; }
        @Override public double tps() { return 19.5; }
    };
}
