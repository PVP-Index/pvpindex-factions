---
title: Running Standalone
parent: Integrations
nav_order: 10
---

# Running Standalone

PvPIndex Factions needs only Paper. Every integration below is a soft dependency: if the provider
plugin is missing the feature turns itself off, the plugin logs one line at startup, and everything
else keeps working.

| Provider | Without it |
| --- | --- |
| TeamsAPI | Internal services are used directly; no TeamsAPI provider is registered. |
| Vault / EzEconomy | Economy features (costs, banks, taxes) are disabled. |
| WorldGuard / WorldEdit | No-op territory guard and no region sync. |
| PlaceholderAPI | No placeholders are registered. |
| EssentialsX | No home/warp teleport interop. |
| dynmap | No territory layer. |
| DiscordSRV | No Discord broadcasts. |
| EzCountdown | Announcements are sent as chat only. |
| LWC / LWCX | No chest-protection interop. |

## How it is enforced

- Only dedicated adapter classes may reference a provider API. Everything else sees a no-op
  implementation or a provider-free interface.
- The adapter is chosen only after a plugin presence check, and linkage errors while loading an
  adapter are caught and treated as "provider absent".
- `OptionalDependencyIsolationTest` scans the compiled classes and fails the build if a non-adapter
  class references an optional API. `StandaloneWithoutOptionalDependenciesTest` loads the
  integration classes through a class loader that hides every provider package.

When adding an integration, keep provider imports inside its adapter class and extend the allow-list
in `OptionalDependencyIsolationTest`.
