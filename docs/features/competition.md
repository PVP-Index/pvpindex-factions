# Faction competition

Competition adds control points, seasonal leaderboards and formal faction wars. It is
enabled by default in `competition.yml`. No points are created until an administrator
defines them. Reload the plugin with `/fa reload` after editing the file.

## Control points

Define points by world name and chunk coordinates. A radius of one covers a square
of nine chunks. Players need to belong to a faction. Capture progress resets when
multiple factions are present or the minimum player count is not met. An owner
receives holding points only while its members occupy the point without opposition.
Ownership survives restarts. Capture progress starts again after a restart.

```yaml
points:
  citadel:
    world: world
    chunk-x: 0
    chunk-z: 0
    radius-chunks: 1
    capture-seconds: 60
    minimum-players: 2
    capture-points: 10
    hold-points: 1
    hold-interval-seconds: 60
```

Use `/f competition points` for ownership and capture status. The player-only
`/f competition map` shows nearby point chunks, with `@` for your position and
`P` for a point. Points can overlap. Rapid recaptures change ownership but award no capture or war score until the configured capture score cooldown has elapsed.

## Seasons

`/f competition season` shows the current top ten. `/f competition history` lists
recent seasons and their IDs. Use `/f competition season <id>` to view a past
leaderboard. Configurable scoring covers captures, holding, war kills and war wins.
The default season lasts 30 days. `/f competition rollover` requires
`factions.admin` and starts a new season immediately.

Set `seasons.bank-rewards` to a list such as `[1000, 500, 250]` to pay the top
three faction banks when a season closes. Rewards require the faction bank to be
enabled. Unpaid rewards remain pending until banking is available. The optional
reset settings clear point ownership and cancel open wars at rollover. Factions,
members and land claims are preserved.

With EzSeasons installed and `ezseasons.sync-resets` enabled, an EzSeasons reset
starts a competition season. The configured duration also applies when EzSeasons is installed, so seasons still advance if its schedule is disabled.
The integration does not trigger an EzSeasons reset when competition is rolled
over manually.

## Wars

Owners and officers can use `/f competition declare <faction>`. The defending
faction can use `/f competition accept <faction>` or
`/f competition decline <faction>`. `/f competition wars` lists recent wars.
Accepted wars run for the configured duration. Kills between opponents and captures
of an opponent's control point award war score. At expiry the higher score wins,
and equal scores draw. Existing PvP and territory protections still apply.

Repeated kills between the same two players share a cooldown in both directions.
Players with the same connection address cannot score kills against each other.
The pair cooldown limits repeated declarations. Review these settings for servers
where many players share an address.

## Storage and performance

Movement checks use a chunk index and cached faction membership. Capture checks run
once per second. Changed state is persisted in batches every 30 seconds and on
shutdown. An abrupt crash can lose changes since the last flush. Historical
leaderboards and wars remain in the database.
