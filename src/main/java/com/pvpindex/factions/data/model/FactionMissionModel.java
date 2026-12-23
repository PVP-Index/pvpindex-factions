package com.pvpindex.factions.data.model;

import com.github.ezframework.jaloquent.model.Model;
import java.util.Map;

/** A selected mission and its progress for one faction and period. */
public final class FactionMissionModel extends Model {
    public static final String PREFIX = "faction_missions";
    public static final Map<String, String> COLUMNS = Map.ofEntries(
        Map.entry("id", "VARCHAR(36) NOT NULL"),
        Map.entry("faction_id", "VARCHAR(36) NOT NULL"),
        Map.entry("period_key", "VARCHAR(20) NOT NULL"),
        Map.entry("period_end", "BIGINT NOT NULL DEFAULT 0"),
        Map.entry("mission_key", "VARCHAR(48) NOT NULL"),
        Map.entry("type", "VARCHAR(20) NOT NULL"),
        Map.entry("target", "BIGINT NOT NULL DEFAULT 1"),
        Map.entry("reward", "DOUBLE NOT NULL DEFAULT 0"),
        Map.entry("required_members", "INT NOT NULL DEFAULT 1"),
        Map.entry("progress", "BIGINT NOT NULL DEFAULT 0"),
        Map.entry("contributors", "LONGTEXT"),
        Map.entry("rewarded", "TINYINT NOT NULL DEFAULT 0"),
        Map.entry("cooldowns", "LONGTEXT"),
        Map.entry("scale_members", "INT NOT NULL DEFAULT 1"),
        Map.entry("member_cap", "BIGINT NOT NULL DEFAULT -1"),
        Map.entry("last_sample", "BIGINT NOT NULL DEFAULT 0")
    );

    public FactionMissionModel(final String id) {
        this(id, true);
    }

    public static FactionMissionModel empty(final String id) {
        return new FactionMissionModel(id, false);
    }

    private FactionMissionModel(final String id, final boolean defaults) {
        super(id);
        if (!defaults) {
            return;
        }
        set("period_end", 0L);
        set("target", 1L);
        set("reward", 0.0);
        set("required_members", 1);
        set("progress", 0L);
        set("rewarded", 0);
        set("last_sample", 0L);
    }

    public String faction() { return getAs("faction_id", String.class, ""); }
    public String period() { return getAs("period_key", String.class, ""); }
    public long end() { return getAs("period_end", Long.class, 0L); }
    public String mission() { return getAs("mission_key", String.class, ""); }
    public String type() { return getAs("type", String.class, ""); }
    public long target() { return getAs("target", Long.class, 1L); }
    public double reward() { return getAs("reward", Double.class, 0.0); }
    public int requiredMembers() { return getAs("required_members", Integer.class, 1); }
    public long progress() { return getAs("progress", Long.class, 0L); }
    public String contributors() { return getAs("contributors", String.class, ""); }
    public long lastSample() { return getAs("last_sample", Long.class, 0L); }
    public void setLastSample(final long value) { set("last_sample", value); }
    public String cooldowns() { return getAs("cooldowns", String.class, ""); }
    public int scaleMembers() { return getAs("scale_members", Integer.class, 1); }
    public long memberCap() { return getAs("member_cap", Long.class, -1L); }
    public void tracking(final String cooldowns, final int members, final long cap) {
        set("cooldowns", cooldowns);
        set("scale_members", members);
        set("member_cap", cap);
    }
    public boolean rewarded() { return getAs("rewarded", Integer.class, 0) != 0; }

    public void describe(final String faction, final String period, final long end, final String mission,
            final String type, final long target, final double reward, final int required) {
        set("faction_id", faction);
        set("period_key", period);
        set("period_end", end);
        set("mission_key", mission);
        set("type", type);
        set("target", target);
        set("reward", reward);
        set("required_members", required);
    }

    public void setProgress(final long progress, final String contributors, final boolean rewarded) {
        set("progress", progress);
        set("contributors", contributors);
        set("rewarded", rewarded ? 1 : 0);
    }
}
