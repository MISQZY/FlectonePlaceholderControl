package org.misqzy.flectoneplaceholdercontrol.common.integration;

import org.junit.jupiter.api.Test;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.config.IntegrationsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.YamlConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Scheduler;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

final class IntegrationRegistryTest {

    @Test
    void togglesExternalIntegrationsFromIntegrationsYaml() {
        FakeIntegration luckPerms = new FakeIntegration("luckperms", "LuckPerms");
        FakeIntegration vault = new FakeIntegration("vault", "Vault");

        Platform platform = new Platform() {
            @Override public String name() { return "Test"; }
            @Override public File dataFolder() { return new File("."); }
            @Override public Logger logger() { return Logger.getLogger("Test"); }
            @Override public Scheduler scheduler() { return null; }
            @Override public boolean isPluginEnabled(String pluginName) { return "LuckPerms".equals(pluginName); }
        };

        IntegrationRegistry registry = new IntegrationRegistry(platform, Set.of(luckPerms, vault));

        IntegrationsConfig allEnabled = config("""
                enabled: true
                flectonepulse:
                  enabled: true
                  colors: true
                integrations:
                  luckperms:
                    enabled: true
                  vault:
                    enabled: true
                """);
        registry.applyConfig(allEnabled);

        assertEquals(IntegrationStatus.ACTIVE, registry.statusOf("luckperms"));
        assertTrue(luckPerms.isHooked());
        assertEquals(IntegrationStatus.PLUGIN_MISSING, registry.statusOf("vault"));
        assertFalse(vault.isHooked());

        // Turn off luckperms specifically in integrations.yaml
        IntegrationsConfig lpDisabled = config("""
                enabled: true
                integrations:
                  luckperms:
                    enabled: false
                  vault:
                    enabled: true
                """);
        registry.applyConfig(lpDisabled);
        assertEquals(IntegrationStatus.DISABLED_BY_CONFIG, registry.statusOf("luckperms"));
        assertFalse(luckPerms.isHooked());

        // Master switch turns off all integrations
        IntegrationsConfig masterOff = config("""
                enabled: false
                flectonepulse:
                  enabled: true
                  colors: true
                integrations:
                  luckperms:
                    enabled: true
                """);
        registry.applyConfig(masterOff);
        assertFalse(masterOff.flectonePulseEnabled());
        assertFalse(masterOff.flectonePulseColors());
        assertEquals(IntegrationStatus.DISABLED_BY_MASTER, registry.statusOf("luckperms"));
    }

    private static IntegrationsConfig config(String yaml) {
        Object loaded = new Yaml().load(yaml);
        return new IntegrationsConfig(new YamlConfigView(loaded instanceof Map<?, ?> map ? map : Map.of()));
    }

    private static final class FakeIntegration implements ExternalIntegration {
        private final String id;
        private final String pluginName;
        private boolean hooked;

        FakeIntegration(String id, String pluginName) {
            this.id = id;
            this.pluginName = pluginName;
        }

        @Override public String id() { return id; }
        @Override public String pluginName() { return pluginName; }
        @Override public boolean hook(ConfigView config) { this.hooked = true; return true; }
        @Override public void unhook() { this.hooked = false; }
        @Override public boolean isHooked() { return hooked; }
    }
}
