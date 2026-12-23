---
title: Faction missions
parent: Features
---

# Faction missions

Members share daily and weekly objectives. Use `/f missions` to see progress,
contributors and bank rewards. Click a mission for its contribution leaderboard,
or use the leaderboard button for totals across current daily and weekly missions.
The permission is `factions.cmd.missions`.

## Configuration

Edit `missions.yml` in the plugin data folder and run `/fa reload`.
The plugin creates this file on first startup. The file includes examples.

| Setting | Purpose |
| --- | --- |
| `enabled` | Enable or disable tracking and the menu. |
| `schedule.timezone`, `reset-hour`, `week-start` | Calendar reset timezone, local hour and weekday. |
| `schedule.daily-count`, `weekly-count` | Number selected per faction, up to 100 per period. |
| `scaling.enabled` | Scale new targets using recently active faction members. |
| `scaling.active-days` | Activity window for counting members. |
| `scaling.refresh-seconds` | Minimum interval between cached member-count refreshes. |
| `scaling.base-members` | Member count at or below which targets use the base value. |
| `scaling.per-extra-member` | Additional multiplier per active member above the base. |
| `scaling.max-multiplier` | Maximum target multiplier. |
| `scaling.rewards` | Apply the same multiplier to bank rewards. |
| `anti-abuse.persist-cooldowns` | Save remembered subjects with progress. |
| `persistence.flush-seconds` | Interval for saving changed progress and paying rewards. |
| `persistence.retention-days` | How long completed and inactive records are retained. |
| `anti-abuse.allowed-game-modes` | Eligible game modes. An empty list allows all. |
| `anti-abuse.minimum-account-age-hours` | Minimum time since the server first saw an account. |
| `anti-abuse.limit-shared-ip` | Allow one contributor per connection address per mission. |
| `anti-abuse.reject-same-ip-kills` | Exclude kills between players sharing an address. |
| `anti-abuse.max-contributors` | Bound the number of stored contributors per mission. |
| `anti-abuse.deduplication-capacity` | Maximum remembered subjects per faction and period. |

Each entry under `missions` has a unique lowercase ID. Set `name`, `type`,
`period` (DAILY or WEEKLY), `target`, `weight` and `reward.bank`.
Supported types include ENEMY_KILL, CLAIM, BLOCK_BREAK, BLOCK_PLACE,
ORE_MINE, DEFEND_TERRITORY, DEFEND_RAID, RAID_WIN, RAID_DEFENSE_WIN and HOLD_CLAIMS.
Optional `description` and `icon` customize the menu. The icon is a Bukkit
item material. Optional `worlds` and `materials` lists restrict eligible actions.
`own-territory: true` restricts block actions to faction land. Claims count
only unclaimed land, excluding overclaims. Enemy kills require an enemy relation.

Per-mission `anti-abuse.min-contributors` requires distinct members.
`member-cap` limits each member's contributions, with 0 meaning unlimited.
`repeat-cooldown-seconds` limits repeated actions on the same block,
chunk or victim. With `faction-wide: true`, the cooldown is shared across
members. Set `once-per-subject: true` to count each subject once per period.
For enemy kills, `distinct-enemy-factions: true` counts at most one kill per
enemy faction per mission. These options use the same bounded subject store.
When full, new subjects are rejected until expired entries can be removed.
Increase `deduplication-capacity` for busy factions. With persistence disabled,
or a crash before the next flush, remembered subjects can be lost.

## Chains and difficulty

Set `next` to another enabled mission ID to unlock it when the current
mission completes. Both missions must use the same period. Only chain roots
participate in weighted selection. Each tier has its own target and reward.
Chains reset with the period. Cycles and multiple parents are rejected.

For example, the following entries belong under `missions`.

```yaml
bronze:
  type: CLAIM
  period: DAILY
  target: 5
  reward: {bank: 100}
  next: silver
  anti-abuse: {once-per-subject: true}
silver:
  type: CLAIM
  period: DAILY
  target: 10
  reward: {bank: 250}
  anti-abuse: {once-per-subject: true}
```

Difficulty uses the cached count of members with recent recorded activity.
The multiplier is 1 plus the number above `base-members` times
`per-extra-member`, capped at `max-multiplier`. Targets and member caps
are rounded up. Set `scaling: false` on an individual mission to opt out.
The faction's active count is fixed when its period is first created and
also applies to subsequent tiers. Existing periods retain their saved values.

Selections are weighted without replacement. Active targets, rewards and
required contributor counts are saved when selected. Names, filters and
anti-abuse settings use the current configuration after reload. Removing an
active definition stops its progress. Choose achievable contributor requirements
and caps for your server's typical faction size.

## Operations

Rewards are credited to the faction bank in the same transaction as progress.
If banking is disabled, completed rewards remain pending until banking is
enabled and the plugin is reloaded. Progress since the last flush can be lost
on an unexpected shutdown. A normal shutdown flushes pending changes.

Shared-address checks are optional because households and shared networks
can include legitimate players. Address fingerprints are stored with
contributors when enabled. Proxies must expose the correct client addresses
for these checks to be useful. Account age and address checks cannot reliably
identify all alternate accounts.

Disbanding removes mission records. On merge, the receiving faction retains its
missions and the dissolved faction's records are removed.

## Upgrading an existing missions.yml

Add the `scaling` section and `anti-abuse.persist-cooldowns` setting from the
bundled example to enable scaling and configure persistence. Existing files
are preserved on startup. Add `next` links and tier definitions to opt into
chains. Database columns are added automatically. Back up the database before
upgrading. Existing contributions without saved names display UUIDs until
those players contribute again.

## Territory, ore and raid objectives

- `ORE_MINE` counts broken ore blocks, including deepslate variants and ancient
  debris. Use `materials` to restrict the ore list. Set `once-per-subject`
  to prevent repeated credit at the same position. Player-placed ores also
  count at new positions, so consider other server anti-farming controls.
- `DEFEND_TERRITORY` counts an enemy player defeated inside the faction's land.
  `DEFEND_RAID` additionally requires the defending faction to be marked raidable.
- `RAID_WIN` credits the player responsible for the first successful overclaim
  of a vulnerable faction during a raid. The subject is the defending faction.
- `RAID_DEFENSE_WIN` credits the faction when a contested raid ends without
  any land lost. An enemy death on defending land or a recorded hostile action
  can establish the opponent. Automatic recovery without a recorded opponent
  gives no credit. Raid accounting starts when the plugin observes the raid.
- `HOLD_CLAIMS` samples the faction's total owned chunks once per minute.
  Set `minimum-claims` and use `target` for the number of qualifying samples.
  `consecutive: true` resets progress on a failed or missed sample. Otherwise
  qualifying samples accumulate. Samples are unavailable while the claim index
  is unavailable, and downtime earns no credit.

Raid defense wins and claim maintenance are faction-wide objectives. They
have no individual contribution ranking and cannot use member caps, multiple
required contributors or world filters. Claim maintenance requires a loaded
claim index. Existing `missions.yml` files retain their contents; copy the new
examples from the bundled configuration to enable these objectives.
