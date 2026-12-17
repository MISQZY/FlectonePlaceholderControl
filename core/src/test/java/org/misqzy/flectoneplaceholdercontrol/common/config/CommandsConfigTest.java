package org.misqzy.flectoneplaceholdercontrol.common.config;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

final class CommandsConfigTest {

    @Test
    void parsesAliasesAndSubcommandToggles() {
        CommandsConfig cfg = parse("""
                enabled: true
                root:
                  aliases:
                    - customroot
                    - cr
                    - CR
                subcommands:
                  reload:
                    enabled: true
                  modules:
                    enabled: false
                  module:
                    enabled: true
                  integrations:
                    enabled: true
                  integration:
                    enabled: false
                  parse:
                    enabled: true
                  parserel:
                    enabled: false
                """);

        assertTrue(cfg.enabled());
        assertEquals("customroot", cfg.primaryName());
        assertEquals(List.of("cr"), cfg.aliases());
        assertTrue(cfg.reloadEnabled());
        assertFalse(cfg.modulesEnabled());
        assertTrue(cfg.moduleToggleEnabled());
        assertTrue(cfg.integrationsEnabled());
        assertFalse(cfg.integrationToggleEnabled());
        assertTrue(cfg.parseEnabled());
        assertFalse(cfg.parseRelationalEnabled());
    }

    @Test
    void rootEnabledFalseDisablesAllSubcommands() {
        CommandsConfig cfg = parse("""
                enabled: false
                subcommands:
                  reload:
                    enabled: true
                  parse:
                    enabled: true
                  parserel:
                    enabled: true
                """);

        assertFalse(cfg.enabled());
        assertFalse(cfg.reloadEnabled());
        assertFalse(cfg.parseEnabled());
        assertFalse(cfg.parseRelationalEnabled());
        assertEquals("flectoneplaceholdercontrol", cfg.primaryName());
        assertEquals(List.of("fpc"), cfg.aliases());
    }

    private static CommandsConfig parse(String yaml) {
        Object loaded = new Yaml().load(yaml);
        return new CommandsConfig(new YamlConfigView(loaded instanceof Map<?, ?> map ? map : Map.of()));
    }
}
