package org.misqzy.flectoneplaceholdercontrol.common.lang;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.Test;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.config.YamlConfigView;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class MessagesCatalogTest {

    @Test
    void bundledEnglishAndRussianCatalogsHaveIdenticalKeysAndRenderCleanly() throws Exception {
        String dirProp = System.getProperty("localizations.dir");
        File dir = dirProp != null
                ? new File(dirProp)
                : new File("minecraft/bukkit/src/main/resources/localizations");
        if (!dir.isDirectory()) {
            dir = new File("../minecraft/bukkit/src/main/resources/localizations");
        }
        assertTrue(dir.isDirectory(), "Localizations directory not found: " + dir.getAbsolutePath());

        Map<?, ?> en = loadMap(new File(dir, "messages_en.yml"));
        Map<?, ?> ru = loadMap(new File(dir, "messages_ru.yml"));

        Set<String> enKeys = flattenKeys("", en);
        Set<String> ruKeys = flattenKeys("", ru);

        assertEquals(enKeys, ruKeys, "messages_en.yml and messages_ru.yml must define identical message keys");

        Messages messages = new Messages(
                Map.of("en", new YamlConfigView(en), "ru", new YamlConfigView(ru)),
                "en",
                "<fcolor:1>",
                "<fcolor:2>",
                () -> Map.of(1, "<#A6D8FF>", 2, "<#E2F1FF>")
        );

        for (String key : enKeys) {
            assertNotNull(messages.get("en", key), "Failed to render en key: " + key);
            assertNotNull(messages.get("ru", key), "Failed to render ru key: " + key);
            assertNotNull(messages.rawForDispatch("en", key, Map.of()), "Failed to dispatch en key: " + key);
            assertNotNull(messages.rawForDispatch("ru", key, Map.of()), "Failed to dispatch ru key: " + key);
        }
    }

    @Test
    void perKeyAndDeterministicLocaleFallbackAndRawMarkupThemeWork() {
        ConfigView en = new YamlConfigView(Map.of(
                "greet", "Hello",
                "only_en", "Fallback EN"
        ));
        ConfigView partialDe = new YamlConfigView(Map.of(
                "greet", "Hallo",
                "status_wrap", "Status: <status>"
        ));
        Messages messages = new Messages(
                Map.of("de", partialDe, "en", en),
                "fr",
                "<green>",
                "<yellow>",
                Map::of
        );

        assertTrue(messages.hasLocale("EN"));
        assertTrue(messages.hasLocale("de"));
        // Missing default locale 'fr' deterministically falls back to 'en'
        assertEquals("Hello", messages.raw("fr", "greet"));
        // Missing key in 'de' falls back to 'en'
        assertEquals("Fallback EN", messages.raw("de", "only_en"));
        // Theme tags inside RawMarkup are expanded
        String dispatched = messages.rawForDispatch("de", "status_wrap", Map.of(
                "status", new Messages.RawMarkup("<primary>OK</primary>")
        ));
        assertTrue(dispatched.contains("<green>OK</green>"), "Expected expanded theme tag, got: " + dispatched);
    }

    @Test
    void rendersThemeTagsFcolorsAndRawMarkupCorrectly() {
        ConfigView en = new YamlConfigView(Map.of(
                "entry", "<primary><id></primary> [<status>] <fcolor:1>ok</fcolor:1>"
        ));
        Messages messages = new Messages(
                Map.of("en", en),
                "en",
                "gold",
                "yellow",
                () -> Map.of(1, "<#A6D8FF>")
        );

        Component rendered = messages.get("en", "entry", Map.of(
                "id", "static",
                "status", new Messages.RawMarkup("<green>ENABLED</green>")
        ));
        String plain = flattenText(rendered);
        assertEquals("static [ENABLED] ok", plain);

        String dispatched = messages.rawForDispatch("en", "entry", Map.of(
                "id", "static",
                "status", new Messages.RawMarkup("<green>ENABLED</green>")
        ));
        assertTrue(dispatched.contains("<green>ENABLED</green>"));
        assertTrue(dispatched.contains("<fcolor:1>"));
        assertFalse(dispatched.contains("</fcolor:1>"));
    }

    private static String flattenText(Component component) {
        StringBuilder sb = new StringBuilder();
        if (component instanceof TextComponent text) {
            sb.append(text.content());
        }
        for (Component child : component.children()) {
            sb.append(flattenText(child));
        }
        return sb.toString();
    }

    private static Map<?, ?> loadMap(File file) throws Exception {
        try (InputStreamReader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            Object loaded = new Yaml().load(reader);
            assertInstanceOf(Map.class, loaded);
            return (Map<?, ?>) loaded;
        }
    }

    private static Set<String> flattenKeys(String prefix, Map<?, ?> map) {
        Set<String> keys = new LinkedHashSet<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String key = prefix.isEmpty() ? String.valueOf(entry.getKey()) : prefix + "." + entry.getKey();
            if (entry.getValue() instanceof Map<?, ?> child) {
                keys.addAll(flattenKeys(key, child));
            } else {
                keys.add(key);
            }
        }
        return keys;
    }
}
