---
title: Faction upgrades
parent: Features
---

# Faction upgrades

Factions can buy permanent levels using their shared bank. Open `/f upgrades` to
view the next level and price, or use `/f upgrades buy <power|regeneration|claims|members>`.

Owners can purchase upgrades. Officers and higher roles also need the
**Purchase upgrades** permission in `/f permissions`. The command permission
`factions.cmd.upgrades` controls access to the menu and command.

## Benefits

- **Power** adds a fixed faction power bonus in POWER mode. In DTR mode it
  increases maximum DTR using the level's `dtr-bonus`. Existing DTR recovers
  toward the new maximum over time.
- **Regeneration** increases online and offline power regeneration and DTR
  recovery by the configured percentage. Existing freeze and event limits apply.
- **Claims** adds claim slots within the global `factions.land.max` ceiling.
- **Members** adds slots to a finite member limit. An unlimited limit stays unlimited.

Levels survive restarts and ownership transfers. On merge, the receiving faction
keeps the highest level of each upgrade. Disbanding removes the levels.

## Configuration

Edit `upgrades.yml` and use `/fa reload` or restart the server. Each level has a
bank price and a total bonus, measured from level zero. Power levels also accept
`dtr-bonus` for DTR mode. Without it, the power bonus is used for both modes.
For example,

```yaml
enabled: true
upgrades:
  power:
    levels:
      - {price: 5000, bonus: 5, dtr-bonus: 0.5}
      - {price: 15000, bonus: 10, dtr-bonus: 1.0}
```

The other sections are `regeneration`, `claims` and `members`. Prices must be
nonnegative. Claim and member bonuses must be whole numbers. If you shorten a
level list, existing purchases retain their stored level and receive the last
configured bonus for that type. Disabling upgrades suspends their benefits while
preserving purchases. Review claim capacity before disabling them, since factions
may become raidable. Faction banks must be enabled for purchases.

Purchases and bank records are saved together. Upgrade levels are cached in
memory and refreshed on purchase and merge. Gameplay checks use the cache.
