package org.misqzy.flectoneplaceholdercontrol.common.extension;

import com.google.inject.AbstractModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.misqzy.flectoneplaceholdercontrol.api.extension.ExtensionInfo;
import org.misqzy.flectoneplaceholdercontrol.api.extension.ExtensionStatus;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigBundle;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.config.YamlConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.integration.FlectonePulseBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.LuckPermsBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.MiniPlaceholdersBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.VaultBridge;
import org.misqzy.flectoneplaceholdercontrol.common.module.ModuleStatus;
import org.misqzy.flectoneplaceholdercontrol.common.module.NestedPlaceholderParser;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlatformPlayer;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlayerLookup;
import org.misqzy.flectoneplaceholdercontrol.common.platform.ScheduledTask;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Scheduler;
import org.yaml.snakeyaml.Yaml;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

final class ExtensionManagerTest {

    @Test
    void loadsBothSpiAndAutoScannedExtensionJarsRespectsConfigsAndReleasesFileLocks(@TempDir Path tempDir) throws Exception {
        Path extensionsDir = tempDir.resolve("extensions");
        Files.createDirectories(extensionsDir);

        // 1) Extension JAR discovered via META-INF/services SPI
        Path spiJar = buildExtensionJar(
                tempDir.resolve("build-spi"),
                extensionsDir.resolve("spi-demo.jar"),
                "ext.spi.SpiDemoExtension",
                """
                package ext.spi;
                import org.misqzy.flectoneplaceholdercontrol.api.extension.ExtensionContext;
                import org.misqzy.flectoneplaceholdercontrol.api.extension.PlaceholderExtension;
                import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
                import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
                import java.util.List;
                import java.util.Set;

                public final class SpiDemoExtension implements PlaceholderExtension {
                    @Override public String id() { return "spi-demo"; }
                    @Override public String name() { return "SPI Demo"; }
                    @Override public String version() { return "1.2.0"; }
                    @Override public String author() { return "Tester"; }
                    @Override public List<PlaceholderModule> createModules(ExtensionContext context) {
                        return List.of(new PlaceholderModule() {
                            @Override public String id() { return "spi_mod"; }
                            @Override public String descriptionKey() { return "SPI demo module"; }
                            @Override public Set<String> exactKeys() { return Set.of("spi_ping"); }
                            @Override public String resolve(String key, PlaceholderContext ctx) { return "spi-pong"; }
                        });
                    }
                }
                """,
                true
        );

        // 2) Extension JAR discovered via PAPI-style class scan (no META-INF/services) + required integration
        Path scanJar = buildExtensionJar(
                tempDir.resolve("build-scan"),
                extensionsDir.resolve("scan-demo.jar"),
                "ext.scan.ScanDemoExtension",
                """
                package ext.scan;
                import org.misqzy.flectoneplaceholdercontrol.api.extension.ExtensionContext;
                import org.misqzy.flectoneplaceholdercontrol.api.extension.PlaceholderExtension;
                import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
                import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
                import java.util.List;
                import java.util.Set;

                public final class ScanDemoExtension implements PlaceholderExtension {
                    @Override public String id() { return "scan-demo"; }
                    @Override public String name() { return "Scan Demo"; }
                    @Override public String version() { return "2.0.0"; }
                    @Override public String author() { return "Tester"; }
                    @Override public Set<String> requiredIntegrations() { return Set.of("flectonepulse"); }
                    @Override public List<PlaceholderModule> createModules(ExtensionContext context) {
                        return List.of(new PlaceholderModule() {
                            @Override public String id() { return "scan_mod"; }
                            @Override public String descriptionKey() { return "Scanned demo module"; }
                            @Override public Set<String> exactKeys() { return Set.of("scan_hello"); }
                            @Override public String resolve(String key, PlaceholderContext ctx) { return "hello-from-jar"; }
                        });
                    }
                }
                """,
                false
        );

        Platform platform = testPlatform(tempDir.toFile(), Set.of("FlectonePulse"));
        FlectonePlaceholderCore core = FlectonePlaceholderCore.bootstrap(
                platform,
                testPlatformModule(),
                bundle(
                        "version: '0.1.0'\nlocale: en\nextensions:\n  enabled: true\n  directory: 'extensions'\n",
                        "enabled: true\nmodules:\n  spi_mod:\n    enabled: true\n  scan_mod:\n    enabled: true\n",
                        "enabled: true\nflectonepulse:\n  enabled: true\n"
                ),
                ExtensionManagerTest.class.getClassLoader()
        );

        assertEquals(2, core.extensionManager().loadedCount());
        assertEquals("spi-pong", core.moduleController().resolve("spi_ping", PlaceholderContext.anonymous("en", "spi_ping")));
        assertEquals("hello-from-jar", core.moduleController().resolve("scan_hello", PlaceholderContext.anonymous("en", "scan_hello")));
        assertEquals(ModuleStatus.ENABLED, core.moduleController().statusOf("spi_mod"));
        assertEquals(ModuleStatus.ENABLED, core.moduleController().statusOf("scan_mod"));

        // Disabling spi_mod in placeholders.yml & flectonepulse in integrations.yaml gates both cleanly
        core.reload(bundle(
                "version: '0.1.0'\nlocale: en\nextensions:\n  enabled: true\n  directory: 'extensions'\n",
                "enabled: true\nmodules:\n  spi_mod:\n    enabled: false\n  scan_mod:\n    enabled: true\n",
                "enabled: true\nflectonepulse:\n  enabled: false\n"
        ));

        assertEquals(ModuleStatus.DISABLED_BY_CONFIG, core.moduleController().statusOf("spi_mod"));
        assertNull(core.moduleController().resolve("spi_ping", PlaceholderContext.anonymous("en", "spi_ping")));
        assertNull(core.moduleController().resolve("scan_hello", PlaceholderContext.anonymous("en", "scan_hello")));

        ExtensionInfo scanInfo = core.extensionManager().extensions().stream()
                .filter(e -> "scan-demo".equals(e.id()))
                .findFirst()
                .orElseThrow();
        assertEquals(ExtensionStatus.DISABLED_BY_INTEGRATION, scanInfo.status());

        // Shutdown must close all URLClassLoaders so JARs can be deleted even on Windows
        core.shutdown();
        assertTrue(Files.deleteIfExists(spiJar));
        assertTrue(Files.deleteIfExists(scanJar));
    }

    @Test
    void sanitizesPathTraversalIdsAndRollsBackFailedExtensionWithoutLeakingModules(@TempDir Path tempDir) throws Exception {
        Path extensionsDir = tempDir.resolve("extensions");
        Files.createDirectories(extensionsDir);

        Path failingJar = buildExtensionJar(
                tempDir.resolve("build-fail"),
                extensionsDir.resolve("failing-ext.jar"),
                "ext.fail.FailingExtension",
                """
                package ext.fail;
                import org.misqzy.flectoneplaceholdercontrol.api.extension.ExtensionContext;
                import org.misqzy.flectoneplaceholdercontrol.api.extension.PlaceholderExtension;
                import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
                import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
                import java.util.List;
                import java.util.Set;

                public final class FailingExtension implements PlaceholderExtension {
                    @Override public String id() { return "../../escape-attempt"; }
                    @Override public String version() { return "1.0.0"; }
                    @Override public String author() { return "Tester"; }
                    @Override public void onLoad(ExtensionContext context) {
                        if (!context.dataFolder().getParentFile().getName().equals("extensions")) {
                            throw new AssertionError("Data folder escaped extensions/: " + context.dataFolder());
                        }
                    }
                    @Override public List<PlaceholderModule> createModules(ExtensionContext context) {
                        throw new IllegalStateException("Boom during createModules");
                    }
                }
                """,
                false
        );

        Platform platform = testPlatform(tempDir.toFile(), Set.of());
        FlectonePlaceholderCore core = FlectonePlaceholderCore.bootstrap(
                platform,
                testPlatformModule(),
                bundle(
                        "version: '0.1.0'\nlocale: en\nextensions:\n  enabled: true\n  directory: 'extensions'\n",
                        "enabled: true\n",
                        "enabled: true\n"
                ),
                ExtensionManagerTest.class.getClassLoader()
        );

        assertEquals(0, core.extensionManager().loadedCount());
        assertEquals(1, core.extensionManager().extensions().size());
        ExtensionInfo failed = core.extensionManager().extensions().getFirst();
        assertEquals(ExtensionStatus.FAILED, failed.status());
        assertTrue(failed.detail().contains("Boom during createModules"));

        core.shutdown();
        assertTrue(Files.deleteIfExists(failingJar));
    }

    private static Path buildExtensionJar(Path workDir,
                                          Path jarPath,
                                          String fqcn,
                                          String source,
                                          boolean writeSpiServiceFile) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK compiler must be available for extension JAR test");

        Path srcDir = workDir.resolve("src");
        Path classesDir = workDir.resolve("classes");
        Files.createDirectories(classesDir);

        Path javaFile = srcDir.resolve(fqcn.replace('.', '/') + ".java");
        Files.createDirectories(javaFile.getParent());
        Files.writeString(javaFile, source, StandardCharsets.UTF_8);

        int exitCode = compiler.run(null, null, null,
                "-classpath", System.getProperty("java.class.path"),
                "-d", classesDir.toString(),
                javaFile.toString());
        assertEquals(0, exitCode, "Compilation of test extension failed: " + fqcn);

        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(jarPath.toFile()))) {
            try (var stream = Files.walk(classesDir)) {
                for (Path file : stream.filter(Files::isRegularFile).toList()) {
                    String entryName = classesDir.relativize(file).toString().replace('\\', '/');
                    jos.putNextEntry(new JarEntry(entryName));
                    jos.write(Files.readAllBytes(file));
                    jos.closeEntry();
                }
            }
            if (writeSpiServiceFile) {
                String serviceEntry = "META-INF/services/org.misqzy.flectoneplaceholdercontrol.api.extension.PlaceholderExtension";
                jos.putNextEntry(new JarEntry(serviceEntry));
                jos.write((fqcn + "\n").getBytes(StandardCharsets.UTF_8));
                jos.closeEntry();
            }
        }
        return jarPath;
    }

    private static AbstractModule testPlatformModule() {
        return new AbstractModule() {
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
                bind(NestedPlaceholderParser.class).toInstance(NestedPlaceholderParser.NO_OP);
            }
        };
    }

    private static ConfigBundle bundle(String mainYaml, String placeholdersYaml, String integrationsYaml) {
        return new ConfigBundle(
                parseYaml(mainYaml),
                parseYaml(placeholdersYaml),
                parseYaml(integrationsYaml),
                Map.of("en", ConfigView.EMPTY),
                Map::of
        );
    }

    private static ConfigView parseYaml(String yaml) {
        Object loaded = new Yaml().load(yaml);
        return new YamlConfigView(loaded instanceof Map<?, ?> map ? map : Map.of());
    }

    private static Platform testPlatform(File dataFolder, Set<String> enabledPlugins) {
        return new Platform() {
            @Override public String name() { return "Test"; }
            @Override public File dataFolder() { return dataFolder; }
            @Override public Logger logger() { return Logger.getLogger("ExtensionTest"); }
            @Override public Scheduler scheduler() { return NOOP_SCHEDULER; }
            @Override public boolean isPluginEnabled(String pluginName) { return enabledPlugins.contains(pluginName); }
        };
    }

    private static final Scheduler NOOP_SCHEDULER = new Scheduler() {
        @Override public void runAsync(Runnable task) { task.run(); }
        @Override public void runSync(Runnable task) { task.run(); }
        @Override public ScheduledTask runSyncTimer(Runnable task, long delayMillis, long periodMillis) { return () -> {}; }
    };
}
