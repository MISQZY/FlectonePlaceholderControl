package org.misqzy.flectoneplaceholdercontrol.common.extension;

import java.net.URL;
import java.net.URLClassLoader;

/**
 * Isolated {@link URLClassLoader} for a single extension JAR.
 *
 * <p>Delegates first to the plugin's parent classloader so extensions share the
 * host plugin's API types ({@code PlaceholderExtension}, {@code PlaceholderModule},
 * Bukkit/FlectonePulse APIs) while keeping each extension's own classes isolated
 * and releasable via {@link #close()} on reload/shutdown.</p>
 */
final class ExtensionClassLoader extends URLClassLoader {

    static {
        ClassLoader.registerAsParallelCapable();
    }

    ExtensionClassLoader(URL jarUrl, ClassLoader parent) {
        super(new URL[]{jarUrl}, parent);
    }
}
