package org.misqzy.flectoneplaceholdercontrol.bukkit.integration.external;

import com.google.inject.Singleton;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.integration.MiniPlaceholdersBridge;
import org.misqzy.flectoneplaceholdercontrol.common.log.PluginLog;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.UUID;

/**
 * MiniPlaceholders integration controlled via {@code integrations.yml}
 * ({@code integrations.miniplaceholders.enabled}).
 *
 * <p>Uses reflection over the server's unrelocated Adventure/MiniPlaceholders
 * public interfaces (built with dynamic package names so Shadow's {@code net.kyori}
 * relocation never rewrites them). Supports both MiniPlaceholders v3 and v2 APIs
 * and configurable output format ({@code minimessage} or {@code plain}).</p>
 */
@Singleton
public final class MiniPlaceholdersIntegration extends AbstractPluginIntegration implements MiniPlaceholdersBridge {

    private record Handles(
            boolean v3Api,
            Class<?> audienceOrPointeredClass,
            Method globalPlaceholders,
            Method audienceGlobalPlaceholders,
            Object miniMessageResolverInstance,
            Method deserializeWithResolver,
            Method deserializeWithPointerAndResolver,
            Object plainSerializerInstance,
            Method serializePlain,
            Object miniMessageSerializerInstance,
            Method serializeMiniMessage
    ) {}

    private volatile Handles handles;
    private volatile boolean plainOutput;
    private volatile String lastHookError = "";

    @Override
    public String id() {
        return "miniplaceholders";
    }

    @Override
    public String pluginName() {
        return "MiniPlaceholders";
    }

    public String lastHookError() {
        return lastHookError;
    }

    @Override
    protected boolean onHook(ConfigView config) {
        updateOutputFormat(config);
        try {
            // Dynamic class names prevent Shadow from relocating server-side net.kyori references.
            String kyori = String.join(".", "net", "kyori", "adventure");
            Class<?> mpClass = Class.forName("io.github.miniplaceholders.api.MiniPlaceholders");
            Class<?> tagResolverClass = Class.forName(kyori + ".text.minimessage.tag.resolver.TagResolver");
            Class<?> miniMessageClass = Class.forName(kyori + ".text.minimessage.MiniMessage");
            Class<?> miniMessageBuilderClass = Class.forName(kyori + ".text.minimessage.MiniMessage$Builder");
            Class<?> componentClass = Class.forName(kyori + ".text.Component");
            Class<?> plainClass = Class.forName(kyori + ".text.serializer.plain.PlainTextComponentSerializer");

            // Resolve methods on the PUBLIC interface MiniMessage$Builder (never package-private BuilderImpl).
            Object emptyResolver = tagResolverClass.getMethod("empty").invoke(null);
            Object mmBuilder = miniMessageClass.getMethod("builder").invoke(null);
            miniMessageBuilderClass.getMethod("tags", tagResolverClass).invoke(mmBuilder, emptyResolver);
            Object miniMessageResolver = miniMessageBuilderClass.getMethod("build").invoke(mmBuilder);

            Object defaultMiniMessage = miniMessageClass.getMethod("miniMessage").invoke(null);
            Method serializeMini = miniMessageClass.getMethod("serialize", componentClass);
            Object plainSerializer = plainClass.getMethod("plainText").invoke(null);
            Method serializePlain = plainClass.getMethod("serialize", componentClass);
            Method deserializeResolver = miniMessageClass.getMethod("deserialize", String.class, tagResolverClass);

            // Probe MiniPlaceholders v3 API first, then fall back to v2 API.
            Handles resolved = tryBindV3(mpClass, kyori, miniMessageClass, tagResolverClass,
                    miniMessageResolver, deserializeResolver, plainSerializer, serializePlain, defaultMiniMessage, serializeMini);
            if (resolved == null) {
                resolved = tryBindV2(mpClass, kyori,
                        miniMessageResolver, deserializeResolver, plainSerializer, serializePlain, defaultMiniMessage, serializeMini);
            }
            if (resolved == null) {
                this.handles = null;
                this.lastHookError = "Unsupported MiniPlaceholders API version";
                return false;
            }

            this.handles = resolved;
            this.lastHookError = "";
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            this.handles = null;
            this.lastHookError = PluginLog.describe(e);
            return false;
        }
    }

    @Override
    public boolean reload(ConfigView config) {
        updateOutputFormat(config);
        if (isAvailable()) {
            return true;
        }
        return super.reload(config);
    }

    private void updateOutputFormat(ConfigView config) {
        String fmt = config != null ? config.getString("output-format", "minimessage").trim().toLowerCase(Locale.ROOT) : "minimessage";
        this.plainOutput = "plain".equals(fmt);
    }

    private static Handles tryBindV3(Class<?> mpClass, String kyori, Class<?> miniMessageClass,
                                     Class<?> tagResolverClass, Object mmResolver, Method deserializeResolver,
                                     Object plainSerializer, Method serializePlain,
                                     Object defaultMm, Method serializeMini) {
        try {
            Class<?> pointeredClass = Class.forName(kyori + ".pointer.Pointered");
            Method globalMethod = mpClass.getMethod("globalPlaceholders");
            Method audienceGlobalMethod = mpClass.getMethod("audienceGlobalPlaceholders");
            Method deserializePointer = miniMessageClass.getMethod("deserialize", String.class, pointeredClass, tagResolverClass);
            return new Handles(true, pointeredClass, globalMethod, audienceGlobalMethod,
                    mmResolver, deserializeResolver, deserializePointer,
                    plainSerializer, serializePlain, defaultMm, serializeMini);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    private static Handles tryBindV2(Class<?> mpClass, String kyori, Object mmResolver, Method deserializeResolver,
                                     Object plainSerializer, Method serializePlain,
                                     Object defaultMm, Method serializeMini) {
        try {
            Class<?> audienceClass = Class.forName(kyori + ".audience.Audience");
            Method globalMethod = mpClass.getMethod("getGlobalPlaceholders");
            Method audienceGlobalMethod = mpClass.getMethod("getAudienceGlobalPlaceholders", audienceClass);
            return new Handles(false, audienceClass, globalMethod, audienceGlobalMethod,
                    mmResolver, deserializeResolver, null,
                    plainSerializer, serializePlain, defaultMm, serializeMini);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    @Override
    protected void onUnhook() {
        this.handles = null;
        this.lastHookError = "";
    }

    @Override
    public boolean isAvailable() {
        return isHooked() && handles != null;
    }

    @Override
    public String resolve(UUID playerUuid, String tagName) {
        Handles h = handles;
        if (!isHooked() || h == null || tagName == null || tagName.isBlank()) return null;
        if (tagName.indexOf('<') >= 0 || tagName.indexOf('>') >= 0) return null;

        String template = "<" + tagName + ">";
        try {
            Player player = playerUuid != null ? Bukkit.getPlayer(playerUuid) : null;
            Object component;
            if (player != null && h.audienceOrPointeredClass().isInstance(player)) {
                if (h.v3Api()) {
                    Object resolver = h.audienceGlobalPlaceholders().invoke(null);
                    component = h.deserializeWithPointerAndResolver().invoke(h.miniMessageResolverInstance(), template, player, resolver);
                } else {
                    Object resolver = h.audienceGlobalPlaceholders().invoke(null, player);
                    component = h.deserializeWithResolver().invoke(h.miniMessageResolverInstance(), template, resolver);
                }
            } else {
                Object resolver = h.globalPlaceholders().invoke(null);
                component = h.deserializeWithResolver().invoke(h.miniMessageResolverInstance(), template, resolver);
            }
            String plain = (String) h.serializePlain().invoke(h.plainSerializerInstance(), component);
            if (template.equals(plain)) return null;
            if (plainOutput) return plain;
            return (String) h.serializeMiniMessage().invoke(h.miniMessageSerializerInstance(), component);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }
}
