---
title: PlaceholderAPI
parent: Integrations
nav_order: 2
---

# PlaceholderAPI Integration

PlaceholderAPI exposes PvPIndex Factions values for scoreboards, chat formats, and other plugins.

## Config Keys

- `integrations.placeholderapi`

- `placeholders.cache-seconds`

## Caching

Resolved values are cached per player and placeholder for `placeholders.cache-seconds` (default `5`;
`0` disables caching). Faction join, leave, create, disband, claim, unclaim and bank events clear the cache
immediately. Other changes, such as power regeneration or role edits, appear once the TTL expires.

## Setup

1. Install PlaceholderAPI.
2. Set `integrations.placeholderapi: true` in `config.yml`.
3. Restart the server.

The expansion is registered automatically when PlaceholderAPI is present.

## Placeholder List

See the dedicated placeholder reference:

- [Available Placeholders](placeholders.md)
