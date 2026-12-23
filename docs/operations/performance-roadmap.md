# Performance roadmap

This is a code review plan for servers with many online players and stored factions.
The roadmap records the original review and remaining opportunities. Measure against
representative server traffic before setting production targets.

## Implementation status

- Shared live faction aggregates and a bounded, invalidated display summary are in use
  for movement, power calculations, claim capacity and placeholders.
- Offline regeneration reads bounded keyset pages. Individual power and history writes
  remain unchanged.
- Dynmap and WorldGuard startup read claims in pages. Region and marker updates still
  run synchronously, and WorldGuard loads members once per faction.
- Placeholder caching is bounded with scoped invalidation. Regular inbox overflow is
  retained for subsequent logins and entries are removed after delivery.
- Announcement inserts are grouped into transactions of up to 100 entries.
- Dynmap and WorldGuard startup apply claim pages through the platform scheduler.
- `/fa diagnostics` reports aggregate pool and cache statistics. SQL timings require
  the existing SQL metrics setting. `/f activity` shows faction capacity and online
  membership, with recent audit entries restricted to officers.
- Deferred regeneration and claim conflict explanations remain future work.

## Priority 1 - Reduce repeated membership reads

- `EnginePlayerMove` lines 68–73 loads every member when entering claimed territory.
  Use a shared faction summary containing member count and power, backed by the existing
  grouped metrics and claim counts. Cache summaries by faction and invalidate on membership
  and power changes. Preserve the current hover values, including their treatment of boosts.
- `EngineChunkChange.computeMaxLand` and `PowerServiceImpl.getFactionPower` load full
  member models for a sum. Reuse a single-faction aggregate with the same inactivity cutoff.
  Keep claim and overclaim decisions fresh; avoid the leaderboard's five-second cache.
- `FactionsPlaceholders` lines 107–116 also load members for power and count. Reuse the
  summary where possible, retaining the existing placeholder semantics.

Verify with H2 tests for membership moves, power changes, inactive members, empty factions,
and boost handling. Measure SQL calls and latency during repeated boundary crossings.

## Priority 2 - Bound power regeneration work

- `EnginePower.run` selects all players below maximum when offline regeneration is enabled.
  Each result enters `PowerServiceImpl.apply`, which reloads the player and can write power
  and history individually. This scales with stored eligible players.
- First process bounded pages with a stable key and measure tick duration, query count and
  write volume. Preserve freeze rules, history, notifications and clamps. Consider batched
  writes only after testing concurrent power changes and transaction failure handling.
- Evaluate timestamp-based deferred regeneration separately. It changes when power and
  history become visible, so document semantics and cover login, offline reads, restart,
  freeze, configuration changes and simultaneous admin updates before adopting it.

## Priority 3 - Improve integration initialization and bulk operations

- `DynmapLayer.loadAllClaims` and `WorldGuardRegionSync` query claims per faction.
  Stream or page board entries once and join against a faction lookup map. Use bounded
  platform-appropriate work batches for marker/region updates and preserve live changes
  during initialization. Avoid calling Bukkit APIs from arbitrary asynchronous threads.
- WorldGuard membership updates load claims and update regions individually. Group work
  by world and measure the integration's save costs before introducing batching.
- Benchmark startup with many factions and claims, including maximum tick time, memory,
  database query count, and correctness when claims change during a rebuild.

## Priority 4 - Notification and cache pressure

- `AnnouncementService.send` saves one inbox entry per member and schedules individual
  deliveries. Consider bounded queue processing and batched inserts for large factions.
  Preserve one delivery per recipient and keep pending entries on failure. Delivery and
  deletion are separate operations, so a crash can currently cause a repeat.
- `EngineNotifications` deletes all regular inbox entries before applying its per-login
  display limit. Consider retaining overflow and deleting only delivered entries, with
  tests for disconnects and retries. This is a behavior change and needs a documented
  delivery policy.
- `PlaceholderCache` scans its entries for expiry on misses above 4,096 entries and scans
  on player invalidation. Replace with a bounded cache or indexed invalidation if profiling
  confirms pressure. Test TTL, invalidation and eviction under concurrent requests.

## Optional player-facing features

1. **Faction activity dashboard** - show online member count, claim capacity and recent
   changes using the summary and existing audit data. Enforce role permissions.
2. **Claim conflict preview** - extend the existing preview with reasons a chunk cannot
   be claimed. Share validation with the actual claim path so results match at the time
   of preview. Revalidate on execution.
3. **Administrator diagnostics** - expose cache sizes, slow operations and pending
   background work through a permission-protected command. Reuse SQL metrics and avoid
   exposing player data.

## Delivery and measurement

1. Capture a baseline using the opt-in H2 aggregation benchmark in the README and a
   representative Paper/Folia staging server. Record player/faction/claim counts, tick
   time percentiles, database calls, heap and background tick duration. Test MySQL separately
   if it is used in production.
2. Implement priority 1 and compare under the same workload. Add invalidation and
   permission-sensitive regression tests.
3. Implement bounded regeneration and integration loading independently. Exercise
   concurrent changes, cancellation, restarts and database failures.
4. Run `mvn verify` and repeat the staging measurements. Roll out changes behind
   configuration where behavior or operational risk warrants it.

Existing periodic full raidable reconciliation remains a safety net. Inactivity exclusion
currently requires full checks on each power tick, so measure that configuration separately.


## Movement and interaction pass

- Movement reads chunk coordinates from locations and reuses the two ownership results.
- Explosion checks reuse ownership per chunk and protection per faction for each event.
- Territory alerts, overclaim checks and raidable notifications read member IDs without
  materializing every player model. A persistent online membership index remains a possible
  follow-up if profiling shows the remaining ID scans are significant.
- Member capacity and GUI counts use SQL COUNT outside transactions. Transactional reads
  retain the repository path.
- Invitation cleanup queries expired records in pages of 500 using a created-at index.
- Dynmap tracks markers by chunk and faction. TeamsAPI loads ranks in one query.
- WorldGuard region saves are serialized and coalesced per world, with pending saves
  flushed during shutdown. Failed saves remain pending for a subsequent request or shutdown.
- Leaderboard metrics already have a five-second cache. Additional sorted snapshots and
  batched power writes are deferred until profiling establishes their benefit and
  consistency requirements.

### Reproduce the repository microbenchmark

Run `mvn -Dtest=RepositoryPerformanceBenchmark -Dperf.benchmark=true test`.
The benchmark compares model loading, count queries and ID projections on H2 with
10,000 players across 100 factions. Timings are local microbenchmark results and do not
establish server capacity.

### Validate the 1,000+ player target

On representative Paper and Folia staging servers, repeat identical movement, PvP,
explosion and background workloads at 100, 500, 1,000 and higher online counts as hardware
permits. Record server topology, hardware, faction and claim counts, p95/p99 tick latency,
SQL calls, heap and errors. Repeat on MySQL if used in production. Exercise membership
changes, permission changes and claim changes during load. No 1,000-player capacity
claim is made without these measurements.

### Verification results

- `mvn verify` passed with 969 tests, 9 skipped and zero Checkstyle violations.
- Local H2 microbenchmark, 10,000 players and 100 factions, 100 queries each
  measured 70.5 ms for models, 14.4 ms for counts and 13.5 ms for IDs in one run.
  Timings vary with hardware and JVM warmup.
- An isolated Paper 26.4.1 instance loaded the shaded plugin, returned diagnostics
  and shut down successfully. Optional integrations were absent.
- A 1,000-player live load test and Folia/MySQL staging measurements remain outstanding.
