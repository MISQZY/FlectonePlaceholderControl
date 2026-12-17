package org.misqzy.flectoneplaceholdercontrol.common;

import com.google.inject.AbstractModule;
import com.google.inject.multibindings.Multibinder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.misqzy.flectoneplaceholdercontrol.common.config.CommandsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigBundle;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigValidator;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.config.CoreConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.PlaceholdersConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.YamlConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.integration.ExternalIntegration;
import org.misqzy.flectoneplaceholdercontrol.common.integration.FlectonePulseBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.LuckPermsBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.MiniPlaceholdersBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.VaultBridge;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Pluralizer;
import org.misqzy.flectoneplaceholdercontrol.common.module.NestedPlaceholderParser;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderPipeline;
import org.misqzy.flectoneplaceholdercontrol.common.module.VariableStore;
import org.misqzy.flectoneplaceholdercontrol.common.util.Paginator;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlatformPlayer;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlayerLookup;
import org.misqzy.flectoneplaceholdercontrol.common.platform.ScheduledTask;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Scheduler;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end verification tests for all 7 roadmap items:
 * Caffeine caching, pipelines, lookup tables, persistent variables,
 * governed proxy (parameterized, SWR, circuit breaker, relational),
 * expressive conditionals (all/any/not, schedules, relational, per-locale),
 * CLDR pluralization, extended server/LP/FP telemetry, and ConfigValidator.
 */
final class RoadmapFeaturesTest {

    @Test
    void pluralizerFollowsCldrSlavicAndEnglishRules() {
        // Russian
        assertEquals("день", Pluralizer.select("ru_ru", 1, "день", "дня", "дней"));
        assertEquals("дня", Pluralizer.select("ru_ru", 2, "день", "дня", "дней"));
        assertEquals("дня", Pluralizer.select("ru_ru", 4, "день", "дня", "дней"));
        assertEquals("дней", Pluralizer.select("ru_ru", 5, "день", "дня", "дней"));
        assertEquals("дней", Pluralizer.select("ru_ru", 11, "день", "дня", "дней"));
        assertEquals("дней", Pluralizer.select("ru_ru", 14, "день", "дня", "дней"));
        assertEquals("день", Pluralizer.select("ru", 21, "день", "дня", "дней"));
        assertEquals("дня", Pluralizer.select("ru", 22, "день", "дня", "дней"));
        assertEquals("дней", Pluralizer.select("ru", 0, "день", "дня", "дней"));
        // English
        assertEquals("day", Pluralizer.select("en_us", 1, "day", "days", "days"));
        assertEquals("days", Pluralizer.select("en_us", 2, "day", "days", "days"));
        assertEquals("days", Pluralizer.select("en_us", 21, "day", "days", "days"));
        assertEquals("days", Pluralizer.select("en", 0, "day", "", "days"));
    }

    @Test
    void placeholderPipelineTransformsAndValidatesSteps() {
        PlaceholderPipeline pipe = PlaceholderPipeline.compile(List.of(
                "strip",
                "trim-whitespace",
                "replace:_| ",
                "capitalize",
                "trim:10:...",
                "wrap:[%value%]"
        ), null, "test");

        assertEquals("[Hello Worl...]", pipe.apply("  <red>hello_world_extra</red>  ", "en", null));
        assertEquals("", pipe.apply("   ", "en", null));

        PlaceholderPipeline splitPad = PlaceholderPipeline.compile(List.of(
                "split:::1",
                "pad-left:4:0"
        ), null, "test2");
        assertEquals("0042", splitPad.apply("item:42:extra", "en", null));

        List<String> issues = new java.util.ArrayList<>();
        PlaceholderPipeline.validate(List.of("upper", "regex-replace:[invalid|x", "bogus"), "ctx", issues);
        assertEquals(2, issues.size());
    }

    @Test
    void variableStorePersistsAtomicallyAndHonorsTtl(@TempDir Path dir) {
        Platform platform = stubPlatform(dir.toFile(), Map.of());
        VariableStore store = new VariableStore(platform);

        UUID p1 = UUID.randomUUID();
        store.setGlobal("event", "Double XP", 0L);
        store.setGlobal("temp", "gone", 1L);
        assertEquals(5.0, store.incrementGlobal("kills", 5.0, 0L), 1e-9);
        assertEquals(7.5, store.incrementGlobal("kills", 2.5, 0L), 1e-9);

        store.setPlayer(p1, "title", "Hero", 0L);
        assertEquals(1.0, store.incrementPlayer(p1, "wins", 1.0, 0L), 1e-9);
        store.flushSync();

        assertTrue(dir.resolve("variables.yml").toFile().isFile());

        // Reload from disk in a fresh VariableStore instance
        VariableStore reloaded = new VariableStore(platform);
        assertEquals("Double XP", reloaded.getGlobal("event"));
        assertEquals("7.5", reloaded.getGlobal("kills"));
        assertEquals("Hero", reloaded.getPlayer(p1, "title"));
        assertEquals("1", reloaded.getPlayer(p1, "wins"));

        assertEquals(60_000L, VariableStore.parseTtlMillis("1m"));
        assertEquals(3_600_000L, VariableStore.parseTtlMillis("1h"));
        assertEquals(86_400_000L, VariableStore.parseTtlMillis("1d"));
    }

    @Test
    void fullCoreSupportsAllNewModulesUpgradesAndApi(@TempDir Path dir) {
        UUID aliceId = UUID.randomUUID();
        UUID bobId = UUID.randomUUID();
        PlatformPlayer alice = stubPlayer(aliceId, "Alice", "ru_ru", "world", "SURVIVAL", 0.0, 64.0, 0.0, Set.of("vip", "rank.admin"));
        PlatformPlayer bob = stubPlayer(bobId, "Bob", "en_us", "world", "SURVIVAL", 3.0, 64.0, 4.0, Set.of());
        PlatformPlayer farCharlie = stubPlayer(UUID.randomUUID(), "Charlie", "en_us", "world_nether", "SURVIVAL", 0.0, 64.0, 0.0, Set.of());

        AtomicInteger externalCalls = new AtomicInteger();
        NestedPlaceholderParser nestedParser = new NestedPlaceholderParser() {
            @Override
            public String parse(PlatformPlayer player, UUID offlineUuid, String input) {
                externalCalls.incrementAndGet();
                return input
                        .replace("%ext_balance%", "12500")
                        .replace("%ext_rank%", "admin")
                        .replace("%ext_clan_wars_top%", "DragonSlayers")
                        .replace("%ext_slow%", "slow_ok");
            }

            @Override
            public String parseRelational(PlatformPlayer target, PlatformPlayer viewer, String input) {
                return input.replace("%rel_ext_ally%", "ALLY");
            }
        };

        String placeholdersYaml = """
                enabled: true
                modules:
                  static:
                    enabled: true
                    entries:
                      welcome:
                        en: 'Welcome!'
                        ru: 'Добро пожаловать!'
                        default: 'Hi!'
                  pipeline:
                    enabled: true
                    entries:
                      pretty_balance:
                        source: '%ext_balance%'
                        steps:
                          - 'compact'
                          - 'wrap:$%value%'
                  lookup:
                    enabled: true
                    entries:
                      rank_label:
                        source: '%ext_rank%'
                        case-sensitive: false
                        default: 'Member'
                        map:
                          admin: '<red>Administrator'
                  variables:
                    enabled: true
                    unset-value: 'none'
                  proxy:
                    enabled: true
                    cache-ttl-ms: 0
                    entries:
                      clan_stat:
                        target: '%ext_clan_$1_$2%'
                        fallback: '-'
                        pipeline:
                          - 'upper'
                      cached_bal:
                        target: '%ext_balance%'
                        cache-ttl-ms: 5000
                        stale-while-revalidate: true
                        pipeline:
                          - 'compact'
                      ally_tag:
                        relational: true
                        target: '%rel_ext_ally%'
                        format-when-non-empty: '[%value%]'
                  conditional:
                    enabled: true
                    entries:
                      compound_vip:
                        cases:
                          - all:
                              - permission: 'vip'
                              - not:
                                  world: 'world_nether'
                            output:
                              en: 'VIP Overworld'
                              ru: 'VIP Верхний мир'
                        default:
                          en: 'Regular'
                          ru: 'Обычный'
                      near_indicator:
                        relational: true
                        cases:
                          - same-world: true
                            max-distance: 10.0
                            output: 'NEAR'
                        default: 'FAR'
                  format:
                    enabled: true
                  player_stats:
                    enabled: true
                  server:
                    enabled: true
                  fp_playtime:
                    enabled: true
                  luckperms:
                    enabled: true
                """;

        FlectonePulseBridge fpBridge = new FlectonePulseBridge() {
            @Override public boolean isReady() { return true; }
            @Override public String serverId() { return "survival"; }
            @Override public Map<Integer, String> defaultColors() { return Map.of(); }
            @Override public Optional<String> topOnlineName(int pos) { return pos == 1 ? Optional.of("Alice") : Optional.empty(); }
        };

        LuckPermsBridge lpBridge = new LuckPermsBridge() {
            @Override public boolean isAvailable() { return true; }
            @Override public String primaryGroup(UUID uuid) { return "admin"; }
            @Override public String prefix(UUID uuid) { return "[A]"; }
            @Override public String suffix(UUID uuid) { return ""; }
            @Override public int groupWeight(UUID uuid) { return 100; }
            @Override public boolean isInGroup(UUID uuid, String group) { return "vip".equalsIgnoreCase(group); }
            @Override public boolean hasPermission(UUID uuid, String node) { return "chat.color".equalsIgnoreCase(node); }
            @Override public String groups(UUID uuid) { return "admin, vip"; }
            @Override public long groupExpiryMillis(UUID uuid, String group) {
                if ("admin".equalsIgnoreCase(group)) return -1L;
                if ("vip".equalsIgnoreCase(group)) return 3_665_000L;
                return 0L;
            }
        };

        Platform platform = stubPlatform(dir.toFile(), Map.of("world", 12, "world_nether", 3));
        ConfigBundle bundle = new ConfigBundle(
                parseYaml("locale: en\nplaceholder:\n  identifier: fpc\n"),
                parseYaml(placeholdersYaml),
                parseYaml("enabled: true\nflectonepulse:\n  enabled: true\nintegrations:\n  luckperms:\n    enabled: true\n"),
                parseYaml("enabled: true\n"),
                Map.of("en", parseYaml("time:\n  days: d\n  hours: h\n  mins: m\n  seconds: s\n"),
                        "ru", parseYaml("time:\n  days: д\n  hours: ч\n  mins: м\n  seconds: с\n")),
                Map::of
        );

        FlectonePlaceholderCore core = FlectonePlaceholderCore.bootstrap(platform, new AbstractModule() {
            @Override
            protected void configure() {
                bind(Scheduler.class).toInstance(platform.scheduler());
                bind(PlayerLookup.class).toInstance(new PlayerLookup() {
                    @Override public PlatformPlayer findOnline(UUID uuid) { return null; }
                    @Override public PlatformPlayer findOnlineByName(String name) { return null; }
                });
                bind(NestedPlaceholderParser.class).toInstance(nestedParser);
                bind(FlectonePulseBridge.class).toInstance(fpBridge);
                bind(LuckPermsBridge.class).toInstance(lpBridge);
                bind(VaultBridge.class).toInstance(VaultBridge.NO_OP);
                bind(MiniPlaceholdersBridge.class).toInstance(MiniPlaceholdersBridge.NO_OP);
                Multibinder<ExternalIntegration> ext = Multibinder.newSetBinder(binder(), ExternalIntegration.class);
                ext.addBinding().toInstance(fakeIntegration("flectonepulse"));
                ext.addBinding().toInstance(fakeIntegration("luckperms"));
            }
        }, bundle);

        try {
            assertEquals(23, core.moduleController().allModules().size(), "All 23 built-in modules must be registered");

            PlaceholderContext ruAlice = PlaceholderContext.ofOnline(alice, "ru_ru", "");
            PlaceholderContext enBob = PlaceholderContext.ofOnline(bob, "en_us", "");

            // 1. Per-locale static
            assertEquals("Добро пожаловать!", core.api().resolve("welcome", ruAlice));
            assertEquals("Welcome!", core.api().resolve("welcome", enBob));

            // 2. Pipeline & Lookup
            assertEquals("$12.5k", core.api().resolve("pretty_balance", enBob));
            assertEquals("<red>Administrator", core.api().resolve("rank_label", enBob));

            // 3. Variables + API
            assertEquals("none", core.api().resolve("var_season", enBob));
            core.api().setGlobalVariable("season", "S4", 0L);
            assertEquals("S4", core.api().resolve("var_season", enBob));
            core.api().setPlayerVariable(aliceId, "quest", "Dragon", 0L);
            assertEquals("Dragon", core.api().resolve("pvar_quest", ruAlice));
            assertTrue(core.api().deletePlayerVariable(aliceId, "quest"));
            assertEquals("none", core.api().resolve("pvar_quest", ruAlice));

            // 4. Proxy: parameterized + pipeline + per-alias TTL cache + relational
            assertEquals("DRAGONSLAYERS", core.api().resolve("clan_stat_wars_top", PlaceholderContext.ofOnline(bob, "en_us", "clan_stat_wars_top")));
            int beforeCached = externalCalls.get();
            assertEquals("12.5k", core.api().resolve("cached_bal", enBob));
            assertEquals("12.5k", core.api().resolve("cached_bal", enBob));
            assertEquals(beforeCached + 1, externalCalls.get(), "Per-alias cache-ttl-ms must cache second call");
            assertEquals("[ALLY]", core.api().resolveRelational("ally_tag", PlaceholderContext.ofRelational(alice, bob, "en_us", "ally_tag")));

            // 5. Conditional: compound all/not + per-locale output + relational same-world/max-distance
            assertEquals("VIP Верхний мир", core.api().resolve("compound_vip", ruAlice));
            assertEquals("Regular", core.api().resolve("compound_vip", enBob));
            assertEquals("NEAR", core.api().resolveRelational("near_indicator", PlaceholderContext.ofRelational(alice, bob, "en_us", "near_indicator")));
            assertEquals("FAR", core.api().resolveRelational("near_indicator", PlaceholderContext.ofRelational(alice, farCharlie, "en_us", "near_indicator")));

            // 6. Format plural
            assertEquals("дня", core.api().resolve("format_plural_2_день_дня_дней", PlaceholderContext.ofOnline(alice, "ru_ru", "format_plural_2_день_дня_дней")));
            assertEquals("дней", core.api().resolve("format_plural_11_день_дня_дней", PlaceholderContext.ofOnline(alice, "ru_ru", "format_plural_11_день_дня_дней")));
            assertEquals("days", core.api().resolve("format_plural_5_day_days", PlaceholderContext.ofOnline(bob, "en_us", "format_plural_5_day_days")));

            // 7. Player stats relational distance & same_world
            assertEquals("5.0", core.api().resolveRelational("distance", PlaceholderContext.ofRelational(alice, bob, "en_us", "distance")));
            assertEquals("true", core.api().resolveRelational("same_world", PlaceholderContext.ofRelational(alice, bob, "en_us", "same_world")));
            assertEquals("-1", core.api().resolveRelational("distance", PlaceholderContext.ofRelational(alice, farCharlie, "en_us", "distance")));
            assertEquals("false", core.api().resolveRelational("same_world", PlaceholderContext.ofRelational(alice, farCharlie, "en_us", "same_world")));

            // 8. Extended server telemetry
            assertEquals("19.5", core.api().resolve("server_tps_5m", enBob));
            assertEquals("19.0", core.api().resolve("server_tps_15m", enBob));
            assertEquals("12.3", core.api().resolve("server_mspt", enBob));
            assertEquals("12", core.api().resolve("server_world_online_world", PlaceholderContext.ofOnline(bob, "en_us", "server_world_online_world")));
            assertEquals("3", core.api().resolve("server_world_online_world_nether", PlaceholderContext.ofOnline(bob, "en_us", "server_world_online_world_nether")));
            assertTrue(Long.parseLong(core.api().resolve("server_ram_max", enBob)) > 0);
            assertFalse(core.api().resolve("server_uptime", enBob).isBlank());

            // 9. FlectonePulse toponline_name & LuckPerms new keys
            assertEquals("Alice", core.api().resolve("fp_toponline_name_1", enBob));
            assertEquals("", core.api().resolve("fp_toponline_name_2", enBob));
            assertEquals("true", core.api().resolve("lp_in_group_vip", PlaceholderContext.ofOnline(alice, "en_us", "lp_in_group_vip")));
            assertEquals("false", core.api().resolve("lp_in_group_mod", PlaceholderContext.ofOnline(alice, "en_us", "lp_in_group_mod")));
            assertEquals("true", core.api().resolve("lp_has_perm_chat.color", PlaceholderContext.ofOnline(alice, "en_us", "lp_has_perm_chat.color")));
            assertEquals("admin, vip", core.api().resolve("lp_groups", enBob));
            assertEquals("permanent", core.api().resolve("lp_group_expiry_admin", PlaceholderContext.ofOnline(alice, "en_us", "lp_group_expiry_admin")));
            assertTrue(core.api().resolve("lp_group_expiry_vip", PlaceholderContext.ofOnline(alice, "en_us", "lp_group_expiry_vip")).contains("1h"));
        } finally {
            core.shutdown();
        }
    }

    @Test
    void configValidatorCatchesInvalidPatternsOperatorsPipelinesAndThresholds() {
        CoreConfig badCore = new CoreConfig(parseYaml("placeholder:\n  identifier: 'bad id!'\n"));
        PlaceholdersConfig badPh = new PlaceholdersConfig(parseYaml("""
                enabled: true
                modules:
                  server:
                    tps-format: '%z'
                  time:
                    timezone: 'Mars/Olympus'
                    countdowns:
                      ok_cd:
                        target: '2027-01-01 00:00:00'
                        timezone: 'UTC'
                      bad_cd:
                        target: 'not-a-date'
                        timezone: 'Mars/Phobos'
                  colored_stats:
                    thresholds:
                      ping:
                        good-max: 200
                        medium-max: 100
                  conditional:
                    entries:
                      bad_cond:
                        placeholder: '%a%'
                        operator: 'bogus_op'
                        days: ['FUNDAY']
                        hours: 'not-hours'
                  proxy:
                    parse-papi: true
                    entries:
                      bad_proxy:
                        target: '%x%'
                        stale-while-revalidate: true
                        cache-ttl-ms: 0
                        pipeline:
                          - 'unknown_step'
                  pipeline:
                    entries:
                      bad_pipe:
                        source: ''
                        steps: []
                  lookup:
                    entries:
                      bad_lookup:
                        source: ''
                        map: {}
                """));

        List<ConfigValidator.ValidationIssue> issues = ConfigValidator.validate(badCore, badPh, null);
        assertTrue(issues.size() >= 10, "Expected >=10 validation issues, got: " + issues);
        assertTrue(issues.stream().anyMatch(i -> i.location().contains("identifier")));
        assertTrue(issues.stream().anyMatch(i -> i.location().contains("tps-format")));
        assertTrue(issues.stream().anyMatch(i -> i.location().contains("bad_cond")));
        assertTrue(issues.stream().anyMatch(i -> i.location().contains("bad_proxy")));
        assertTrue(issues.stream().anyMatch(i -> i.location().contains("bad_pipe")));
    }

    @Test
    void proxyCircuitBreakerAndStaleWhileRevalidateWorkAsExpected(@TempDir Path dir) throws Exception {
        PlatformPlayer bob = stubPlayer(UUID.randomUUID(), "Bob", "en_us", "world", "SURVIVAL", 0, 64, 0, Set.of());
        AtomicInteger slowCalls = new AtomicInteger();
        AtomicInteger swrCalls = new AtomicInteger();
        java.util.List<Runnable> deferredAsync = new java.util.ArrayList<>();

        Scheduler manualAsyncScheduler = new Scheduler() {
            @Override public void runSync(Runnable task) { task.run(); }
            @Override public void runAsync(Runnable task) { deferredAsync.add(task); }
            @Override public ScheduledTask runSyncTimer(Runnable task, long delayMillis, long periodMillis) { return () -> {}; }
        };

        Platform platform = new Platform() {
            @Override public String name() { return "Test"; }
            @Override public File dataFolder() { return dir.toFile(); }
            @Override public Logger logger() { return Logger.getLogger("BreakerTest"); }
            @Override public Scheduler scheduler() { return manualAsyncScheduler; }
            @Override public boolean isPluginEnabled(String pluginName) { return true; }
        };

        NestedPlaceholderParser parser = (player, offlineUuid, input) -> {
            if (input.equals("%ext_flaky%")) {
                int n = slowCalls.incrementAndGet();
                if (n == 1) return "good_initial";
                try { Thread.sleep(15); } catch (InterruptedException ignored) {}
                return "too_slow_" + n;
            }
            if (input.equals("%ext_swr%")) {
                return "v" + swrCalls.incrementAndGet();
            }
            return input;
        };

        String placeholdersYaml = """
                enabled: true
                modules:
                  proxy:
                    enabled: true
                    cache-ttl-ms: 0
                    entries:
                      flaky_api:
                        target: '%ext_flaky%'
                        fallback: 'fallback_val'
                        max-latency-ms: 5
                        failure-threshold: 2
                        open-duration-ms: 5000
                      swr_api:
                        target: '%ext_swr%'
                        cache-ttl-ms: 25
                        stale-while-revalidate: true
                  conditional:
                    enabled: true
                    entries:
                      always_open_schedule:
                        cases:
                          - days: [MON, TUE, WED, THU, FRI, SAT, SUN]
                            hours: '00:00-23:59'
                            output: 'OPEN'
                        default: 'CLOSED'
                      overnight_schedule:
                        cases:
                          - hours: '00:00-23:59'
                            output: 'YES'
                        default: 'NO'
                """;

        ConfigBundle bundle = new ConfigBundle(
                parseYaml("locale: en\nplaceholder:\n  identifier: fpc\n"),
                parseYaml(placeholdersYaml),
                parseYaml("enabled: true\nflectonepulse:\n  enabled: false\n"),
                parseYaml("enabled: true\n"),
                Map.of("en", parseYaml("time:\n  days: d\n")),
                Map::of
        );

        FlectonePlaceholderCore core = FlectonePlaceholderCore.bootstrap(platform, new AbstractModule() {
            @Override
            protected void configure() {
                bind(Scheduler.class).toInstance(manualAsyncScheduler);
                bind(PlayerLookup.class).toInstance(new PlayerLookup() {
                    @Override public PlatformPlayer findOnline(UUID uuid) { return null; }
                    @Override public PlatformPlayer findOnlineByName(String name) { return null; }
                });
                bind(NestedPlaceholderParser.class).toInstance(parser);
                bind(FlectonePulseBridge.class).toInstance(FlectonePulseBridge.NO_OP);
                bind(LuckPermsBridge.class).toInstance(LuckPermsBridge.NO_OP);
                bind(VaultBridge.class).toInstance(VaultBridge.NO_OP);
                bind(MiniPlaceholdersBridge.class).toInstance(MiniPlaceholdersBridge.NO_OP);
                Multibinder.newSetBinder(binder(), ExternalIntegration.class);
            }
        }, bundle);

        try {
            PlaceholderContext ctx = PlaceholderContext.ofOnline(bob, "en_us", "");

            // 1. Circuit breaker: call 1 succeeds (records lastGood), calls 2 & 3 exceed 5ms -> breaker OPENS
            assertEquals("good_initial", core.api().resolve("flaky_api", ctx));
            core.api().resolve("flaky_api", ctx); // slow #1
            core.api().resolve("flaky_api", ctx); // slow #2 -> trips breaker OPEN
            int callsAtOpen = slowCalls.get();
            assertEquals(3, callsAtOpen);

            // Call 4 while breaker is OPEN must NOT invoke external parser and must serve cached lastGood value
            String servedWhileOpen = core.api().resolve("flaky_api", ctx);
            assertEquals(callsAtOpen, slowCalls.get(), "External parser must not be invoked while circuit breaker is OPEN");
            assertNotNull(servedWhileOpen);
            assertFalse(servedWhileOpen.isEmpty());

            // 2. SWR: initial fetch -> v1; wait past 25ms TTL -> returns stale v1 immediately & schedules async refresh -> next call gets v2
            assertEquals("v1", core.api().resolve("swr_api", ctx));
            assertEquals(1, swrCalls.get());
            Thread.sleep(40);
            assertEquals("v1", core.api().resolve("swr_api", ctx), "SWR must serve stale value immediately");
            assertEquals(1, deferredAsync.size(), "SWR must schedule exactly one async refresh");
            // Execute the queued async refresh
            deferredAsync.remove(0).run();
            assertEquals("v2", core.api().resolve("swr_api", ctx), "After async SWR refresh, fresh value must be served");

            // 3. Conditional time schedule
            assertEquals("OPEN", core.api().resolve("always_open_schedule", ctx));
            assertEquals("YES", core.api().resolve("overnight_schedule", ctx));
        } finally {
            core.shutdown();
        }
    }

    @Test
    void paginatorAndCommandsConfigPerPageFollowFlectonePulseSemantics() {
        List<String> items = List.of("a", "b", "c", "d", "e", "f", "g");

        Paginator.Page<String> p1 = Paginator.paginate(items, 1, 3);
        assertTrue(p1.isValid());
        assertEquals(List.of("a", "b", "c"), p1.items());
        assertEquals(1, p1.currentPage());
        assertEquals(3, p1.lastPage());
        assertEquals(3, p1.prevPage());
        assertEquals(2, p1.nextPage());

        Paginator.Page<String> p3 = Paginator.paginate(items, 3, 3);
        assertTrue(p3.isValid());
        assertEquals(List.of("g"), p3.items());
        assertEquals(2, p3.prevPage());
        assertEquals(1, p3.nextPage());

        assertFalse(Paginator.paginate(items, 0, 3).isValid());
        assertFalse(Paginator.paginate(items, 4, 3).isValid());
        assertTrue(Paginator.paginate(List.of(), 1, 3).isEmpty());

        CommandsConfig cfg = new CommandsConfig(parseYaml("""
                enabled: true
                list:
                  per-page: 6
                subcommands:
                  modules:
                    enabled: true
                    per-page: 12
                """));
        assertEquals(6, cfg.defaultPerPage());
        assertEquals(12, cfg.perPage("modules"));
        assertEquals(6, cfg.perPage("stats"));
    }

    private static ConfigView parseYaml(String yamlText) {
        Object loaded = new Yaml().load(yamlText);
        return new YamlConfigView(loaded instanceof Map<?, ?> map ? map : Map.of());
    }

    private static ExternalIntegration fakeIntegration(String id) {
        return new ExternalIntegration() {
            private boolean hooked;
            @Override public String id() { return id; }
            @Override public String pluginName() { return id; }
            @Override public boolean isHooked() { return hooked; }
            @Override public boolean hook(ConfigView config) { hooked = true; return true; }
            @Override public void unhook() { hooked = false; }
        };
    }

    private static Platform stubPlatform(File dataFolder, Map<String, Integer> worldOnline) {
        Scheduler syncScheduler = new Scheduler() {
            @Override public void runSync(Runnable task) { task.run(); }
            @Override public void runAsync(Runnable task) { task.run(); }
            @Override public ScheduledTask runSyncTimer(Runnable task, long delayMillis, long periodMillis) { return () -> {}; }
        };
        return new Platform() {
            @Override public String name() { return "Test"; }
            @Override public File dataFolder() { return dataFolder; }
            @Override public Logger logger() { return Logger.getLogger("RoadmapTest"); }
            @Override public Scheduler scheduler() { return syncScheduler; }
            @Override public boolean isPluginEnabled(String pluginName) { return true; }
            @Override public double tps() { return 20.0; }
            @Override public double tps5m() { return 19.5; }
            @Override public double tps15m() { return 19.0; }
            @Override public double mspt() { return 12.3; }
            @Override public int worldOnlinePlayers(String worldName) { return worldOnline.getOrDefault(worldName, -1); }
        };
    }

    private static PlatformPlayer stubPlayer(UUID uuid, String name, String locale, String world, String gm,
                                             double x, double y, double z, Set<String> perms) {
        return new PlatformPlayer() {
            @Override public UUID uuid() { return uuid; }
            @Override public String name() { return name; }
            @Override public String locale() { return locale; }
            @Override public boolean isOnline() { return true; }
            @Override public boolean hasPermission(String permission) { return perms.contains(permission); }
            @Override public String worldName() { return world; }
            @Override public String gameMode() { return gm; }
            @Override public double x() { return x; }
            @Override public double y() { return y; }
            @Override public double z() { return z; }
        };
    }
}
