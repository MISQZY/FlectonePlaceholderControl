# FlectonePlaceholderControl

Modular, configurable PlaceholderAPI addon for **FlectonePulse** (Spigot / Paper / Purpur / Folia).

## Requirements

- **Java 25+**
- **FlectonePulse** (mandatory dependency)
- **PlaceholderAPI** (mandatory dependency)
- Optional integrations (all toggleable in `integrations.yml`): **LuckPerms**, **Vault**, **MiniPlaceholders**

## Configuration Files

- `config.yml` — default `locale`, `locale-by-player` (default `false` so `locale` controls everyone; `true` checks FlectonePulse `/locale` then client locale), theme colors (`<primary>`, `<secondary>`), PlaceholderAPI expansion identifier (`%fpc_<key>%`), nested placeholder depth guard, optional `slow-threshold-ms` profiler warning, external extensions folder/toggle, update checker toggle, and debug logging.
- `placeholders.yml` (plus optional modular overlay files in `placeholders/*.yml`) — global master toggle, `fallback-value`, `cache-max-entries` (Caffeine W-TinyLFU capacity), global `boolean-labels` (`true`/`false`), per-module toggles, `cache-ttl-ms`, `parse-papi`, `permission`, `viewer-permission`, `no-permission-value`, `disabled-placeholders` (exact keys and prefix/wildcard entries), and all **23 built-in modules**:
  - Universal: `static` (with per-locale maps), `proxy` (per-alias TTL, `$1`/`$args`, pipelines, SWR, Circuit Breaker, relational), `pipeline`, `lookup`, `variables` (`variables.yml`, including `pvar_top_name_<key>_<pos>` & `pvar_top_value_<key>_<pos>` leaderboards), `conditional` (`all`/`any`/`not` trees, `days`/`hours` schedules, relational `same-world`/`max-distance`, per-locale outputs), `format` (including CLDR `format_plural_*` and configurable `number-separators`), `progress`, `math`, `time`, `colored_stats` (configurable `reset-tag` and thresholds), `player`, `player_stats` (including `%rel_fpc_distance%` & `%rel_fpc_same_world%`), `server` (TPS 1m/5m/15m, MSPT, RAM, uptime, per-world online), `animation`
  - FlectonePulse: `flectonepulse`, `fp_moderation`, `fp_social`, `fp_playtime` (including `fp_toponline_name_<pos>`), `fp_status`
  - Third-party: `luckperms` (including `lp_in_group_*`, `lp_has_perm_*`, `lp_groups`, `lp_group_expiry_*`), `vault`, `miniplaceholders` (bidirectional: reads MiniPlaceholders AND optionally publishes `<fpc_<key>>` / `<fpc_p:key>` / `<fpc_g:key>` / `<fpc_rel:key>` back into MiniPlaceholders)
- `integrations.yml` — master toggle, FlectonePulse submodule switches (`colors`, `message-dispatch`, `lifecycle-sync`, `native-tags`), and optional third-party plugin switches (`luckperms`, `vault`, `miniplaceholders`). Legacy `integrations.yaml` is migrated automatically with backup.
- `commands.yml` — customizable root command aliases, per-subcommand toggles, and per-list pagination sizes (`per-page`).
- `variables.yml` — atomic persistent runtime store for global (`%fpc_var_<key>%`) and per-player (`%fpc_pvar_<key>%`) variables with optional TTL expiration.
- `localizations/messages_en.yml` & `localizations/messages_ru.yml` — MiniMessage localizations with clickable interactive admin lists, FlectonePulse-style pagination, and deterministic per-key fallback.

## Commands

- `/fpc` / `/fpc help` — permission-filtered, clickable command reference.
- `/fpc reload` — hot-reload configs, localizations, modules, integrations, extensions, and commands.
- `/fpc modules` — inspect all placeholder modules and their live statuses.
- `/fpc module enable|disable|info <id>` — toggle or inspect a module (persisting cleanly to `placeholders.yml` without losing comments).
- `/fpc module key enable|disable <id> <key>` — disable or re-enable a single placeholder key/prefix on a module.
- `/fpc module set <id> <ttl|parse-papi|permission|viewer-permission|no-permission-value> <value>` — update module properties in-game.
- `/fpc static list|set <key> <value>|remove <key>` — manage static placeholders in-game.
- `/fpc proxy list|set <alias> <target> [fallback]|remove <alias>` — manage proxy aliases in-game.
- `/fpc var global|player <target> list|get|set|inc|toggle|del|clear ...` — manage persistent runtime variables with optional TTL (`10m`, `1h`, `7d`).
- `/fpc integrations` & `/fpc integration enable|disable <target>` — inspect or toggle integrations in `integrations.yml`.
- `/fpc extensions [reload|info <id>]` — list, inspect, and hot-reload external placeholder extension JARs in `plugins/FlectonePlaceholderControl/extensions/`.
- `/fpc stats [page|slow|reset]` — view per-module profiler stats, inspect slowest individual placeholder keys, or reset counters.
- `/fpc search <query> [page]` — search placeholders across all modules by keyword with clickable `/fpc parse` suggestions.
- `/fpc parse <key> [player]` / `/fpc parserel <key> <target> [viewer]` / `/fpc parsetext [@player] <text>` — test-resolve standard placeholders, relational placeholders, or full text lines with `%...%`, `{...}`, `<fpc:...>`, and FlectonePulse tags (e.g. `<display_name>`).
- `/fpc watch <expr|stop>` / `/fpc watch every <ms> <expr>` — live ActionBar preview of any placeholder key or formatted text line.
- `/fpc trace <key> [player] [nocache]` — trace matched module, match type (exact/prefix), cache HIT/MISS/BYPASS, context, permission check, and latency.
- `/fpc cache info` / `/fpc cache clear [module <id> | player <name>]` — inspect cache occupancy or surgically invalidate cached entries.
- `/fpc validate [page]` — lint `config.yml` and `placeholders.yml` (localized EN/RU) for invalid regexes, operators, date/number patterns, pipeline steps, inverted thresholds, duplicate keys, and dead disabled entries.
- `/fpc doctor` — single-command diagnostic health check for PlaceholderAPI, FlectonePulse, Vault, LuckPerms, MiniPlaceholders, modules, extensions, and cache.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for architectural details and [docs/EXTENSIONS.md](docs/EXTENSIONS.md) for creating drop-in extension JARs.
