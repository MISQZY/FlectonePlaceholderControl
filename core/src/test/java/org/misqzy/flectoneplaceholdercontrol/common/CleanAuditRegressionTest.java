package org.misqzy.flectoneplaceholdercontrol.common;

import com.google.inject.AbstractModule;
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
import org.misqzy.flectoneplaceholdercontrol.common.integration.FlectonePulseBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.LuckPermsBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.MiniPlaceholdersBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.VaultBridge;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Pluralizer;
import org.misqzy.flectoneplaceholdercontrol.common.module.BooleanLabels;
import org.misqzy.flectoneplaceholdercontrol.common.module.NestedPlaceholderParser;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderInputUtil;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderPipeline;
import org.misqzy.flectoneplaceholdercontrol.common.module.ValueFormatter;
import org.misqzy.flectoneplaceholdercontrol.common.module.VariableStore;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlatformPlayer;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlayerLookup;
import org.misqzy.flectoneplaceholdercontrol.common.platform.ScheduledTask;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Scheduler;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

final class CleanAuditRegressionTest {

    @Test
    void messagesPreservesBodyQuotesEscapesAttrQuotesAndRestoresNestedFcolorThemes() {
        ConfigView en = new YamlConfigView(Map.of(
                "body", "<primary>Msg: <value></primary>",
                "nested", "<primary><secondary>FPC</secondary> reloaded in <secondary><time></secondary>.</primary>",
                "interactive", "<hover:show_text:'Desc: <desc>'><click:suggest_command:'<cmd>'><text></click></hover>"
        ));
        Messages messages = new Messages(Map.of("en", en), "en", "<fcolor:1>", "<fcolor:2>", Map::of);

        // Body quotes must NOT be escaped with backslashes on FlectonePulse dispatch
        String body = messages.rawForDispatch("en", "body", Map.of("value", "Don't break 'quotes' or \"dbl\""));
        assertEquals("<fcolor:1>Msg: Don't break 'quotes' or \"dbl\"", body);

        // Untrusted input containing <primary> or </fcolor:1> must stay escaped and NOT expand
        String injected = messages.rawForDispatch("en", "body", Map.of("value", "<primary>hack</fcolor:1>"));
        assertTrue(injected.contains("\\<primary>hack\\</fcolor:1>"), "Unexpected injection result: " + injected);

        // Nested <primary>...<secondary>...</secondary>...</primary> restores <fcolor:1> on </secondary>
        String nested = messages.rawForDispatch("en", "nested", Map.of("time", "0.01s"));
        assertEquals("<fcolor:1><fcolor:2>FPC<fcolor:1> reloaded in <fcolor:2>0.01s<fcolor:1>.", nested);

        // Quoted attribute values MUST still escape quotes and trailing backslashes
        String interactive = messages.rawForDispatch("en", "interactive", Map.of(
                "desc", "Don't click\\",
                "cmd", new Messages.TemplateText("/fpc parse 'a'\\"),
                "text", "It's fine"
        ));
        assertTrue(interactive.contains("show_text:'Desc: Don\\'t click\\\\'"), interactive);
        assertTrue(interactive.contains("suggest_command:'/fpc parse \\'a\\'\\\\'"), interactive);
        assertTrue(interactive.endsWith(">It's fine</click></hover>"), interactive);

        // Copy-to-clipboard click payloads keep '<key>' literal (no stray '\<'), while hover text escapes '<'
        Messages clipMsgs = new Messages(
                Map.of("en", new YamlConfigView(Map.of(
                        "row", "<hover:show_text:'Copy <ph>'><click:copy_to_clipboard:'<ph>'><ph></click></hover>"
                ))),
                "en", "<fcolor:1>", "<fcolor:2>", Map::of
        );
        String rendered = clipMsgs.rawForDispatch("en", "row", Map.of("ph", new Messages.TemplateText("%fpc_var_<key>%")));
        assertTrue(rendered.contains("copy_to_clipboard:'%fpc_var_<key>%'"), rendered);
        assertTrue(rendered.contains("show_text:'Copy %fpc_var_\\<key>%'"), rendered);
        assertTrue(rendered.endsWith(">%fpc_var_\\<key>%</click></hover>"), rendered);
    }

    @Test
    void pluralizerHandlesCzechSlovakDistinctFromPolish() {
        // Czech/Slovak: 2..4 few; 22..24 many
        assertEquals("den", Pluralizer.select("cs", 1, "den", "dny", "dní"));
        assertEquals("dny", Pluralizer.select("cs", 3, "den", "dny", "dní"));
        assertEquals("dní", Pluralizer.select("cs", 22, "den", "dny", "dní"));
        assertEquals("dní", Pluralizer.select("sk", 24, "deň", "dni", "dní"));
        // Polish: 22..24 few; 12..14 many
        assertEquals("dni_many", Pluralizer.select("pl", 12, "dzień", "dni_few", "dni_many"));
        assertEquals("dni_few", Pluralizer.select("pl", 22, "dzień", "dni_few", "dni_many"));
    }

    @Test
    void placeholderInputUtilPreservesUnresolvedBracketsAndSplitsBareLessThanCleanly() {
        List<String> split1 = PlaceholderInputUtil.splitAtDepthZero("a < b_<red>hi</red>", '_', 2);
        assertEquals(List.of("a < b", "<red>hi</red>"), split1);

        List<String> split2 = PlaceholderInputUtil.splitAtDepthZero("Guest_<display_name>", '_', 2);
        assertEquals(List.of("Guest", "<display_name>"), split2);
    }

    @Test
    void commandsConfigDisplayNamePicksShortestAliasRegardlessOfOrder() {
        CommandsConfig reordered = new CommandsConfig(parseYaml("""
                enabled: true
                root:
                  aliases:
                    - fpc
                    - flectoneplaceholdercontrol
                """));
        assertEquals("fpc", reordered.displayName());
    }

    @Test
    void variableStoreStrictTtlSortingAndReloadFromDisk(@TempDir Path tempDir) throws Exception {
        assertEquals(OptionalLong.of(0L), VariableStore.parseTtlMillisStrict(null));
        assertEquals(OptionalLong.of(0L), VariableStore.parseTtlMillisStrict("none"));
        assertEquals(OptionalLong.of(300_000L), VariableStore.parseTtlMillisStrict("5m"));
        assertTrue(VariableStore.parseTtlMillisStrict("World").isEmpty());
        assertTrue(VariableStore.parseTtlMillisStrict("-5s").isEmpty());

        Platform tempPlatform = platformFor(tempDir.toFile());
        VariableStore store = new VariableStore(tempPlatform);
        store.setGlobal("zeta", "1", 0L);
        store.setGlobal("alpha", "2", 0L);
        store.flushSync();
        assertEquals(List.of("alpha", "zeta"), List.copyOf(store.listGlobal().keySet()));

        // Manually edit variables.yml on disk and reload
        Files.writeString(tempDir.resolve("variables.yml"), "global:\n  manual_key: edited\n", StandardCharsets.UTF_8);
        store.reloadFromDisk();
        assertEquals("edited", store.getGlobal("manual_key"));
        assertNull(store.getGlobal("alpha"));
    }

    @Test
    void proxyBreakerIsolatesPlayersCacheMaxEntriesWiresAndTraceDetectsDisabledExactKeys(@TempDir Path tempDir) {
        AtomicInteger calls = new AtomicInteger();
        NestedPlaceholderParser slowParser = (player, uuid, text) -> {
            if ("%slow_bal%".equals(text)) {
                calls.incrementAndGet();
                try {
                    Thread.sleep(15L);
                } catch (InterruptedException ignored) {
                }
                return player != null ? player.name() + "_100" : "anon";
            }
            if ("%comma_num%".equals(text)) {
                return "1,234.56";
            }
            return text;
        };

        FlectonePlaceholderCore core = FlectonePlaceholderCore.bootstrap(
                platformFor(tempDir.toFile()),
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
                        bind(NestedPlaceholderParser.class).toInstance(slowParser);
                    }
                },
                new ConfigBundle(
                        parseYaml("version: '0.1.0'\nlocale: ru\nplaceholder:\n  max-nested-depth: 20\nextensions:\n  enabled: false\n"),
                        parseYaml("""
                                enabled: true
                                cache-max-entries: 1234
                                modules:
                                  static:
                                    enabled: true
                                    disabled-placeholders: ['blocked_key']
                                    entries:
                                      blocked_key: 'hidden'
                                      active_key: 'visible'
                                  proxy:
                                    enabled: true
                                    cache-ttl-ms: 0
                                    entries:
                                      bal:
                                        target: '%slow_bal%'
                                        fallback: 'FALLBACK'
                                        cache-ttl-ms: 60000
                                        max-latency-ms: 5
                                        failure-threshold: 1
                                        open-duration-ms: 60000
                                  format:
                                    enabled: true
                                    ellipsis: '..'
                                    number-separators:
                                      grouping: ' '
                                      decimal: ','
                                    compact-suffixes:
                                      thousand: ' тыс.'
                                      million: ' млн'
                                      billion: ' млрд'
                                      trillion: ' трлн'
                                  math:
                                    enabled: true
                                  colored_stats:
                                    enabled: true
                                    reset-tag: '<reset>'
                                  player_stats:
                                    enabled: true
                                """),
                        parseYaml("enabled: true\n"),
                        Map.of(
                                "en", parseYaml("placeholder:\n  compass:\n    n: 'N'\n"),
                                "ru", parseYaml("placeholder:\n  compass:\n    n: 'С'\n")
                        ),
                        Map::of
                )
        );

        try {
            PlaceholderModuleController ctrl = core.moduleController();
            // 1. cache-max-entries actually applied!
            assertEquals(1234, ctrl.cacheMaxEntries());

            // 2. /fpc trace reports DISABLED for disabled exact keys
            PlaceholderModuleController.TraceResult trace = ctrl.trace(
                    "blocked_key", PlaceholderContext.anonymous("ru", "blocked_key"), false, false);
            assertEquals("DISABLED", trace.matchType());
            assertEquals("static", trace.moduleId());
            assertTrue(trace.disabled());

            // 3. Proxy circuit breaker does NOT leak Player A's value to Player B
            PlatformPlayer alice = new SimplePlayer(UUID.randomUUID(), "Alice", 180.0f);
            PlatformPlayer bob = new SimplePlayer(UUID.randomUUID(), "Bob", 180.0f);
            assertEquals("Alice_100", ctrl.resolve("bal", PlaceholderContext.ofOnline(alice, "ru", "bal")));
            // Breaker is now open; Bob has no cached value so Bob MUST get FALLBACK (not Alice_100!)
            assertEquals("FALLBACK", ctrl.resolve("bal", PlaceholderContext.ofOnline(bob, "ru", "bal")));
            // Alice still gets her own cached value while breaker is open
            assertEquals("Alice_100", ctrl.resolve("bal", PlaceholderContext.ofOnline(alice, "ru", "bal")));
            // Global cache clear also clears proxy's internal aliasCache
            ctrl.invalidateAllCaches();
            assertEquals("FALLBACK", ctrl.resolve("bal", PlaceholderContext.ofOnline(alice, "ru", "bal")));

            // 4. Shared ValueFormatter: FormatPlaceholderModule & PlaceholderPipeline use the same suffixes/separators
            assertEquals("1,5 тыс.", ctrl.resolve("format_compact_1500", PlaceholderContext.anonymous("ru", "format_compact_1500")));
            assertEquals("1 234,50", ctrl.resolve("format_number_2_1234.5", PlaceholderContext.anonymous("ru", "format_number_2_1234.5")));
            PlaceholderPipeline pipe = PlaceholderPipeline.compile(List.of("compact"), null, "test");
            assertEquals("1,5 тыс.", pipe.apply("1500", "ru", core.messages()));
            PlaceholderPipeline negZeroPipe = PlaceholderPipeline.compile(List.of("number:2"), null, "test");
            assertEquals("0,00", negZeroPipe.apply("-0.0001", "ru", core.messages()));

            // 5. Math module handles comma thousands separators AND 2-arg functions
            assertEquals("1244.56", ctrl.resolve("math_{comma_num}+10", PlaceholderContext.anonymous("ru", "math_{comma_num}+10")));
            assertEquals("1", ctrl.resolve("math_min(1,200)", PlaceholderContext.anonymous("ru", "math_min(1,200)")));

            // 6. ColoredStats reset-tag prevents color bleeding
            assertEquals("<green>20.0<reset>", ctrl.resolve("color_tps", PlaceholderContext.anonymous("ru", "color_tps")));

            // 7. Localized compass direction
            assertEquals("С", ctrl.resolve("stat_direction", PlaceholderContext.ofOnline(alice, "ru", "stat_direction")));
            assertEquals("N", ctrl.resolve("stat_direction", PlaceholderContext.ofOnline(alice, "en", "stat_direction")));

            // 8. Unresolved bracket placeholder stays {missing_key}, not mutated to %missing_key%
            assertEquals("{MISSING_KEY}", ctrl.resolve("format_upper_{missing_key}", PlaceholderContext.anonymous("ru", "format_upper_{missing_key}")));

            // 9. ConfigValidator catches unclamped max-nested-depth: 20
            List<ConfigValidator.ValidationIssue> issues = ConfigValidator.validate(core.config(), core.placeholdersConfig(), ctrl);
            assertTrue(issues.stream().anyMatch(i -> i.location().contains("max-nested-depth")), "Expected max-nested-depth warning: " + issues);
        } finally {
            ValueFormatter.setDefaults(ValueFormatter.Settings.DEFAULT);
            BooleanLabels.setDefaults("true", "false");
            core.shutdown();
        }
    }

    @Test
    void globalBooleanLabelsLocalizedValidatorAndTraceBypassCache(@TempDir Path tempDir) {
        AtomicInteger counter = new AtomicInteger(0);
        FlectonePlaceholderCore core = FlectonePlaceholderCore.bootstrap(
                platformFor(tempDir.toFile()),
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
                        bind(NestedPlaceholderParser.class).toInstance((p, u, t) -> "%tick%".equals(t) ? String.valueOf(counter.incrementAndGet()) : t);
                    }
                },
                new ConfigBundle(
                        parseYaml("version: '0.1.0'\nlocale: ru\nplaceholder:\n  max-nested-depth: 20\nextensions:\n  enabled: false\n"),
                        parseYaml("""
                                enabled: true
                                boolean-labels:
                                  true: 'Да'
                                  false: 'Нет'
                                modules:
                                  static:
                                    enabled: true
                                    cache-ttl-ms: 60000
                                    parse-papi: true
                                    entries:
                                      counter_val: '%tick%'
                                  player:
                                    enabled: true
                                  player_stats:
                                    enabled: true
                                    true-label: ''
                                    false-label: ''
                                """),
                        parseYaml("enabled: true\n"),
                        Map.of(
                                "en", parseYaml("validate:\n  issue:\n    unusual-depth: 'Depth <raw> clamped to <clamped>'\n"),
                                "ru", parseYaml("validate:\n  issue:\n    unusual-depth: 'Глубина <raw> ограничена до <clamped>'\n")
                        ),
                        Map::of
                )
        );

        try {
            PlaceholderModuleController ctrl = core.moduleController();
            PlatformPlayer alice = new SimplePlayer(UUID.randomUUID(), "Alice", 0f);
            PlatformPlayer bob = new SimplePlayer(UUID.randomUUID(), "Bob", 0f);

            // Global boolean-labels apply to player_online AND player_stats relational same_world (blank override inherits global)
            assertEquals("Да", ctrl.resolve("player_online", PlaceholderContext.ofOnline(alice, "ru", "player_online")));
            assertEquals("Нет", ctrl.resolve("player_online", PlaceholderContext.ofOffline(alice.uuid(), "Alice", "ru", "player_online")));
            assertEquals("Да", ctrl.resolveRelational("same_world", PlaceholderContext.ofRelational(alice, bob, "ru", "same_world")));

            // Per-module non-blank override takes precedence over global boolean-labels
            assertEquals("CUSTOM_YES", BooleanLabels.format(true, "CUSTOM_YES", ""));
            assertEquals("Нет", BooleanLabels.format(false, "CUSTOM_YES", ""));

            // Localized ConfigValidator issue formatting
            List<ConfigValidator.ValidationIssue> issues = ConfigValidator.validate(core.config(), core.placeholdersConfig(), ctrl);
            ConfigValidator.ValidationIssue depthIssue = issues.stream()
                    .filter(i -> "validate.issue.unusual-depth".equals(i.messageKey()))
                    .findFirst()
                    .orElseThrow();
            assertEquals("Глубина 20 ограничена до 8", depthIssue.localizedMessage(core.messages(), "ru"));
            assertEquals("Depth 20 clamped to 8", depthIssue.localizedMessage(core.messages(), "en"));

            // Populate cache via resolve(), verify trace() hits cache, and trace(bypassCache=true) computes fresh
            assertEquals("1", ctrl.resolve("counter_val", PlaceholderContext.anonymous("ru", "counter_val")));

            PlaceholderModuleController.TraceResult cached = ctrl.trace("counter_val", PlaceholderContext.anonymous("ru", "counter_val"), false, false);
            assertEquals("1", cached.value());
            assertTrue(cached.cacheHit());

            PlaceholderModuleController.TraceResult fresh = ctrl.trace("counter_val", PlaceholderContext.anonymous("ru", "counter_val"), false, true);
            assertEquals("2", fresh.value());
            assertFalse(fresh.cacheHit());
        } finally {
            ValueFormatter.setDefaults(ValueFormatter.Settings.DEFAULT);
            BooleanLabels.setDefaults("true", "false");
            core.shutdown();
        }
    }

    @Test
    void perKeySlowProfilerAndVariablesToggleClearAndLeaderboards(@TempDir Path tempDir) {
        UUID aliceId = UUID.randomUUID();
        UUID bobId = UUID.randomUUID();
        UUID charlieId = UUID.randomUUID();

        FlectonePlaceholderCore core = FlectonePlaceholderCore.bootstrap(
                platformFor(tempDir.toFile()),
                new AbstractModule() {
                    @Override
                    protected void configure() {
                        bind(Scheduler.class).toInstance(NOOP_SCHEDULER);
                        bind(PlayerLookup.class).toInstance(new PlayerLookup() {
                            @Override public PlatformPlayer findOnline(UUID uuid) { return null; }
                            @Override public PlatformPlayer findOnlineByName(String name) { return null; }
                            @Override public String resolveName(UUID uuid) {
                                if (aliceId.equals(uuid)) return "Alice";
                                if (bobId.equals(uuid)) return "Bob";
                                if (charlieId.equals(uuid)) return "Charlie";
                                return null;
                            }
                        });
                        bind(FlectonePulseBridge.class).toInstance(FlectonePulseBridge.NO_OP);
                        bind(LuckPermsBridge.class).toInstance(LuckPermsBridge.NO_OP);
                        bind(VaultBridge.class).toInstance(VaultBridge.NO_OP);
                        bind(MiniPlaceholdersBridge.class).toInstance(MiniPlaceholdersBridge.NO_OP);
                        bind(NestedPlaceholderParser.class).toInstance((p, u, t) -> t);
                    }
                },
                new ConfigBundle(
                        parseYaml("version: '0.1.0'\nlocale: en\nplaceholder:\n  slow-threshold-ms: 25\nextensions:\n  enabled: false\n"),
                        parseYaml("""
                                enabled: true
                                modules:
                                  variables:
                                    enabled: true
                                    cache-ttl-ms: 60000
                                    unset-value: '-'
                                  static:
                                    enabled: true
                                    entries:
                                      fast_key: 'ok'
                                """),
                        parseYaml("enabled: true\n"),
                        Map.of("en", parseYaml("k: v\n")),
                        Map::of
                )
        );

        try {
            assertEquals(25L, core.config().slowThresholdMillis());

            VariableStore store = core.variableStore();
            PlaceholderModuleController ctrl = core.moduleController();

            // 1. Toggle global & player booleans
            assertTrue(store.toggleGlobal("event_active", 0L));
            assertEquals("true", ctrl.resolve("var_event_active", PlaceholderContext.anonymous("en", "var_event_active")));
            assertFalse(store.toggleGlobal("event_active", 0L));
            ctrl.invalidateModule("variables");
            assertEquals("false", ctrl.resolve("var_event_active", PlaceholderContext.anonymous("en", "var_event_active")));

            assertTrue(store.togglePlayer(aliceId, "pvp", 0L));
            assertEquals("true", store.getPlayer(aliceId, "pvp"));
            assertFalse(store.togglePlayer(aliceId, "pvp", 0L));
            assertEquals("false", store.getPlayer(aliceId, "pvp"));

            // 2. Leaderboards with underscores in key name (event_points)
            store.setPlayer(aliceId, "event_points", "150", 0L);
            store.setPlayer(bobId, "event_points", "420.5", 0L);
            store.setPlayer(charlieId, "event_points", "not_a_number", 0L);

            assertEquals("Bob", ctrl.resolve("pvar_top_name_event_points_1", PlaceholderContext.anonymous("en", "pvar_top_name_event_points_1")));
            assertEquals("420.5", ctrl.resolve("pvar_top_value_event_points_1", PlaceholderContext.anonymous("en", "pvar_top_value_event_points_1")));
            assertEquals("Alice", ctrl.resolve("pvar_top_name_event_points_2", PlaceholderContext.anonymous("en", "pvar_top_name_event_points_2")));
            assertEquals("150", ctrl.resolve("pvar_top_value_event_points_2", PlaceholderContext.anonymous("en", "pvar_top_value_event_points_2")));
            // Rank 3 skips non-numeric Charlie -> unset-value '-'
            assertEquals("-", ctrl.resolve("pvar_top_name_event_points_3", PlaceholderContext.anonymous("en", "pvar_top_name_event_points_3")));

            // Mutating Alice's score via public API immediately invalidates cached global pvar_top_* even with TTL=60s
            core.api().setPlayerVariable(aliceId, "event_points", "999", 0L);
            assertEquals("Alice", ctrl.resolve("pvar_top_name_event_points_1", PlaceholderContext.anonymous("en", "pvar_top_name_event_points_1")));
            assertEquals("999", ctrl.resolve("pvar_top_value_event_points_1", PlaceholderContext.anonymous("en", "pvar_top_value_event_points_1")));

            // 3. Clear player & global vars
            assertEquals(2, store.clearPlayer(aliceId)); // pvp + event_points
            ctrl.invalidateModule("variables");
            assertEquals("Bob", ctrl.resolve("pvar_top_name_event_points_1", PlaceholderContext.anonymous("en", "pvar_top_name_event_points_1")));
            assertEquals(1, store.clearGlobal());
            assertTrue(store.listGlobal().isEmpty());

            // 4. Per-key slow profiler recorded resolutions & resets cleanly
            ctrl.resolve("fast_key", PlaceholderContext.anonymous("en", "fast_key"));
            assertFalse(ctrl.slowestKeys(10).isEmpty());
            assertTrue(ctrl.slowestKeys(10).stream().anyMatch(k -> "fast_key".equals(k.key()) && "static".equals(k.moduleId())));
            ctrl.resetMetrics();
            assertTrue(ctrl.slowestKeys(10).isEmpty());
        } finally {
            core.shutdown();
        }
    }

    private static ConfigView parseYaml(String yaml) {
        Object loaded = new Yaml().load(yaml);
        return new YamlConfigView(loaded instanceof Map<?, ?> map ? map : Map.of());
    }

    private record SimplePlayer(UUID uuid, String name, float yaw) implements PlatformPlayer {
        @Override public String locale() { return "ru_ru"; }
        @Override public boolean isOnline() { return true; }
        @Override public boolean hasPermission(String permission) { return false; }
        @Override public float yaw() { return yaw; }
        @Override public String worldName() { return "world"; }
    }

    private static final Scheduler NOOP_SCHEDULER = new Scheduler() {
        @Override public void runAsync(Runnable task) { task.run(); }
        @Override public void runSync(Runnable task) { task.run(); }
        @Override public ScheduledTask runSyncTimer(Runnable task, long delayMillis, long periodMillis) { return () -> {}; }
    };

    private static Platform platformFor(File dir) {
        return new Platform() {
            @Override public String name() { return "Test"; }
            @Override public File dataFolder() { return dir; }
            @Override public Logger logger() { return Logger.getLogger("CleanAuditRegressionTest"); }
            @Override public Scheduler scheduler() { return NOOP_SCHEDULER; }
            @Override public boolean isPluginEnabled(String pluginName) { return false; }
        };
    }
}
