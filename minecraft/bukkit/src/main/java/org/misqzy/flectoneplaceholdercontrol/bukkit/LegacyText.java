package org.misqzy.flectoneplaceholdercontrol.bukkit;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.KeybindComponent;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;

/**
 * Local message delivery supporting both Paper/Purpur (via the server's native,
 * unrelocated Adventure {@code Audience} + {@code MiniMessage} bridge) and plain
 * Spigot/CraftBukkit (lossless node-by-node BungeeCord {@link BaseComponent}
 * conversion preserving true RGB, hover, click, translatable, and keybind nodes).
 */
@SuppressWarnings("deprecation")
public final class LegacyText {

    private static final MiniMessage LOCAL_MINI = MiniMessage.miniMessage();
    private static final NativePaperBridge PAPER_BRIDGE = resolveNativePaperBridge();

    private record NativePaperBridge(
            Class<?> audienceClass,
            Class<?> componentLikeClass,
            Object serverMiniMessage,
            Method deserializeMethod,
            Method sendMessageMethod,
            Method sendActionBarMethod
    ) {}

    private LegacyText() {}

    public static void send(CommandSender sender, Component component) {
        if (sender == null || component == null) return;
        NativePaperBridge bridge = PAPER_BRIDGE;
        if (bridge != null && bridge.audienceClass().isInstance(sender)) {
            try {
                // Direct zero-copy delivery when our Adventure Component shares Paper's classloader.
                if (bridge.componentLikeClass().isInstance(component)) {
                    bridge.sendMessageMethod().invoke(sender, component);
                    return;
                }
                String serialized = LOCAL_MINI.serialize(component);
                Object serverComponent = bridge.deserializeMethod().invoke(bridge.serverMiniMessage(), serialized);
                bridge.sendMessageMethod().invoke(sender, serverComponent);
                return;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // Fall back to BungeeCord chat API below
            }
        }
        sender.spigot().sendMessage(toBungee(component));
    }

    public static void sendActionBar(Player player, Component component) {
        if (player == null || component == null) return;
        NativePaperBridge bridge = PAPER_BRIDGE;
        if (bridge != null && bridge.sendActionBarMethod() != null && bridge.audienceClass().isInstance(player)) {
            try {
                if (bridge.componentLikeClass().isInstance(component)) {
                    bridge.sendActionBarMethod().invoke(player, component);
                    return;
                }
                String serialized = LOCAL_MINI.serialize(component);
                Object serverComponent = bridge.deserializeMethod().invoke(bridge.serverMiniMessage(), serialized);
                bridge.sendActionBarMethod().invoke(player, serverComponent);
                return;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // Fall back to BungeeCord chat API below
            }
        }
        player.spigot().sendMessage(ChatMessageType.ACTION_BAR, toBungee(component));
    }

    private static NativePaperBridge resolveNativePaperBridge() {
        try {
            // Dynamic package name ensures relocation never rewrites server-side net.kyori lookups.
            String kyori = String.join(".", "net", "kyori", "adventure");
            Class<?> audienceClass = Class.forName(kyori + ".audience.Audience");
            Class<?> componentLikeClass = Class.forName(kyori + ".text.ComponentLike");
            Class<?> miniMessageClass = Class.forName(kyori + ".text.minimessage.MiniMessage");
            Object serverMini = miniMessageClass.getMethod("miniMessage").invoke(null);
            Method deserialize = miniMessageClass.getMethod("deserialize", String.class);
            Method sendMessage = audienceClass.getMethod("sendMessage", componentLikeClass);
            Method sendActionBar = null;
            try {
                sendActionBar = audienceClass.getMethod("sendActionBar", componentLikeClass);
            } catch (NoSuchMethodException ignored) {
            }
            return new NativePaperBridge(audienceClass, componentLikeClass, serverMini, deserialize, sendMessage, sendActionBar);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    static BaseComponent[] toBungee(Component component) {
        return new BaseComponent[]{convert(component)};
    }

    private static BaseComponent convert(Component component) {
        BaseComponent bungee;
        if (component instanceof net.kyori.adventure.text.TextComponent text) {
            bungee = new TextComponent(text.content());
        } else if (component instanceof TranslatableComponent tr) {
            net.md_5.bungee.api.chat.TranslatableComponent btr = new net.md_5.bungee.api.chat.TranslatableComponent(tr.key());
            for (var arg : tr.arguments()) {
                btr.addWith(convert(arg.asComponent()));
            }
            bungee = btr;
        } else if (component instanceof KeybindComponent kb) {
            bungee = new net.md_5.bungee.api.chat.KeybindComponent(kb.keybind());
        } else {
            bungee = new TextComponent("");
        }
        applyStyle(bungee, component.style());
        applyClick(bungee, component);
        applyHover(bungee, component);
        for (Component child : component.children()) {
            bungee.addExtra(convert(child));
        }
        return bungee;
    }

    private static void applyStyle(BaseComponent bungee, Style style) {
        TextColor color = style.color();
        if (color != null) bungee.setColor(ChatColor.of(color.asHexString()));
        bungee.setBold(decorationState(style, TextDecoration.BOLD));
        bungee.setItalic(decorationState(style, TextDecoration.ITALIC));
        bungee.setUnderlined(decorationState(style, TextDecoration.UNDERLINED));
        bungee.setStrikethrough(decorationState(style, TextDecoration.STRIKETHROUGH));
        bungee.setObfuscated(decorationState(style, TextDecoration.OBFUSCATED));
    }

    private static Boolean decorationState(Style style, TextDecoration decoration) {
        return switch (style.decoration(decoration)) {
            case TRUE -> Boolean.TRUE;
            case FALSE -> Boolean.FALSE;
            case NOT_SET -> null;
        };
    }

    private static void applyClick(BaseComponent bungee, Component component) {
        ClickEvent<?> click = component.clickEvent();
        if (click == null) return;
        if (!(click.payload() instanceof ClickEvent.Payload.Text text)) return;
        net.md_5.bungee.api.chat.ClickEvent.Action bungeeAction = bungeeClickAction(click.action());
        if (bungeeAction == null) return;
        bungee.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(bungeeAction, text.value()));
    }

    private static net.md_5.bungee.api.chat.ClickEvent.Action bungeeClickAction(ClickEvent.Action<?> action) {
        if (action == ClickEvent.Action.OPEN_URL) return net.md_5.bungee.api.chat.ClickEvent.Action.OPEN_URL;
        if (action == ClickEvent.Action.RUN_COMMAND) return net.md_5.bungee.api.chat.ClickEvent.Action.RUN_COMMAND;
        if (action == ClickEvent.Action.SUGGEST_COMMAND) return net.md_5.bungee.api.chat.ClickEvent.Action.SUGGEST_COMMAND;
        if (action == ClickEvent.Action.COPY_TO_CLIPBOARD) return net.md_5.bungee.api.chat.ClickEvent.Action.COPY_TO_CLIPBOARD;
        return null;
    }

    private static void applyHover(BaseComponent bungee, Component component) {
        HoverEvent<?> hover = component.hoverEvent();
        if (hover == null || hover.action() != HoverEvent.Action.SHOW_TEXT) return;
        Component hoverText = (Component) hover.value();
        bungee.setHoverEvent(new net.md_5.bungee.api.chat.HoverEvent(
                net.md_5.bungee.api.chat.HoverEvent.Action.SHOW_TEXT, toBungee(hoverText)));
    }
}
