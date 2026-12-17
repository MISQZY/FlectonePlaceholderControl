package org.misqzy.flectoneplaceholdercontrol.api.extension;

import org.misqzy.flectoneplaceholdercontrol.api.FlectonePlaceholderControlAPI;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.config.IntegrationsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.lang.MessageLookup;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;

import java.io.File;
import java.util.logging.Logger;

/**
 * Runtime context handed to a {@link PlaceholderExtension} on load.
 */
public interface ExtensionContext {

    /** Dedicated data folder for this extension ({@code extensions/<id>/}). */
    File dataFolder();

    /** Logger for diagnostic output. */
    Logger logger();

    /** Host platform abstraction (scheduler, plugin checks, server telemetry). */
    Platform platform();

    /** Public FlectonePlaceholderControl API handle. */
    FlectonePlaceholderControlAPI api();

    /** Reads {@code modules.<moduleId>} from the currently loaded {@code placeholders.yml}. */
    ConfigView moduleConfig(String moduleId);

    /** Current {@code integrations.yml} snapshot. */
    IntegrationsConfig integrations();

    /** Relocation-safe, string-based localization catalog. */
    MessageLookup messages();
}
