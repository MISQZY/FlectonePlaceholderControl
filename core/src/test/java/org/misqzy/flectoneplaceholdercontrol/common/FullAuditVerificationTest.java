package org.misqzy.flectoneplaceholdercontrol.common;

import com.google.inject.AbstractModule;
import com.google.inject.multibindings.Multibinder;
import org.junit.jupiter.api.Test;
import org.misqzy.flectoneplaceholdercontrol.common.config.CommandsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigBundle;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.config.YamlConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.config.migration.ConfigMigrations;
import org.misqzy.flectoneplaceholdercontrol.common.config.migration.VersionComparator;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.integration.ExternalIntegration;
import org.misqzy.flectoneplaceholdercontrol.common.integration.FlectonePulseBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.LuckPermsBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.MiniPlaceholdersBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.VaultBridge;
import org.misqzy.flectoneplaceholdercontrol.common.module.ModuleStatus;
import org.misqzy.flectoneplaceholdercontrol.common.module.NativeTagProcessor;
import org.misqzy.flectoneplaceholdercontrol.common.module.NestedPlaceholderParser;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderCache;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlatformPlayer;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlayerLookup;
import org.misqzy.flectoneplaceholdercontrol.common.platform.ScheduledTask;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Scheduler;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;

import java.io.File;
import java.io.StringReader;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies every critical, high, and medium bug fix and new capability added
 * during the full multi-agent project audit.
 */
final class FullAuditVerificationTest {

    @Test
    void yamlConfigViewHandlesDottedKeysNumericKeysNonScalarsAndStringCoercion() {
        ConfigView cfg = parseYaml("""
                'server.ip': 'play.example.com'
                2026: 'Year 2026'
                nested_map:
                  a: 1
                nested_list:
                  - x
                quoted_bool: 'false'
                quoted_int: '42'
                quoted_double: '3.5'
                """);

        assertEquals("play.example.com", cfg.getDirectString("server.ip", null));
        assertEquals("play.example.com", cfg.getString("server.ip", null));
        assertEquals("Year 2026", cfg.getDirectString("2026", null));
        assertEquals("Year 2026", cfg.getString("2026", null));
        assertNull(cfg.getString("nested_map", null));
        assertNull(cfg.getString("nested_list", null));
        assertFalse(cfg.getBoolean("quoted_bool", true));
        assertEquals(42, cfg.getInt("quoted_int", 0));
        assertEquals(3.5, cfg.getDouble("quoted_double", 0.0), 1e-9);
    }

    @Test
    void versionComparatorHandlesSemVerPreReleaseNumericOrderingAndStrictValidation() {
        assertTrue(VersionComparator.compare("0.2.0-rc10", "0.2.0-rc2") > 0);
        assertTrue(VersionComparator.compare("0.2.0-beta.10", "0.2.0-beta.2") > 0);
        assertTrue(VersionComparator.compare("0.2.0", "0.2.0-rc10") > 0);
        assertTrue(VersionComparator.compare("202604170123.1.0", "202604170122.9.9") > 0);

        assertFalse(VersionComparator.isVersionLike("1.2."));
        assertFalse(VersionComparator.isVersionLike("1.2..."));
        assertFalse(VersionComparator.isVersionLike("1.0.0-"));
        assertFalse(VersionComparator.isVersionLike("1.0.0-not valid!"));
        assertTrue(VersionComparator.isVersionLike("v1.2.3-rc.10+build.5"));
    }

    @Test
    void configMigrationsReplacesNullSectionAndReportsModifiedAccurately() {
        LoaderOptions opts = new LoaderOptions();
        opts.setProcessComments(true);
        Yaml composer = new Yaml(opts);

        MappingNode disk = (MappingNode) composer.compose(new StringReader("version: '0.1.0'\ncolors:\n"));
        MappingNode bundled = (MappingNode) composer.compose(new StringReader("version: '0.2.0'\ncolors:\n  primary: '<green>'\n"));

        assertTrue(ConfigMigrations.apply("config.yml", disk, bundled, "0.1.0", "0.2.0", true));
        // Second call must be idempotent and report no further modifications.
        assertFalse(ConfigMigrations.apply("config.yml", disk, bundled, "0.1.0", "0.2.0", true));
    }

    @Test
    void nativeTagProcessorIsLinearAndRespectsEscapesAfterUnclosedLessThan() {
        // Backslash escape bypass regression check:
        String escaped = "a < b \\<fpc:name> and <fpc:name>";
        String out = NativeTagProcessor.process(escaped, "fpc", k -> "name".equals(k) ? "OK" : null, null);
        assertEquals("a < b \\<fpc:name> and OK", out);

        // Quadratic DoS regression check: 10,000 '<' before a single '>' must complete instantaneously.
        String hostile = "<".repeat(10_000) + "fpc:name>";
        long start = System.nanoTime();
        String result = NativeTagProcessor.process(hostile, "fpc", k -> "name".equals(k) ? "X" : null, null);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        assertTrue(result.endsWith("X"));
        assertTrue(elapsedMs < 200, "NativeTagProcessor should be O(N), took " + elapsedMs + "ms");
    }

    @Test
    void placeholderCacheSupportsGenerationsLiteralNullSentinelAndPlayerIndex() {
        AtomicLong clock = new AtomicLong(1_000L);
        PlaceholderCache cache = new PlaceholderCache(clock::get, 64);

        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        PlaceholderCache.CacheKey k1 = new PlaceholderCache.CacheKey("static", "k1", false, p1, null, "en");
        PlaceholderCache.CacheKey kRel = new PlaceholderCache.CacheKey("fp", "rel", true, p1, p2, "en");

        long gen0 = cache.generation();
        // Literal string that used to collide with old NULL_SENTINEL must round-trip intact
        cache.put(gen0, k1, "\u0000__NULL__", 5_000L);
        assertEquals("\u0000__NULL__", cache.get(k1).value());

        // Clear bumps generation; stale write with gen0 must be rejected
        long gen1 = cache.clear();
        assertTrue(gen1 > gen0);
        cache.put(gen0, k1, "STALE", 5_000L);
        assertFalse(cache.get(k1).hit());

        // Relational entry indexed by both playerUuid and viewerUuid
        cache.put(gen1, kRel, "true", 5_000L);
        assertTrue(cache.get(kRel).hit());
        cache.invalidatePlayer(p2);
        assertFalse(cache.get(kRel).hit());
    }

    @Test
    void disabledSubPrefixesAndPrefixPermissionFallthroughAndTraceWork() {
        UUID alexId = UUID.randomUUID();
        PlatformPlayer regular = new FakePlayer(alexId, "Alex", "en_us", true, Set.of(), "world", "SURVIVAL");

        FlectonePulseBridge fpBridge = new FlectonePulseBridge() {
            @Override public boolean isReady() { return true; }
            @Override public String serverId() { return "test"; }
            @Override public Map<Integer, String> defaultColors() { return Map.of(1, "<#111111>"); }
            @Override public Map<Integer, String> playerColors(UUID u, ColorScope scope) {
                return scope == ColorScope.SEE ? Map.of(1, "<#00FF00>") : Map.of(1, "<#111111>");
            }
        };

        FlectonePlaceholderCore core = bootstrapCore(
                Set.of("FlectonePulse"),
                fpBridge,
                LuckPermsBridge.NO_OP,
                VaultBridge.NO_OP,
                NestedPlaceholderParser.NO_OP,
                """
                enabled: true
                modules:
                  flectonepulse:
                    enabled: true
                    disabled-placeholders:
                      - 'fp_fcolor_see_'
                  format:
                    enabled: true
                    disabled-placeholders:
                      - 'format_upper_*'
                  progress:
                    enabled: true
                    permission: 'fpc.bars'
                    no-permission-value: 'DENIED'
                    bars:
                      hp:
                        current: '5'
                        max: '10'
                        length: 4
                  server:
                    enabled: true
                    cache-ttl-ms: 5000
                """
        );

        PlaceholderModuleController ctrl = core.moduleController();
        PlaceholderContext ctx = PlaceholderContext.ofOnline(regular, "en", "");

        // Sub-prefix fp_fcolor_see_ must stay disabled even though shorter fp_fcolor_ is active
        assertNull(ctrl.resolve("fp_fcolor_see_1", ctx));
        assertEquals("<#111111>", ctrl.resolve("fp_fcolor_1", ctx));

        // Wildcard disabled prefix blocks format_upper_ while leaving format_lower_ active
        assertNull(ctrl.resolve("format_upper_hello", ctx));
        assertEquals("hello", ctrl.resolve("format_lower_HELLO", ctx));

        // Prefix permission check: owned bar returns DENIED, unrecognized bar key returns null (falls through)
        assertEquals("DENIED", ctrl.resolve("bar_hp", ctx));
        assertNull(ctrl.resolve("bar_unknown_typo_bar", ctx));

        // Built-in module cannot be unregistered through public API
        assertFalse(core.api().unregisterModule("server"));

        // Global cache scope shares entry across two different players
        PlatformPlayer bob = new FakePlayer(UUID.randomUUID(), "Bob", "en_us", true, Set.of(), "world", "SURVIVAL");
        assertEquals("19.5", ctrl.resolve("server_tps", PlaceholderContext.ofOnline(regular, "en", "server_tps")));
        PlaceholderModuleController.TraceResult traceBob = ctrl.trace("server_tps", PlaceholderContext.ofOnline(bob, "en", "server_tps"), false, false);
        assertTrue(traceBob.cacheHit(), "Global server_tps cache entry must be shared across players");
        assertEquals("server", traceBob.moduleId());
        assertEquals("EXACT", traceBob.matchType());

        // Broken module configure() transitions status to FAILED
        assertTrue(ctrl.registerModule(new PlaceholderModule() {
            @Override public String id() { return "broken_ext"; }
            @Override public String descriptionKey() { return "desc"; }
            @Override public void configure(ConfigView config) { throw new IllegalStateException("boom"); }
            @Override public String resolve(String key, PlaceholderContext context) { return null; }
        }));
        assertEquals(ModuleStatus.FAILED, ctrl.statusOf("broken_ext"));

        core.shutdown();
    }

    @Test
    void formatMathConditionalProgressProxyTimeAndIntegrationsHandleAllEdgeCases() {
        UUID playerUuid = UUID.randomUUID();
        PlatformPlayer player = new FakePlayer(playerUuid, "Alex", "en_us", true, Set.of(), "world_nether", "SURVIVAL");

        NestedPlaceholderParser parser = (p, u, text) -> text
                .replace("%bal%", "999960")
                .replace("%eu_num%", "12,5")
                .replace("%sci%", "1.5E6")
                .replace("%empty_val%", "")
                .replace("%clan%", "Knights")
                .replace("%level%", "15");

        LuckPermsBridge lpBridge = new LuckPermsBridge() {
            @Override public boolean isAvailable() { return true; }
            @Override public String primaryGroup(UUID uuid) { return "admin"; }
            @Override public String prefix(UUID uuid) { return "[Admin]"; }
            @Override public String suffix(UUID uuid) { return ""; }
            @Override public int groupWeight(UUID uuid) { return 100; }
            @Override public String metaValue(UUID uuid, String key) { return "RankTitle".equals(key) ? "Grandmaster" : ""; }
        };

        VaultBridge vaultNoEco = new VaultBridge() {
            @Override public boolean isAvailable() { return true; }
            @Override public boolean hasEconomy() { return false; }
            @Override public boolean hasChat() { return true; }
            @Override public boolean hasPermission() { return true; }
            @Override public double balance(UUID uuid) { return 0.0; }
            @Override public String formattedBalance(UUID uuid) { return "0"; }
            @Override public String prefix(UUID uuid) { return "[V]"; }
            @Override public String suffix(UUID uuid) { return ""; }
            @Override public String primaryGroup(UUID uuid) { return "vip"; }
        };

        FlectonePulseBridge fpBridge = new FlectonePulseBridge() {
            @Override public boolean isReady() { return true; }
            @Override public String serverId() { return "test"; }
            @Override public Map<Integer, String> defaultColors() { return Map.of(); }
            @Override public ModerationEntry activeMute(UUID u) {
                return new ModerationEntry(true, false, 500L, "spam", "Mod");
            }
            @Override public PlaytimeEntry playtime(UUID u) {
                return new PlaytimeEntry(1_700_000_000_000L, 1_750_000_000_000L, 3_600_000L, 4);
            }
        };

        FlectonePlaceholderCore core = bootstrapCore(
                Set.of("FlectonePulse", "LuckPerms", "Vault"),
                fpBridge,
                lpBridge,
                vaultNoEco,
                parser,
                """
                enabled: true
                fallback-value: 'FALLBACK'
                modules:
                  format:
                    enabled: true
                  math:
                    enabled: true
                    invalid-output: 'ERR'
                  progress:
                    enabled: true
                    defaults:
                      rounding: floor
                  proxy:
                    enabled: true
                    entries:
                      clan_tag:
                        target: '%clan%'
                        fallback: ''
                        format-when-non-empty: '[%value%] '
                      empty_tag:
                        target: '%empty_val%'
                        fallback: ''
                        format-when-non-empty: '[%value%] '
                  conditional:
                    enabled: true
                    entries:
                      list_worlds:
                        cases:
                          - world:
                              - world_nether
                              - world_the_end
                            output: 'OTHER_DIM'
                        default: 'OVERWORLD'
                      eu_cmp:
                        cases:
                          - placeholder: '%eu_num%'
                            operator: '>'
                            value: '10'
                            output: 'BIG'
                        default: 'SMALL'
                      range_check:
                        cases:
                          - placeholder: '%level%'
                            operator: 'between'
                            value: '10..20'
                            output: 'MID'
                        default: 'OUT'
                      bad_regex:
                        cases:
                          - placeholder: '%clan%'
                            operator: 'regex'
                            value: '[unclosed'
                            output: 'YES'
                        default: 'SAFE'
                  time:
                    enabled: true
                  fp_moderation:
                    enabled: true
                  fp_playtime:
                    enabled: true
                    timezone: 'UTC'
                    max-top-position: 10
                  luckperms:
                    enabled: true
                  vault:
                    enabled: true
                """
        );

        PlaceholderModuleController ctrl = core.moduleController();
        PlaceholderContext ctx = PlaceholderContext.ofOnline(player, "en", "");

        // Format: 999_960 -> 1M (not 1000k), -0.01 -> 0, European comma 12,5, nested brackets, trim 0, new transforms
        assertEquals("1M", ctrl.resolve("format_compact_{bal}", PlaceholderContext.ofOnline(player, "en", "format_compact_{bal}")));
        assertEquals("0", ctrl.resolve("format_compact_-0.01", ctx));
        assertEquals("12.5", ctrl.resolve("format_compact_{eu_num}", ctx));
        assertEquals("12,345.60", ctrl.resolve("format_number_2_12345.6", ctx));
        assertEquals("1h 1m 5s", ctrl.resolve("format_duration_3665", ctx));
        assertEquals("Hello World", ctrl.resolve("format_capitalize_hello world", PlaceholderContext.ofOnline(player, "en", "format_capitalize_hello world")));
        assertEquals("Clean", ctrl.resolve("format_strip_<green>&lClean</green>", PlaceholderContext.ofOnline(player, "en", "format_strip_<green>&lClean</green>")));
        assertEquals("\\<red>hi", ctrl.resolve("format_escape_<red>hi", PlaceholderContext.ofOnline(player, "en", "format_escape_<red>hi")));
        assertEquals("", ctrl.resolve("format_trim_0_Hello", ctx));
        assertEquals("Knights", ctrl.resolve("format_fallback_{clan}_{empty_val}", PlaceholderContext.ofOnline(player, "en", "format_fallback_{clan}_{empty_val}")));

        // Math: scientific notation, mod(), round(sqrt(-1)) -> ERR, 10_000+5 not mangled as precision 10
        assertEquals("1500005", ctrl.resolve("math_{sci}+5", ctx));
        assertEquals("1", ctrl.resolve("math_mod(10,3)", ctx));
        assertEquals("ERR", ctrl.resolve("math_round(sqrt(-1))", ctx));
        assertEquals("ERR", ctrl.resolve("math_10_000+5", ctx)); // invalid underscore in expr, NOT precision 10 -> 5

        // Progress: floor rounding (96/100 of 10 = 9 filled, not 10), typo returns null
        assertEquals("<green>|||||||||<gray>|", ctrl.resolve("bar_96_100_10", ctx));
        assertNull(ctrl.resolve("bar_my_custom_bar", ctx));

        // Proxy: format-when-non-empty
        assertEquals("[Knights] ", ctrl.resolve("clan_tag", ctx));
        assertEquals("", ctrl.resolve("empty_tag", ctx));

        // Conditional: YAML list worlds, EU decimal comparison, between operator, invalid regex safe
        assertEquals("OTHER_DIM", ctrl.resolve("list_worlds", ctx));
        assertEquals("BIG", ctrl.resolve("eu_cmp", ctx));
        assertEquals("MID", ctrl.resolve("range_check", ctx));
        assertEquals("SAFE", ctrl.resolve("bad_regex", ctx));

        // Time: lowercase offset timezone
        assertNotNull(ctrl.resolve("time_zone_utc+3", ctx));

        // Moderation: sub-second remaining rounds up to 1s
        assertEquals("1s", ctrl.resolve("fp_mute_remaining", ctx));

        // Playtime: fp_last_join exposed, huge top position rejected
        assertFalse(ctrl.resolve("fp_last_join", ctx).isEmpty());
        assertNull(ctrl.resolve("fp_toponline_time_999999", ctx));

        // LuckPerms: case-sensitive lp_meta_<key>
        assertEquals("Grandmaster", ctrl.resolve("lp_meta_RankTitle", PlaceholderContext.ofOnline(player, "en", "lp_meta_RankTitle")));

        // Vault: missing economy falls back cleanly while chat/perm still resolve
        assertEquals("FALLBACK", ctrl.resolve("vault_balance", ctx));
        assertEquals("[V]", ctrl.resolve("vault_prefix", ctx));
        assertEquals("vip", ctrl.resolve("vault_group", ctx));

        core.shutdown();
    }

    @Test
    void commandsConfigSanitizesAliasesAndExposesNewSubcommands() {
        CommandsConfig cfg = new CommandsConfig(parseYaml("""
                enabled: true
                root:
                  aliases:
                    - '/MyAlias'
                    - 'bad alias with spaces'
                    - 'short'
                subcommands:
                  help:
                    enabled: true
                  trace:
                    enabled: false
                  cache:
                    enabled: true
                  doctor:
                    enabled: true
                """));

        assertEquals("myalias", cfg.primaryName());
        assertEquals(List.of("short"), cfg.aliases());
        assertEquals("short", cfg.displayName());
        assertTrue(cfg.helpEnabled());
        assertFalse(cfg.traceEnabled());
        assertTrue(cfg.cacheEnabled());
        assertTrue(cfg.doctorEnabled());
    }

    @Test
    void nestedDepthTruncationDoesNotPoisonCache() {
        AtomicInteger calls = new AtomicInteger();
        final FlectonePlaceholderCore[] coreRef = new FlectonePlaceholderCore[1];

        NestedPlaceholderParser parser = (p, u, text) -> {
            calls.incrementAndGet();
            if (text.contains("%fpc_inner%")) {
                String res = coreRef[0].moduleController().resolve("inner", PlaceholderContext.anonymous("en", "inner"));
                return text.replace("%fpc_inner%", res != null ? res : "");
            }
            if (text.contains("%ext%")) {
                return text.replace("%ext%", "EXPANDED");
            }
            return text;
        };

        coreRef[0] = bootstrapCore(
                Set.of(),
                FlectonePulseBridge.NO_OP,
                LuckPermsBridge.NO_OP,
                VaultBridge.NO_OP,
                parser,
                """
                enabled: true
                modules:
                  static:
                    enabled: true
                    parse-papi: true
                    cache-ttl-ms: 5000
                    entries:
                      outer: 'OUT(%fpc_inner%)'
                      inner: 'IN(%ext%)'
                """,
                "version: '0.1.0'\nlocale: en\nplaceholder:\n  max-nested-depth: 1\nextensions:\n  enabled: false\n"
        );

        // Calling outer hits depth=1 inside inner, so inner returns unparsed 'IN(%ext%)'.
        // That truncated value MUST NOT be cached for top-level calls to inner!
        assertEquals("OUT(IN(%ext%))", coreRef[0].moduleController().resolve("outer", PlaceholderContext.anonymous("en", "outer")));
        assertEquals("IN(EXPANDED)", coreRef[0].moduleController().resolve("inner", PlaceholderContext.anonymous("en", "inner")));

        coreRef[0].shutdown();
    }

    private static FlectonePlaceholderCore bootstrapCore(Set<String> enabledPlugins,
                                                         FlectonePulseBridge fp,
                                                         LuckPermsBridge lp,
                                                         VaultBridge vault,
                                                         NestedPlaceholderParser parser,
                                                         String placeholdersYaml) {
        return bootstrapCore(enabledPlugins, fp, lp, vault, parser, placeholdersYaml,
                "version: '0.1.0'\nlocale: en\nextensions:\n  enabled: false\n");
    }

    private static FlectonePlaceholderCore bootstrapCore(Set<String> enabledPlugins,
                                                         FlectonePulseBridge fp,
                                                         LuckPermsBridge lp,
                                                         VaultBridge vault,
                                                         NestedPlaceholderParser parser,
                                                         String placeholdersYaml,
                                                         String mainYaml) {
        Platform platform = new Platform() {
            @Override public String name() { return "Test"; }
            @Override public File dataFolder() { return new File("."); }
            @Override public Logger logger() { return Logger.getLogger("FullAuditTest"); }
            @Override public Scheduler scheduler() { return NOOP_SCHEDULER; }
            @Override public boolean isPluginEnabled(String pluginName) { return enabledPlugins.contains(pluginName); }
            @Override public double tps() { return 19.5; }
        };

        return FlectonePlaceholderCore.bootstrap(
                platform,
                new AbstractModule() {
                    @Override
                    protected void configure() {
                        bind(Scheduler.class).toInstance(NOOP_SCHEDULER);
                        bind(PlayerLookup.class).toInstance(new PlayerLookup() {
                            @Override public PlatformPlayer findOnline(UUID uuid) { return null; }
                            @Override public PlatformPlayer findOnlineByName(String name) { return null; }
                        });
                        bind(FlectonePulseBridge.class).toInstance(fp);
                        bind(LuckPermsBridge.class).toInstance(lp);
                        bind(VaultBridge.class).toInstance(vault);
                        bind(MiniPlaceholdersBridge.class).toInstance(MiniPlaceholdersBridge.NO_OP);
                        bind(NestedPlaceholderParser.class).toInstance(parser);
                        Multibinder<ExternalIntegration> ext = Multibinder.newSetBinder(binder(), ExternalIntegration.class);
                        if (lp.isAvailable()) ext.addBinding().toInstance(fakeIntegration("luckperms", "LuckPerms"));
                        if (vault.isAvailable()) ext.addBinding().toInstance(fakeIntegration("vault", "Vault"));
                    }
                },
                new ConfigBundle(
                        parseYaml(mainYaml),
                        parseYaml(placeholdersYaml),
                        parseYaml("enabled: true\nflectonepulse:\n  enabled: true\n  colors: true\nintegrations:\n  luckperms:\n    enabled: true\n  vault:\n    enabled: true\n"),
                        Map.of("en", parseYaml("time:\n  days: 'd'\n  hours: 'h'\n  mins: 'm'\n  seconds: 's'\n")),
                        Map::of
                )
        );
    }

    private static ExternalIntegration fakeIntegration(String id, String pluginName) {
        return new ExternalIntegration() {
            private boolean hooked;
            @Override public String id() { return id; }
            @Override public String pluginName() { return pluginName; }
            @Override public boolean hook(ConfigView config) { hooked = true; return true; }
            @Override public void unhook() { hooked = false; }
            @Override public boolean isHooked() { return hooked; }
        };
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
}
