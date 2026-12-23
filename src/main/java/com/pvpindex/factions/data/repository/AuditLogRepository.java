package com.pvpindex.factions.data.repository;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.github.ezframework.jaloquent.model.ModelRepository;
import com.github.ezframework.jaloquent.model.TableRegistry;
import com.github.ezframework.jaloquent.store.sql.DataSourceJdbcStore;
import com.github.ezframework.javaquerybuilder.query.builder.QueryBuilder;
import com.pvpindex.factions.data.model.AuditLogModel;
import java.util.List;

/** Persists and queries faction audit log entries. */
public class AuditLogRepository extends ModelRepository<AuditLogModel> {

    public AuditLogRepository(final DataSourceJdbcStore store) {
        super(store, AuditLogModel.PREFIX, (id, data) -> new AuditLogModel(id));
        TableRegistry.register(AuditLogModel.PREFIX, "audit_logs", AuditLogModel.COLUMNS);
    }

    /**
     * Return up to {@code limit} entries for {@code factionId}, sorted newest-first,
     * skipping the first {@code offset} entries.
     */
    public List<AuditLogModel> findByFaction(
            final String factionId, final int limit, final int offset) throws StorageException {
        if (limit <= 0 || offset < 0) {
            return List.of();
        }
        return query(new QueryBuilder().whereEquals("faction_id", factionId)
            .orderBy("created_at", false).orderBy("id", false).limit(limit).offset(offset).build());
    }

    /**
     * Like {@link #findByFaction} but filtered to entries matching {@code action}.
     */
    public List<AuditLogModel> findByFactionAndAction(
            final String factionId, final String action,
            final int limit, final int offset) throws StorageException {
        if (limit <= 0 || offset < 0) {
            return List.of();
        }
        return query(new QueryBuilder().whereEquals("faction_id", factionId)
            .whereEquals("action", action.toLowerCase(java.util.Locale.ROOT))
            .orderBy("created_at", false).orderBy("id", false).limit(limit).offset(offset).build());
    }

    /** Delete a bounded batch of expired raid records without affecting other audit actions. */
    public int deleteExpiredRaids(final long cutoff, final int limit) throws StorageException {
        final var ids = query(new QueryBuilder().whereEquals("action", "raid")
            .whereLessThanOrEquals("created_at", cutoff).orderBy("created_at", true)
            .limit(Math.max(1, limit)).build()).stream().map(AuditLogModel::getId).toList();
        if (!ids.isEmpty()) {
            deleteAll(ids);
        }
        return ids.size();
    }
}
