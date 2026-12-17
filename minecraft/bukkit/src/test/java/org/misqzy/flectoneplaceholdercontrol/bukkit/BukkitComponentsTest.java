package org.misqzy.flectoneplaceholdercontrol.bukkit;

import net.kyori.adventure.text.Component;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.KeybindComponent;
import net.md_5.bungee.api.chat.TranslatableComponent;
import org.junit.jupiter.api.Test;
import org.misqzy.flectoneplaceholdercontrol.common.config.YamlConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

final class BukkitComponentsTest {

    @Test
    void addonMessagesMatchesRegionalLocaleBeforeLanguagePrefix() {
        Messages messages = new Messages(
                Map.of(
                        "en", new YamlConfigView(Map.of("k", "en")),
                        "pt", new YamlConfigView(Map.of("k", "pt")),
                        "pt_br", new YamlConfigView(Map.of("k", "pt_br")),
                        "ru", new YamlConfigView(Map.of("k", "ru"))
                ),
                "en",
                "<green>",
                "<yellow>",
                Map::of
        );

        assertEquals("pt_br", AddonMessages.matchLocale(messages, "pt_BR"));
        assertEquals("pt_br", AddonMessages.matchLocale(messages, "pt-BR"));
        assertEquals("pt", AddonMessages.matchLocale(messages, "pt_PT"));
        assertEquals("ru", AddonMessages.matchLocale(messages, "ru_RU"));
        assertNull(AddonMessages.matchLocale(messages, "ja_JP"));
    }

    @Test
    void legacyTextBungeeConversionPreservesTranslatableAndKeybindComponents() {
        Component tr = Component.translatable("commands.help.failed");
        BaseComponent[] trBungee = LegacyText.toBungee(tr);
        assertEquals(1, trBungee.length);
        assertInstanceOf(TranslatableComponent.class, trBungee[0]);
        assertEquals("commands.help.failed", ((TranslatableComponent) trBungee[0]).getTranslate());

        Component kb = Component.keybind("key.jump");
        BaseComponent[] kbBungee = LegacyText.toBungee(kb);
        assertEquals(1, kbBungee.length);
        assertInstanceOf(KeybindComponent.class, kbBungee[0]);
        assertEquals("key.jump", ((KeybindComponent) kbBungee[0]).getKeybind());
    }
}
