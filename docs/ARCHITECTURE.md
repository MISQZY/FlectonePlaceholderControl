# FlectonePlaceholderControl — Architecture

**FlectonePlaceholderControl** is a modular PlaceholderAPI addon for **FlectonePulse** (Spigot / Paper / Purpur / Folia), combining the strongest architectural patterns from **FlectonePulse** and **FlectoneGrowth**:

- **From FlectonePulse**:
  - Hierarchical module lifecycle ([PlaceholderModule](../core/src/main/java/org/misqzy/flectoneplaceholdercontrol/common/module/PlaceholderModule.java) / [PlaceholderModuleController](../core/src/main/java/org/misqzy/flectoneplaceholdercontrol/common/module/PlaceholderModuleController.java), inspired by `ModuleSimple` / `ModuleController`).
  - Central integration gating via `integrations.yml` (master toggle, FlectonePulse submodules, and optional third-party plugin switches; legacy `integrations.yaml` auto-migrates with backup).
  - Programmatic **Cloud Command Builder API** driven by `commands.yml` with hot-reload Brigadier sync.
  - Dependency Injection via **Google Guice** (`@Singleton`, `@Inject`, `Multibinder`) and **Caffeine 3.3.1** W-TinyLFU caching.
  - **FlectonePulse `TaskScheduler`** reused directly for seamless Spigot, Paper, Purpur, and **Folia** scheduling (with Bukkit fallback during reload).
  - Native **FlectonePulse Public API** (`net.flectone.pulse:api`) hooks: default & per-player `<fcolor:N>` (`SEE`/`OUT`), vanish/ignore/moderation/social/playtime/status bridges, `MessageDispatcher` under `ModuleName.ADDON`, native `<fpc:key>` / `<rel_fpc:key>` tags in `MessageFormattingEvent`, and permanent `PulseListener` auto-resync on `ReloadEvent` / `EnableEvent`.
- **From FlectoneGrowth**:
  - Multi-module Gradle layout (`:api` zero-dependency public contract + `:core` platform-agnostic engine + `:minecraft:bukkit` thin Bukkit-API plugin with native Paper Adventure delivery + BungeeCord fallback).
  - Purpose-split YAML configs (`config.yml`, `placeholders.yml`, `integrations.yml`, `commands.yml`, `variables.yml`, `localizations/messages_<locale>.yml`) behind an immutable `ConfigView`.
  - Comment-preserving SnakeYAML `Node`-tree `ConfigMigrator`, `PlaceholdersConfigWriter`, and `IntegrationsConfigWriter` with timestamped backups and atomic file writes.
  - Per-player locale resolution (`Player#getLocale()`) with deterministic per-key fallback to `config.yml`'s `locale` and bundled `en`.
  - Async GitHub tag `UpdateChecker` + delayed join notification for admins.

---

## Module Layout

```text
api/                                           # Pure-JDK public API artifact (zero shaded/runtime deps)
  org.misqzy.flectoneplaceholdercontrol
  ├── api/                                     # FlectonePlaceholderControlAPI (exposed via Bukkit ServicesManager)
  │   └── extension/                           # PlaceholderExtension, ExtensionContext, ExtensionInfo, ExtensionStatus
  └── common/                                  # ConfigView, IntegrationsConfig, IntegrationStatus, MessageLookup, PlaceholderModule, PlaceholderContext, ModuleStatus, ModuleMetrics, Platform, PlatformPlayer, PlayerLookup, Scheduler, ScheduledTask

core/                                          # Platform-agnostic domain, DI, configs, localization, modules, engine
  org.misqzy.flectoneplaceholdercontrol
  ├── api/                                     # FlectonePlaceholderControlAPIImpl
  └── common/
      ├── config/                              # YamlConfigView, CoreConfig, PlaceholdersConfig, CommandsConfig, ConfigBundle, ConfigValidator
      │   └── migration/                       # Comment-preserving SnakeYAML Node-tree migrations, VersionComparator, YamlNodeOps
      ├── di/                                  # CoreModule (Guice Multibinders), FlectonePlaceholderCore (bootstrap/reload/resync/shutdown)
      ├── extension/                           # ExtensionManager, ExtensionClassLoader (isolated JAR loading & scoped API)
      ├── integration/                         # ExternalIntegration, IntegrationRegistry, FlectonePulse/LuckPerms/Vault/MiniPlaceholders bridges
      ├── lang/                                # Messages (MiniMessage + <primary>/<secondary>/<fcolor:N> + rawForDispatch), Pluralizer, TimeFormatter
      ├── log/                                 # PluginLog (rate-limited structured console error logging)
      ├── module/                              # PlaceholderModuleController, PlaceholderCache (Caffeine 3.3.1), PlaceholderPipeline, VariableStore, NativeTagProcessor, PlaceholderInputUtil, NestedPlaceholderParser
      │   └── impl/                            # 23 built-in modules: static, proxy, pipeline, lookup, variables, conditional, format, progress, math, time, colored_stats, player, player_stats, server, animation, flectonepulse, fp_moderation, fp_social, fp_playtime, fp_status, luckperms, vault, miniplaceholders
      └── update/                              # UpdateChecker (GitHub tags)

minecraft/bukkit/                              # Thin Bukkit/Paper/Folia implementation
  org.misqzy.flectoneplaceholdercontrol.bukkit
  ├── FlectonePlaceholderControlPlugin         # Mandatory dependency check (PlaceholderAPI + FlectonePulse), ServicesManager API, generation-guarded async reload
  ├── BukkitModule / BukkitPlatform / ...      # Platform adapters, FlectonePulse TaskScheduler adapter, Guice bindings
  ├── AddonMessages / LegacyText / UpdateNotifier
  ├── command/                                 # Cloud Command Builder API: CommandRegistry, AddonCommand, AdminCommand + admin/{Core,Module,IntegrationExtension,Parse,Crud,CommandSupport}
  ├── config/                                  # ResourceInstaller, YamlFileLoader, ConfigMigrator, YamlFileMutation, PlaceholdersConfigWriter, IntegrationsConfigWriter
  ├── listener/                                # PlayerConnectionListener (join update notify; quit/reload cache cleanup delegated to PAPI Cleanable/Cacheable)
  └── integration/                             # PlaceholderAPIHook (standard + Relational + Cleanable + Cacheable), BukkitNestedPlaceholderParser, BukkitFlectonePulseBridge, FlectonePulseAccess, ColorResolver, MessageDispatcher, LifecycleListener, HealthCheck
      └── external/                            # AbstractPluginIntegration, LuckPermsIntegration, VaultIntegration, MiniPlaceholdersIntegration
```

---

## Placeholder Engine Capabilities

- **Standard, Relational & Native Tags**: `%<identifier>_<key>%`, `%rel_<identifier>_<key>%` (`Relational`), and native FlectonePulse pipeline tags `<fpc:key>` / `<rel_fpc:key>`.
- **Per-Module Controls**: `enabled`, `cache-ttl-ms` (scope-aware monotonic TTL cache with generation stamping and $O(k)$ per-player quit invalidation), `parse-papi` (nested PlaceholderAPI parsing with recursion depth & expansion budget guard), `permission`, `viewer-permission`, `no-permission-value`, and `disabled-placeholders` (exact keys and prefix/wildcard rules).
- **Observability & Diagnostics**: Per-module lock-free profiler (`ModuleMetrics`), `/fpc trace`, `/fpc parsetext`, `/fpc cache info|clear`, `/fpc validate` (`ConfigValidator`), and `/fpc doctor`.
- **Live Persistence**: `/fpc module enable|disable|key|set`, `/fpc static`, `/fpc proxy`, and `/fpc integration enable|disable` mutate `placeholders.yml` / `integrations.yml` preserving comments and hot-reload cleanly; `/fpc var` persists runtime variables atomically to `variables.yml`.
- **Zero-Shadow Pure JAR & Runtime Libraries**: Heavy Maven Central dependencies (Guice, Caffeine, Cloud, Adventure, SnakeYAML) are resolved on demand via Spigot/Paper's native `plugin.yml` `libraries:` loader. No ShadowJar or third-party shaded classes are packaged — only `:api`, `:core`, and `:minecraft:bukkit`.
- **Dynamic Runtime Registration**: External plugins can depend on the zero-dependency `:api` artifact and obtain `FlectonePlaceholderControlAPI` from `Bukkit.getServicesManager()` to register/unregister custom modules, read/write persistent runtime variables, expand nested placeholders safely, inspect metrics/statuses, and invalidate caches.
