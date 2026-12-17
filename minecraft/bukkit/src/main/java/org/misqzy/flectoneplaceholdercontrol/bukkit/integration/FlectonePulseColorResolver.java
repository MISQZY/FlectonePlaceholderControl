package org.misqzy.flectoneplaceholdercontrol.bukkit.integration;

import net.flectone.pulse.config.Message;
import net.flectone.pulse.file.FileFacade;
import org.misqzy.flectoneplaceholdercontrol.common.config.IntegrationsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.log.PluginLog;

import java.util.Map;

/**
 * Reads FlectonePulse's live {@code <fcolor:N>} default palette from
 * {@code FileFacade}, gated on {@code integrations.yml}'s {@code flectonepulse.colors}.
 */
public final class FlectonePulseColorResolver {

    private FlectonePulseColorResolver() {}

    public static Map<Integer, String> resolveDefaultColors(IntegrationsConfig integrations) {
        if (integrations == null || !integrations.flectonePulseColors() || !FlectonePulseAccess.isPluginEnabled()) {
            return Map.of();
        }
        try {
            return Palette.read();
        } catch (RuntimeException | LinkageError e) {
            return Map.of();
        }
    }

    record Summary(String text, boolean problem) {}

    static Summary summarize(IntegrationsConfig integrations) {
        if (!integrations.flectonePulseColors()) return new Summary("colors off", false);
        try {
            Palette.Status status = Palette.status();
            return switch (status.kind()) {
                case UNREACHABLE -> new Summary("colors unavailable", true);
                case DISABLED -> new Summary("colors unavailable (fcolor disabled in FlectonePulse)", true);
                case ACTIVE -> new Summary("colors " + status.size(), false);
            };
        } catch (RuntimeException | LinkageError e) {
            return new Summary("colors unavailable (" + PluginLog.describe(e) + ")", true);
        }
    }

    private static final class Palette {
        enum Kind { UNREACHABLE, DISABLED, ACTIVE }

        record Status(Kind kind, int size) {}

        private Palette() {}

        static Map<Integer, String> read() {
            FileFacade facade = FlectonePulseAccess.tryGet(FileFacade.class);
            if (facade == null) return Map.of();
            Message.Format.FColor fcolor = facade.message().format().fcolor();
            if (fcolor == null || !Boolean.TRUE.equals(fcolor.enable())) return Map.of();
            Map<Integer, String> colors = fcolor.defaultColors();
            return colors != null ? colors : Map.of();
        }

        static Status status() {
            FileFacade facade = FlectonePulseAccess.tryGet(FileFacade.class);
            if (facade == null) return new Status(Kind.UNREACHABLE, 0);
            Message.Format.FColor fcolor = facade.message().format().fcolor();
            if (fcolor == null || !Boolean.TRUE.equals(fcolor.enable())) return new Status(Kind.DISABLED, 0);
            Map<Integer, String> colors = fcolor.defaultColors();
            return new Status(Kind.ACTIVE, colors != null ? colors.size() : 0);
        }
    }
}
