package com.pvpindex.factions.data.model;

import com.github.ezframework.jaloquent.model.Model;
import java.util.Map;

/** Persistent faction-wide recovery state, separate from frequently edited faction data. */
public final class RaidState extends Model {
    public static final String PREFIX = "raid_states";
    public static final Map<String, String> COLUMNS = Map.of(
        "id", "VARCHAR(36) NOT NULL",
        "freeze_until", "BIGINT NOT NULL DEFAULT 0",
        "dtr", "DOUBLE NOT NULL DEFAULT 0",
        "dtr_updated", "BIGINT NOT NULL DEFAULT 0",
        "recovery_until", "BIGINT NOT NULL DEFAULT 0",
        "last_hostile_at", "BIGINT NOT NULL DEFAULT 0",
        "opponent_id", "VARCHAR(36)",
        "mission_raid_started", "BIGINT NOT NULL DEFAULT 0",
        "mission_raid_lost", "TINYINT NOT NULL DEFAULT 0"
    );

    public RaidState(final String id) {
        super(id);
        setFreezeUntil(0);
        setDtr(0);
        setDtrUpdated(0);
        setRecoveryUntil(0);
        setLastHostileAt(0);
        missionRaid(0, false);
    }

    public long missionRaidStarted() { return getAs("mission_raid_started", Long.class, 0L); }
    public boolean missionRaidLost() { return getAs("mission_raid_lost", Integer.class, 0) != 0; }
    public void missionRaid(final long started, final boolean lost) {
        set("mission_raid_started", started);
        set("mission_raid_lost", lost ? 1 : 0);
    }

    public long getFreezeUntil() { return getAs("freeze_until", Long.class, 0L); }
    public void setFreezeUntil(final long value) { set("freeze_until", value); }
    public double getDtr() { return getAs("dtr", Double.class, 0.0); }
    public void setDtr(final double value) { set("dtr", value); }
    public long getDtrUpdated() { return getAs("dtr_updated", Long.class, 0L); }
    public void setDtrUpdated(final long value) { set("dtr_updated", value); }
    public long getRecoveryUntil() { return getAs("recovery_until", Long.class, 0L); }
    public void setRecoveryUntil(final long value) { set("recovery_until", value); }
    public long getLastHostileAt() { return getAs("last_hostile_at", Long.class, 0L); }
    public void setLastHostileAt(final long value) { set("last_hostile_at", value); }
    public String getOpponentId() { return getAs("opponent_id", String.class, null); }
    public void setOpponentId(final String id) { set("opponent_id", id); }
}
