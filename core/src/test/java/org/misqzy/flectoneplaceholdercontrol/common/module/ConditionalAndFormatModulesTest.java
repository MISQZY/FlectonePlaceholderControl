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

final class ConditionalAndFormatModulesTest {

    @Test
    void evaluatesMultiCaseConditionalRulesAndFormatTransformations() {
        NestedPlaceholderParser parser = (player, uuid, text) -> text
                .replace("%vault_eco_balance%", "15250")
                .replace("%empty_tag%", "")
                .replace("%player_level%", "42");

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
                        parseYaml("version: '0.1.0'\nlocale: en\n"),
                        parseYaml("""
                                enabled: true
                                modules:
                                  conditional:
                                    enabled: true
                                    entries:
                                      world_badge:
                                        cases:
                                          - world: 'world_nether'
                                            output: '[Nether]'
                                          - world: 'world_the_end'
                                            output: '[End]'
                                        default: '[Overworld]'
                                      rich_rank:
                                        cases:
                                          - placeholder: '%player_level%'
                                            operator: '>='
                                            value: '50'
                                            output: 'Master'
                                          - placeholder: '%player_level%'
                                            operator: '>='
                                            value: '25'
                                            output: 'Veteran'
                                        default: 'Novice'
                                  format:
                                    enabled: true
                                    ellipsis: '..'
                                """),
                        parseYaml("enabled: true\n"),
                        Map.of("en", ConfigView.EMPTY),
                        Map::of
                )
        );

        PlatformPlayer netherPlayer = new SimplePlayer(UUID.randomUUID(), "Alex", "world_nether", "SURVIVAL");
        PlatformPlayer overworldPlayer = new SimplePlayer(UUID.randomUUID(), "Steve", "world", "SURVIVAL");
        PlaceholderModuleController controller = core.moduleController();

        assertEquals("[Nether]", controller.resolve("world_badge", PlaceholderContext.ofOnline(netherPlayer, "en", "world_badge")));
        assertEquals("[Overworld]", controller.resolve("world_badge", PlaceholderContext.ofOnline(overworldPlayer, "en", "world_badge")));
        assertEquals("Veteran", controller.resolve("rich_rank", PlaceholderContext.ofOnline(netherPlayer, "en", "rich_rank")));

        assertEquals("15.3k", controller.resolve("format_compact_{vault_eco_balance}",
                PlaceholderContext.ofOnline(netherPlayer, "en", "format_compact_{vault_eco_balance}")));
        assertEquals("2.5M", controller.resolve("format_compact_2500000",
                PlaceholderContext.anonymous("en", "format_compact_2500000")));
        assertEquals("HELLO", controller.resolve("format_upper_hello",
                PlaceholderContext.anonymous("en", "format_upper_hello")));
        assertEquals("hello", controller.resolve("format_lower_HeLLo",
                PlaceholderContext.anonymous("en", "format_lower_HeLLo")));
        assertEquals("Hello..", controller.resolve("format_trim_5_HelloWorld",
                PlaceholderContext.anonymous("en", "format_trim_5_HelloWorld")));
        assertEquals("N/A", controller.resolve("format_fallback_N/A_{empty_tag}",
                PlaceholderContext.ofOnline(netherPlayer, "en", "format_fallback_N/A_{empty_tag}")));

        core.shutdown();
    }

    private static ConfigView parseYaml(String yaml) {
        Object loaded = new Yaml().load(yaml);
        return new YamlConfigView(loaded instanceof Map<?, ?> map ? map : Map.of());
    }

    private record SimplePlayer(UUID uuid, String name, String worldName, String gameMode) implements PlatformPlayer {
        @Override public String locale() { return "en_us"; }
        @Override public boolean isOnline() { return true; }
        @Override public boolean hasPermission(String permission) { return false; }
    }

    private static final Scheduler NOOP_SCHEDULER = new Scheduler() {
        @Override public void runAsync(Runnable task) { task.run(); }
        @Override public void runSync(Runnable task) { task.run(); }
        @Override public ScheduledTask runSyncTimer(Runnable task, long delayMillis, long periodMillis) { return () -> {}; }
    };

    private static final Platform TEST_PLATFORM = new Platform() {
        @Override public String name() { return "Test"; }
        @Override public File dataFolder() { return new File("."); }
        @Override public Logger logger() { return Logger.getLogger("Test"); }
        @Override public Scheduler scheduler() { return NOOP_SCHEDULER; }
        @Override public boolean isPluginEnabled(String pluginName) { return false; }
    };
}
