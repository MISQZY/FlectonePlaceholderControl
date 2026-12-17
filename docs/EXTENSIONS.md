# Writing Extension JARs for FlectonePlaceholderControl

FlectonePlaceholderControl supports dropping standalone `.jar` extension files into:

```text
plugins/FlectonePlaceholderControl/extensions/*.jar
```

Similar to PlaceholderAPI expansions, each extension JAR is loaded in an isolated `URLClassLoader`, contributes one or more `PlaceholderModule`s directly into `PlaceholderModuleController`, and can be hot-reloaded without restarting the server via `/fpc extensions reload` (or `/fpc reload`).

---

## Minimal Example

1. Publish the zero-dependency `:api` artifact locally (`./gradlew :api:publishToMavenLocal`) and add it as `compileOnly`:
   ```kotlin
   compileOnly("org.misqzy.flectoneplaceholdercontrol:api:0.1.0")
   ```
2. Implement `PlaceholderExtension`:

```java
package com.example.myextension;

import org.misqzy.flectoneplaceholdercontrol.api.extension.ExtensionContext;
import org.misqzy.flectoneplaceholdercontrol.api.extension.PlaceholderExtension;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;

import java.util.List;
import java.util.Set;

public final class MyStatsExtension implements PlaceholderExtension {

    @Override public String id() { return "my-stats"; }
    @Override public String name() { return "My Stats Extension"; }
    @Override public String version() { return "1.0.0"; }
    @Override public String author() { return "YourName"; }

    // Optional: require another Bukkit plugin to be enabled
    @Override
    public Set<String> requiredPlugins() {
        return Set.of();
    }

    // Optional: obey integrations.yml gating (e.g. "flectonepulse", "luckperms", "vault")
    @Override
    public Set<String> requiredIntegrations() {
        return Set.of();
    }

    @Override
    public List<PlaceholderModule> createModules(ExtensionContext context) {
        return List.of(new MyStatsModule());
    }

    private static final class MyStatsModule implements PlaceholderModule {
        private volatile String label = "Kills";

        @Override public String id() { return "my_stats"; }
        @Override public String descriptionKey() { return "Custom combat stats from MyStatsExtension"; }
        @Override public Set<String> exactKeys() { return Set.of("kills_label"); }

        @Override
        public void configure(ConfigView config) {
            this.label = config.getString("label", "Kills");
        }

        @Override
        public String resolve(String key, PlaceholderContext ctx) {
            return "kills_label".equals(key) ? label : null;
        }
    }
}
```

3. **Discovery** (choose either option):
   - **Recommended (Java SPI)**: add `src/main/resources/META-INF/services/org.misqzy.flectoneplaceholdercontrol.api.extension.PlaceholderExtension` containing:
     ```text
     com.example.myextension.MyStatsExtension
     ```
   - **Zero-config (PAPI-style)**: omit `META-INF/services` — `ExtensionManager` automatically scans the JAR for top-level public non-abstract `PlaceholderExtension` classes (nested classes with `$` are skipped) with a public no-arg constructor.
4. Build your `.jar`, copy it to `plugins/FlectonePlaceholderControl/extensions/`, and run `/fpc extensions reload`.

---

## Automatic Features Every Extension Module Gets

Because extension modules register into `PlaceholderModuleController`, they automatically gain:

- Per-module toggling in `placeholders.yml` (`modules.<id>.enabled: true/false`) and `/fpc module enable|disable <id>`
- Per-module TTL caching (`cache-ttl-ms`), nested PAPI parsing (`parse-papi`), permissions (`permission`, `viewer-permission`, `no-permission-value`), and `disabled-placeholders`
- Standard (`%fpc_<key>%`), relational (`%rel_fpc_<key>%`), and native FlectonePulse (`<fpc:key>`) placeholder dispatch
- Full observability in `/papi info fpc`, `/fpc modules`, `/fpc module info <id>`, `/fpc extensions [info <id>]`, `/fpc stats`, `/fpc parse`, `/fpc parserel`, `/fpc trace`, and `/fpc cache`
- Scoped extension API tracking and clean `URLClassLoader` closing on reload/shutdown (safe to replace JAR files on Windows)
