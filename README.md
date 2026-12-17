<div align="center">
  <img src="icon.png" alt="FlectonePlaceholderControl" width="128">
  <br><br>
  <img src="https://flectone.net/assets/badges/bukkit.webp" alt="bukkit">
  <img src="https://flectone.net/assets/badges/spigot.webp" alt="spigot">
  <img src="https://flectone.net/assets/badges/paper.webp" alt="paper">
  <img src="https://flectone.net/assets/badges/purpur.webp" alt="purpur">
  <img src="https://flectone.net/assets/badges/folia.webp" alt="folia">

  <h1>FlectonePlaceholderControl – Every Placeholder Under Your Control!</h1>
</div>

## What Is FlectonePlaceholderControl?

**FlectonePlaceholderControl** is a modular placeholder engine and **PlaceholderAPI** addon built specifically for **FlectonePulse** servers. It brings all custom, dynamic, conditional, relational, and integration placeholders under one unified, high-performance system. Clean defaults out of the box, deep per-module governance for large servers.

### Why FlectonePlaceholderControl?

| Feature | FlectonePlaceholderControl | Typical PAPI expansion |
|---|:---:|:---:|
| Native integration with FlectonePulse (`<fcolor:N>`, dispatch, `<fpc:...>`, lifecycle sync) | ✅ | ❌ |
| Works on Bukkit, Spigot, Paper, Purpur, and Folia | ✅ | ⚠️ (often no Folia) |
| Lightweight zero-shadow JAR (dependencies resolved via `plugin.yml` `libraries`) | ✅ | ❌ |
| 23 toggleable built-in modules with per-key disabling & permissions | ✅ | ❌ |
| Bounded Caffeine W-TinyLFU caching, Stale-While-Revalidate & Circuit Breaker | ✅ | ❌ |
| Nested placeholders (`%...%`, `{...}`, `<fpc:...>`, FlectonePulse tags) with recursion guard | ✅ | ⚠️ (limited) |
| Modular overlay configs (`placeholders/*.yml`) with comment-preserving migrations | ✅ | ❌ |
| Bidirectional MiniPlaceholders bridge (read AND publish native tags) | ✅ | ❌ |
| Interactive clickable admin UI, search, per-key slow profiler, trace & ActionBar watch | ✅ | ❌ |
| Drop-in JAR extension system (`extensions/*.jar`) with hot-reload | ✅ | ⚠️ (varies) |
| Open source & completely free | ✅ | ⚠️ (often freemium) |

### Requirements

- **Java 21** or higher
- **[FlectonePulse](https://github.com/Flectone/FlectonePulse)** (mandatory dependency)
- **[PlaceholderAPI](https://github.com/PlaceholderAPI/PlaceholderAPI)** (mandatory dependency)

| Platform | Supported Versions |
|---|---|
| **Bukkit / Spigot / Paper / Purpur / Folia** | 1.20.5 – Latest |

### Configuration Files

| File | Purpose |
|---|---|
| `config.yml` | Default locale, `locale-by-player`, theme colors, PAPI identifier, nested depth, slow threshold, extensions & debug |
| `placeholders.yml` | Global toggle, cache capacity, `boolean-labels`, and all 23 placeholder modules |
| `placeholders/*.yml` | Optional modular overlay files deep-merged alphabetically on top of `placeholders.yml` |
| `integrations.yml` | FlectonePulse feature switches and optional third-party plugin switches |
| `commands.yml` | Custom root command aliases, per-subcommand toggles, and pagination sizes |
| `variables.yml` | Atomic persistent storage for global and per-player runtime variables with TTL |
| `localizations/*.yml` | MiniMessage localizations (`messages_en.yml`, `messages_ru.yml`, or custom locales) |

## 🧩 23 Modular Placeholder Packs

Every module can be toggled, cached (`cache-ttl-ms`), permission-gated (`permission`, `viewer-permission`), or partially trimmed (`disabled-placeholders`) independently.

| Category | Modules | What They Provide |
|---|---|---|
| ⚙️ **Core & Logic** | `static`, `proxy`, `pipeline`, `lookup`, `conditional`, `variables` | Per-locale static keys, governed PAPI aliases (`$1`/`$args`, SWR, Circuit Breaker), multi-step pipelines, switch tables, boolean/schedule/relational rules, persistent variables & numeric leaderboards (`pvar_top_*`) |
| ✨ **Formatting & Visuals** | `format`, `progress`, `math`, `time`, `colored_stats`, `animation` | Compact numbers, CLDR plurals, text transforms, progress bars, safe math evaluator, timezones & countdowns, threshold-colored TPS/ping/health/food, frame animations & random lists |
| 🌍 **Server & Player** | `player`, `player_stats`, `server` | Localized player state, health/food/XP/coords/biome/compass/hand, relational distance & same-world, TPS (1m/5m/15m), MSPT, RAM, uptime & per-world online |
| 💙 **FlectonePulse** | `flectonepulse`, `fp_moderation`, `fp_social`, `fp_playtime`, `fp_status` | Ready state, `fcolor` palette, vanish, relational ignore/visibility, mutes/bans/warns, mail/nickname/chat/AFK/stream badges, playtime & top online, visible online & maintenance |
| 🔗 **Third-Party** | `luckperms`, `vault`, `miniplaceholders` | Groups, prefixes/suffixes, weights, meta & expiry; economy balances & chat/groups; bidirectional MiniPlaceholders bridge |

## 🏷️ Native Tags & Nested Placeholders

Use standard PlaceholderAPI syntax (`%fpc_<key>%` / `%rel_fpc_<key>%`) anywhere, or native tags (`<fpc:key>` / `<rel_fpc:key>`) directly inside FlectonePulse messages. Dynamic modules resolve nested `%...%`, `{...}`, `<fpc:...>`, and FlectonePulse message tags (such as `<display_name>`) with built-in recursion depth and expansion budget protection.

```yaml
modules:
  pipeline:
    entries:
      clean_nick:
        source: '<display_name>'
        steps: ['strip', 'trim:12', 'upper']
```

## 🛠️ Interactive Admin Tools

All lists use FlectonePulse-style pagination with clickable actions (copy placeholder to clipboard, 1-click test, inline toggle, and tab-completion).

| Command | Purpose |
|---|---|
| `/fpc reload` | Async hot-reload of configs, overlays, localizations, modules, variables & extensions with automatic config validation |
| `/fpc modules` / `/fpc module <info\|enable\|disable\|key\|set>` | Inspect, toggle, or tune modules and individual keys in-game |
| `/fpc search <query>` | Ranked keyword search across all modules with copy-to-clipboard and 1-click test |
| `/fpc parse` / `parserel` / `parsetext [@player]` / `trace [nocache]` | Resolve standard, relational, or full text lines and trace module match, cache state & latency |
| `/fpc watch <expr\|stop>` / `watch every <ms> <expr>` | Live ActionBar preview for animations, bars, timers, and stats |
| `/fpc static` / `/fpc proxy` / `/fpc var` | In-game management for static keys, proxy aliases, and persistent runtime variables (`set`, `inc`, `toggle`, `del`, `clear`) |
| `/fpc stats [slow\|reset]` / `/fpc cache <info\|clear>` | Per-module & slowest-key latency profiler and surgical cache invalidation |
| `/fpc integrations` / `/fpc extensions` / `/fpc validate` / `/fpc doctor` | Toggle integrations, hot-reload extension JARs, lint configs, and run a full health check |

## 📦 Drop-in Extensions

Place third-party extension JARs in `plugins/FlectonePlaceholderControl/extensions/` to register custom placeholder modules with isolated classloading, clean hot-reload (`/fpc extensions reload`), and full integration with caching, permissions, profiling, and `/fpc search`.

## 🤝 Integrations

| Plugin | What It Adds |
|---|---|
| 💙 **[FlectonePulse](https://github.com/Flectone/FlectonePulse)** | Palette `<fcolor:N>`, message dispatch, lifecycle sync, native `<fpc:...>` tags & 5 dedicated placeholder modules |
| 🧩 **[PlaceholderAPI](https://github.com/PlaceholderAPI/PlaceholderAPI)** | Standard & relational expansion registration (`%fpc_*%`, `%rel_fpc_*%`) and nested placeholder parsing |
| 🛡️ **[LuckPerms](https://luckperms.net/)** | Prefix, suffix, primary group, weight, meta, group membership, permissions & expiry with offline caching |
| 💰 **[Vault](https://github.com/MilkBowl/Vault)** | Economy balance formatting, chat prefix/suffix, and permission groups |
| 🏷️ **[MiniPlaceholders](https://github.com/MiniPlaceholders/MiniPlaceholders)** | Read MiniPlaceholders tags (`%fpc_mp_*%`) and optionally publish `<fpc_*>` tags back to all MiniMessage plugins |

## 🙏 Acknowledgments

FlectonePlaceholderControl is built on these projects:

- 🏗️ **[Google Guice](https://github.com/google/guice)** – dependency injection
- ⚡ **[Caffeine](https://github.com/ben-manes/caffeine)** – high-throughput W-TinyLFU caching
- 🎨 **[Adventure](https://github.com/KyoriPowered/adventure)** – MiniMessage & component formatting
- ⌨️ **[Cloud](https://github.com/Incendo/cloud)** – programmatic command framework & tab completion
- ⏱️ **[Universal Scheduler](https://github.com/Anon8281/UniversalScheduler)** – Spigot / Paper / Folia task scheduling
- 📄 **[SnakeYAML](https://bitbucket.org/snakeyaml/snakeyaml)** – comment-preserving YAML configuration
- 💙 **[FlectonePulse](https://github.com/Flectone/FlectonePulse)** – core ecosystem & design inspiration
