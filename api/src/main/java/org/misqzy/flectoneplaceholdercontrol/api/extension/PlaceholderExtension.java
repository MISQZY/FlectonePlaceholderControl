package org.misqzy.flectoneplaceholdercontrol.api.extension;

import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;

import java.util.List;
import java.util.Set;

/**
 * Entry point for external placeholder extension JARs placed in
 * {@code plugins/FlectonePlaceholderControl/extensions/*.jar} (modeled on
 * PlaceholderAPI's expansion JAR loader).
 *
 * <p>Extensions are discovered either via standard Java SPI
 * ({@code META-INF/services/org.misqzy.flectoneplaceholdercontrol.api.extension.PlaceholderExtension})
 * or automatically by scanning concrete implementations with a public no-arg
 * constructor inside the JAR.</p>
 */
public interface PlaceholderExtension {

    /** Unique lowercase extension identifier (e.g. {@code "rpg-stats"}). */
    String id();

    /** Human-readable display name. */
    default String name() {
        return id();
    }

    /** Extension version string (e.g. {@code "1.0.0"}). */
    String version();

    /** Extension author(s). */
    String author();

    /**
     * Optional server plugin names that must be enabled before this extension
     * loads (checked via {@code Platform#isPluginEnabled(String)}).
     */
    default Set<String> requiredPlugins() {
        return Set.of();
    }

    /**
     * Optional integration IDs from {@code integrations.yml} (e.g.
     * {@code "flectonepulse"}, {@code "luckperms"}, {@code "vault"}) that must
     * be enabled and active for this extension to load.
     */
    default Set<String> requiredIntegrations() {
        return Set.of();
    }

    /**
     * Optional lifecycle hook invoked right after the extension is loaded and
     * before its modules are created.
     */
    default void onLoad(ExtensionContext context) {
    }

    /**
     * Creates the {@link PlaceholderModule} instances contributed by this JAR.
     * Every returned module is managed by {@code PlaceholderModuleController}
     * and can be independently toggled, cached, or configured in
     * {@code placeholders.yml}.
     */
    List<PlaceholderModule> createModules(ExtensionContext context);

    /**
     * Optional lifecycle hook invoked when the extension is unloaded (on
     * {@code /fpc reload}, {@code /fpc extensions reload}, or plugin shutdown).
     */
    default void onUnload() {
    }
}
