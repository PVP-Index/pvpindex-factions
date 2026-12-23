package com.pvpindex.factions.service;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.RaidState;

/** Shared calculations for claims, regeneration and raid transitions. */
public final class RaidRules {
    private RaidRules() { }

    public static double dtr(final RaidState state, final FactionsConfig config, final long now) {
        return dtr(state, config, now, state == null ? null : state.getId());
    }

    public static double dtr(final RaidState state, final FactionsConfig config, final long now, final String id) {
        final double maximum = config.getDtrMax() + config.upgrades().dtrPower(id);
        if (state == null || state.getDtrUpdated() <= 0) {
            return maximum;
        }
        final long start = Math.max(state.getDtrUpdated(), state.getFreezeUntil());
        final double hours = Math.max(0, now - start) / 3_600_000.0;
        return Math.min(maximum, state.getDtr() + hours * config.getDtrRegenPerHour()
            * config.upgrades().regenerationMultiplier(id));
    }

    public static boolean frozen(final Repositories repos, final String factionId, final long now)
            throws StorageException {
        return factionId != null && repos.raidStates().state(factionId)
            .map(state -> state.getFreezeUntil() > now).orElse(false);
    }

    public static boolean rosterLocked(final Repositories repos, final FactionsConfig config, final String factionId)
            throws StorageException {
        return config.isRaidAntiAbuseEnabled() && config.isRaidRosterLockEnabled()
            && (config.getFactionFreezeSeconds() > 0 || config.isDtrMode())
            && frozen(repos, factionId, System.currentTimeMillis());
    }

    public static int dtrLandLimit(final FactionsConfig config, final int members) {
        return dtrLandLimit(config, members, null);
    }

    public static int dtrLandLimit(final FactionsConfig config, final int members, final String id) {
        final int base = (int) Math.min(config.getMaxLand(), (long) members * config.getDtrLandPerMember());
        return config.upgrades().claims(id, base, config.getMaxLand());
    }

    public static boolean dtrRaidable(final Repositories repos, final FactionsConfig config, final String id,
            final long now) throws StorageException {
        return dtr(repos.raidStates().state(id).orElse(null), config, now, id) <= 0;
    }

    public static boolean inRecovery(final Repositories repos, final String id, final long now) throws StorageException {
        return repos.raidStates().state(id).map(state -> state.getRecoveryUntil() > now).orElse(false);
    }

    public static void startRecovery(final Repositories repos, final String id, final long until)
            throws StorageException {
        synchronized (repos.raidStates()) {
            final RaidState state = repos.raidStates().state(id).orElseGet(() -> new RaidState(id));
            state.setRecoveryUntil(until);
            repos.raidStates().save(state);
        }
    }

    public static void finishRecovery(final Repositories repos, final String id, final long expected)
            throws StorageException {
        synchronized (repos.raidStates()) {
            final var state = repos.raidStates().state(id).orElse(null);
            if (state != null && state.getRecoveryUntil() == expected) {
                state.setRecoveryUntil(0);
                repos.raidStates().save(state);
            }
        }
    }

    public static void setOpponent(final Repositories repos, final String id, final String opponent)
            throws StorageException {
        synchronized (repos.raidStates()) {
            final var state = repos.raidStates().state(id).orElseGet(() -> new RaidState(id));
            state.setOpponentId(opponent);
            repos.raidStates().save(state);
        }
    }

    public static void noteOpponent(final Repositories repos, final String id, final String opponent)
            throws StorageException {
        synchronized (repos.raidStates()) {
            final var state = repos.raidStates().state(id).orElseGet(() -> new RaidState(id));
            if (state.getOpponentId() == null) {
                state.setOpponentId(opponent);
                repos.raidStates().save(state);
            }
        }
    }

    /** Begin mission accounting for a newly vulnerable faction. */
    public static void missionRaidStart(final Repositories repos, final String id, final long now)
            throws StorageException {
        synchronized (repos.raidStates()) {
            final var state = repos.raidStates().state(id).orElseGet(() -> new RaidState(id));
            if (state.missionRaidStarted() == 0) {
                state.missionRaid(now, false);
                repos.raidStates().save(state);
            }
        }
    }

    /** Mark land lost and return whether this is the first overclaim of the raid. */
    public static boolean missionRaidOverclaim(final Repositories repos, final String id, final long now)
            throws StorageException {
        synchronized (repos.raidStates()) {
            final var state = repos.raidStates().state(id).orElseGet(() -> new RaidState(id));
            final boolean first = !state.missionRaidLost();
            state.missionRaid(state.missionRaidStarted() > 0 ? state.missionRaidStarted() : now, true);
            repos.raidStates().save(state);
            return first;
        }
    }

    /** Return the start time only for a contested raid that ended without losing land. */
    public static long missionRaidEnd(final Repositories repos, final String id, final boolean contested)
            throws StorageException {
        synchronized (repos.raidStates()) {
            final var state = repos.raidStates().state(id).orElse(null);
            if (state == null) {
                return 0;
            }
            final long win = contested && !state.missionRaidLost() ? state.missionRaidStarted() : 0;
            state.missionRaid(0, false);
            repos.raidStates().save(state);
            return win;
        }
    }

    /** Persist participant and territory information on both factions' timelines. */
    public static void recordEvent(final Repositories repos, final String faction, final String related,
            final String type, final String world, final Integer x, final Integer z, final String detail)
            throws StorageException {
        recordSide(repos, faction, related, type, world, x, z, detail);
        if (related != null && !related.equals(faction)) {
            recordSide(repos, related, faction, type, world, x, z, detail);
        }
    }

    private static void recordSide(final Repositories repos, final String faction, final String related,
            final String type, final String world, final Integer x, final Integer z, final String detail)
            throws StorageException {
        final var entry = new com.pvpindex.factions.data.model.AuditLogModel(java.util.UUID.randomUUID().toString());
        entry.setFactionId(faction);
        entry.setRelatedFactionId(related);
        entry.setAction("raid");
        entry.setRaidEvent(type);
        entry.setWorld(world);
        entry.setChunkX(x);
        entry.setChunkZ(z);
        entry.setDetail(detail);
        entry.setCreatedAt(System.currentTimeMillis());
        repos.auditLogs().save(entry);
    }

    /** Apply a death once, keeping the faction timer independent of roster changes. */
    public static void onDeath(final Repositories repos, final FactionsConfig config, final String id, final long now)
            throws StorageException {
        if (!config.isDtrMode() && config.getFactionFreezeSeconds() == 0) {
            return;
        }
        synchronized (repos.raidStates()) {
            final RaidState state = repos.raidStates().state(id).orElseGet(() -> new RaidState(id));
            final double current = dtr(state, config, now);
            final int seconds = Math.max(config.getFactionFreezeSeconds(),
                config.isDtrMode() ? config.getDtrFreezeSeconds() : 0);
            final long freezeUntil = now + seconds * 1000L;
            state.setFreezeUntil(Math.max(state.getFreezeUntil(), freezeUntil));
            if (config.isDtrMode()) {
                state.setDtr(Math.max(-config.getDtrMax() - config.upgrades().dtrPower(id), current - config.getDtrLoss()));
                state.setDtrUpdated(now);
            }
            repos.raidStates().save(state);
            repos.dirtyFactions().mark(id);
        }
    }

    public static void record(final Repositories repos, final String factionId, final String detail)
            throws StorageException {
        final var entry = new com.pvpindex.factions.data.model.AuditLogModel(java.util.UUID.randomUUID().toString());
        entry.setFactionId(factionId);
        entry.setAction("raid");
        entry.setDetail(detail);
        entry.setCreatedAt(System.currentTimeMillis());
        repos.auditLogs().save(entry);
    }
}
