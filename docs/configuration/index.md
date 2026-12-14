---
title: Configuration
nav_order: 4
has_children: true
---

# Configuration

Configuration is split into focused files:

- `config.yml` for gameplay, economy, power, claim behavior and integrations
- `database.yml` for storage backend and DB connection settings
- `messages.yml` for localization/translations
- `gui.yml` for `/f` GUI structure and actions

## Startup validation

On startup the plugin validates `config.yml`, `roles.yml`, `gui.yml` and `notifications.yml`.
Problems are logged as `WARN` (missing key) or `ERROR` (wrong type, out-of-range value, unknown
enum value, unknown material, bad menu reference) in the form `[file] path: message`. Invalid
values fall back to their defaults in memory; the file on disk is never rewritten and the
server still starts. Check the console after editing config files.

Use `/fa reload` after text/config edits where supported; restart when in doubt.

## Full key reference

For a complete key-by-key reference (description + example), see:

- [Full Configuration Reference](reference.md)
