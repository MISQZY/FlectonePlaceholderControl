package org.misqzy.flectoneplaceholdercontrol.common;

import com.google.inject.AbstractModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigBundle;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.config.IntegrationsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.YamlConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.config.migration.VersionComparator;
import org.misqzy.flectoneplaceholdercontrol.common.config.migration.YamlNodeOps;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.integration.FlectonePulseBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.IntegrationRegistry;
import org.misqzy.flectoneplaceholdercontrol.common.integration.IntegrationStatus;
import org.misqzy.flectoneplaceholdercontrol.common.integration.LuckPermsBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.MiniPlaceholdersBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.VaultBridge;
import org.misqzy.flectoneplaceholdercontrol.common.module.ModuleMetrics;
import org.misqzy.flectoneplaceholdercontrol.common.module.NativeTagProcessor;
import org.misqzy.flectoneplaceholdercontrol.common.module.NestedPlaceholderParser;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlatformPlayer;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlayerLookup;
import org.misqzy.flectoneplaceholdercontrol.common.platform.ScheduledTask;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Scheduler;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;

import java.io.File;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

final class AuditRegressionTest {

    @Test
    void conditionalRegexAndNonNumericComparisonsBehaveCorrectly() {
        NestedPlaceholderParser parser = (player, uuid, text) -> text
                .replace("%score%", "N/A")
                .replace("%nan_val%", "NaN")
                .replace("%tag%", "VIP_123");

        FlectonePlaceholderCore core = bootstrapCore(parser, """
                enabled: true
                modules:
                  conditional:
                    enabled: true
                    entries:
                      less_non_numeric:
                        cases:
                          - require-online: false
                            placeholder: '%score%'
                            operator: '<'
                            value: '10'
                            output: 'MATCHED'
                        default: 'SAFE'
                      lte_non_numeric:
                        cases:
                          - require-online: false
                            placeholder: '%score%'
                            operator: '<='
                            value: '0'
                            output: 'MATCHED'
                        default: 'SAFE'
                      nan_greater:
                        cases:
                          - require-online: false
                            placeholder: '%nan_val%'
                            operator: '>'
                            value: '10'
                            output: 'MATCHED'
                        default: 'SAFE'
                      regex_alias:
                        cases:
                          - require-online: false
                            placeholder: '%tag%'
                            operator: 'regex'
                            value: 'VIP_\\d+'
                            output: 'IS_VIP'
                        default: 'NO'
                """);

        PlaceholderModuleController ctrl = core.moduleController();
        PlaceholderContext ctx = PlaceholderContext.anonymous("en", "");

        assertEquals("SAFE", ctrl.resolve("less_non_numeric", ctx));
        assertEquals("SAFE", ctrl.resolve("lte_non_numeric", ctx));
        assertEquals("SAFE", ctrl.resolve("nan_greater", ctx));
        assertEquals("IS_VIP", ctrl.resolve("regex_alias", ctx));

        core.shutdown();
    }

    @Test
    void mathFormatProgressTimeAndRandomHandleEdgeCasesSafely() {
        NestedPlaceholderParser parser = (player, uuid, text) -> text
                .replace("%inf%", "Infinity")
                .replace("%nan%", "NaN");

        FlectonePlaceholderCore core = bootstrapCore(parser, """
                enabled: true
                modules:
                  math:
                    enabled: true
                    default-precision: 2
                    trim-trailing-zeros: false
                    invalid-output: 'ERR'
                  format:
                    enabled: true
                    cache-ttl-ms: 5000
                  progress:
                    enabled: true
                  time:
                    enabled: true
                    countdowns:
                      offset_event:
                        target: '2099-01-01T00:00:00+03:00'
                        finished-text: 'DONE'
                  animation:
                    enabled: true
                """);

        PlaceholderModuleController ctrl = core.moduleController();
        // Deliberately pass empty rawParams (classic API caller pattern)
        PlaceholderContext blankRaw = PlaceholderContext.anonymous("en", "");

        // Math: trailing whitespace, blank rawParams, deep nesting DoS guard, -0.00 normalization
        assertEquals("4.00", ctrl.resolve("math_2 + 2 ", blankRaw));
        assertEquals("0.00", ctrl.resolve("math_-0.0001", blankRaw));
        String deepParens = "(".repeat(200) + "1" + ")".repeat(200);
        assertEquals("ERR", ctrl.resolve("math_" + deepParens, PlaceholderContext.anonymous("en", "math_" + deepParens)));

        // Format: non-finite guard + case-sensitive caching with TTL enabled
        assertEquals("Infinity", ctrl.resolve("format_compact_{inf}", blankRaw));
        assertEquals("NaN", ctrl.resolve("format_compact_{nan}", blankRaw));
        assertEquals("Hello", ctrl.resolve("format_trim_5_HelloWorld", PlaceholderContext.anonymous("en", "format_trim_5_HelloWorld")).substring(0, 5));
        assertEquals("hello", ctrl.resolve("format_trim_5_helloworld", PlaceholderContext.anonymous("en", "format_trim_5_helloworld")).substring(0, 5));

        // Progress: blank rawParams + non-finite values
        assertNotNull(ctrl.resolve("bar_5_10_4", blankRaw));
        assertEquals("<gray>||||", ctrl.resolve("bar_{nan}_10_4", blankRaw));

        // Time: case-insensitive timezone + ISO offset countdown + blank rawParams
        assertNotNull(ctrl.resolve("time_zone_europe/moscow", blankRaw));
        assertTrue(ctrl.resolve("countdown_offset_event", blankRaw).contains("d"));

        // Animation random: Integer.MAX_VALUE no overflow
        assertEquals(String.valueOf(Integer.MAX_VALUE), ctrl.resolve("random_2147483647_2147483647", blankRaw));

        // Null context safety
        assertNull(ctrl.resolve("math_1+1", null));

        core.shutdown();
    }

    @Test
    void nativeTagProcessorHandlesPrecedingLessThanAndNestedHoverTags() {
        String input = "a < b <fpc:name> and <hover:show_text:'<green><fpc:name></green>'>click</hover>";
        String output = NativeTagProcessor.process(
                input,
                "fpc",
                key -> "name".equals(key) ? "Flectone" : null,
                null
        );
        assertEquals("a < b Flectone and <hover:show_text:'<green>Flectone</green>'>click</hover>", output);
    }

    @Test
    void mixedCaseModuleIdMetricsAndCacheInvalidationWork() {
        FlectonePlaceholderCore core = bootstrapCore(NestedPlaceholderParser.NO_OP, """
                enabled: true
                modules:
                  mixedcase:
                    enabled: true
                    cache-ttl-ms: 5000
                """);

        PlaceholderModuleController ctrl = core.moduleController();
        assertTrue(ctrl.registerModule(new PlaceholderModule() {
            @Override public String id() { return "MixedCase"; }
            @Override public String descriptionKey() { return "desc"; }
            @Override public Set<String> exactKeys() { return Set.of("mc_test"); }
            @Override public String resolve(String key, PlaceholderContext context) { return "ok"; }
        }));

        assertEquals("ok", ctrl.resolve("mc_test", PlaceholderContext.anonymous("en", "mc_test")));
        assertEquals("ok", ctrl.resolve("mc_test", PlaceholderContext.anonymous("en", "mc_test")));
        assertEquals(2L, ctrl.metricsOf("mixedcase").calls());
        assertEquals(1L, ctrl.metricsOf("mixedcase").cacheHits());

        core.shutdown();
    }

    @Test
    void moduleMetricsSnapshotAllIsSafeUnderConcurrentUpdates() throws Exception {
        ModuleMetrics metrics = new ModuleMetrics();
        int threads = 4;
        AtomicBoolean stop = new AtomicBoolean(false);
        CountDownLatch started = new CountDownLatch(threads);

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new java.util.ArrayList<>();
            for (int t = 0; t < threads; t++) {
                final int id = t;
                futures.add(pool.submit(() -> {
                    started.countDown();
                    int i = 0;
                    while (!stop.get()) {
                        metrics.record("mod_" + ((i + id) % 32), (i & 1) == 0, false, 100L);
                        if ((i & 7) == 0) {
                            Map<String, ModuleMetrics.Snapshot> snap = metrics.snapshotAll();
                            assertNotNull(snap);
                        }
                        i++;
                    }
                }));
            }
            started.await();
            Thread.sleep(150);
            stop.set(true);
            for (Future<?> f : futures) {
                f.get();
            }
        }
    }

    @Test
    void yamlNodeOpsGetOrCreateMappingDoesNotDuplicateNullScalarKey() {
        LoaderOptions loaderOptions = new LoaderOptions();
        loaderOptions.setProcessComments(true);
        Yaml composer = new Yaml(loaderOptions);

        DumperOptions dumperOptions = new DumperOptions();
        dumperOptions.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        dumperOptions.setProcessComments(true);
        Yaml serializer = new Yaml(dumperOptions);

        String yaml = """
                enabled: true
                modules:
                """;

        MappingNode root = (MappingNode) composer.compose(new StringReader(yaml));
        MappingNode modules = YamlNodeOps.getOrCreateMapping(root, "modules");
        MappingNode stat = YamlNodeOps.getOrCreateMapping(modules, "static");
        YamlNodeOps.putScalarBoolean(stat, "enabled", false);

        StringWriter out = new StringWriter();
        serializer.serialize(root, out);
        String rendered = out.toString();

        // Exactly one 'modules:' key must exist
        int first = rendered.indexOf("modules:");
        assertTrue(first >= 0);
        assertEquals(-1, rendered.indexOf("modules:", first + 1), "Duplicate 'modules:' key produced:\n" + rendered);
    }

    @Test
    void versionComparatorHandlesVPrefixPreReleaseAndNulls() {
        assertTrue(VersionComparator.compare("v0.2.0", "0.1.9") > 0);
        assertTrue(VersionComparator.compare("0.2.0", "0.2.0-beta") > 0);
        assertTrue(VersionComparator.compare("0.2.0-beta", "0.1.9") > 0);
        assertTrue(VersionComparator.compare("0.1.2-rc1", "0.1.1") > 0);
        assertEquals(0, VersionComparator.compare(null, "0.0.0"));
        assertTrue(VersionComparator.isVersionLike("v1.2.3"));
        assertFalse(VersionComparator.isVersionLike("nightly"));
    }

    @Test
    void integrationRegistryReportsFlectonePulseStatusAccurately(@TempDir Path tempDir) {
        Platform platform = new Platform() {
            @Override public String name() { return "Test"; }
            @Override public File dataFolder() { return tempDir.toFile(); }
            @Override public Logger logger() { return Logger.getLogger("AuditTest"); }
            @Override public Scheduler scheduler() { return NOOP_SCHEDULER; }
            @Override public boolean isPluginEnabled(String pluginName) { return "FlectonePulse".equals(pluginName); }
        };

        IntegrationRegistry registry = new IntegrationRegistry(platform, Set.of());
        registry.applyConfig(new IntegrationsConfig(parseYaml("enabled: true\nflectonepulse:\n  enabled: true\n")));
        assertEquals(IntegrationStatus.ACTIVE, registry.statusOf("flectonepulse"));

        registry.applyConfig(new IntegrationsConfig(parseYaml("enabled: true\nflectonepulse:\n  enabled: false\n")));
        assertEquals(IntegrationStatus.DISABLED_BY_CONFIG, registry.statusOf("flectonepulse"));

        registry.applyConfig(new IntegrationsConfig(parseYaml("enabled: false\nflectonepulse:\n  enabled: true\n")));
        assertEquals(IntegrationStatus.DISABLED_BY_MASTER, registry.statusOf("flectonepulse"));
    }

    private static FlectonePlaceholderCore bootstrapCore(NestedPlaceholderParser parser, String placeholdersYaml) {
        return FlectonePlaceholderCore.bootstrap(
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
                        parseYaml(placeholdersYaml),
                        parseYaml("enabled: true\n"),
                        Map.of("en", parseYaml("time:\n  days: 'd'\n  hours: 'h'\n  mins: 'm'\n  seconds: 's'\n")),
                        Map::of
                )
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

    private static final Platform TEST_PLATFORM = new Platform() {
        @Override public String name() { return "Test"; }
        @Override public File dataFolder() { return new File("."); }
        @Override public Logger logger() { return Logger.getLogger("AuditTest"); }
        @Override public Scheduler scheduler() { return NOOP_SCHEDULER; }
        @Override public boolean isPluginEnabled(String pluginName) { return false; }
    };
}
