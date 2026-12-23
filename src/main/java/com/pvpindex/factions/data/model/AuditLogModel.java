package com.pvpindex.factions.data.model;

import com.github.ezframework.jaloquent.model.Model;
import java.util.Map;

/** Persisted record of a significant faction action for audit and moderation purposes. */
public class AuditLogModel extends Model {

    public static final String PREFIX = "audit_logs";

    public static final Map<String, String> COLUMNS = Map.ofEntries(
        Map.entry("id", "VARCHAR(36) NOT NULL"),
        Map.entry("faction_id", "VARCHAR(36) NOT NULL"),
        Map.entry("actor_uuid", "VARCHAR(36)"),
        Map.entry("action", "VARCHAR(64) NOT NULL"),
        Map.entry("detail", "TEXT"),
        Map.entry("created_at", "BIGINT NOT NULL DEFAULT 0"),
        Map.entry("related_faction_id", "VARCHAR(36)"),
        Map.entry("raid_event", "VARCHAR(32)"),
        Map.entry("world", "VARCHAR(128)"),
        Map.entry("chunk_x", "INT"),
        Map.entry("chunk_z", "INT")
    );

    public AuditLogModel(final String id) {
        super(id);
        setCreatedAt(0L);
    }

    public String getFactionId() { return getAs("faction_id", String.class, ""); }
    public void setFactionId(final String factionId) { set("faction_id", factionId); }

    public String getActorUuid() { return getAs("actor_uuid", String.class, null); }
    public void setActorUuid(final String actorUuid) { set("actor_uuid", actorUuid); }

    public String getAction() { return getAs("action", String.class, ""); }
    public void setAction(final String action) { set("action", action); }

    public String getDetail() { return getAs("detail", String.class, ""); }
    public void setDetail(final String detail) { set("detail", detail); }

    public long getCreatedAt() { return getAs("created_at", Long.class, 0L); }
    public void setCreatedAt(final long createdAt) { set("created_at", createdAt); }
    public String getRelatedFactionId() { return getAs("related_faction_id", String.class, null); }
    public void setRelatedFactionId(final String id) { set("related_faction_id", id); }
    public String getRaidEvent() { return getAs("raid_event", String.class, null); }
    public void setRaidEvent(final String event) { set("raid_event", event); }
    public String getWorld() { return getAs("world", String.class, null); }
    public void setWorld(final String world) { set("world", world); }
    public Integer getChunkX() { return getAs("chunk_x", Integer.class, null); }
    public void setChunkX(final Integer x) { set("chunk_x", x); }
    public Integer getChunkZ() { return getAs("chunk_z", Integer.class, null); }
    public void setChunkZ(final Integer z) { set("chunk_z", z); }
}
