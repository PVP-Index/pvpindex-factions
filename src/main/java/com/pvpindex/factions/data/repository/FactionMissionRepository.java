package com.pvpindex.factions.data.repository;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.github.ezframework.jaloquent.model.ModelRepository;
import com.github.ezframework.jaloquent.model.TableRegistry;
import com.github.ezframework.jaloquent.store.sql.DataSourceJdbcStore;
import com.github.ezframework.javaquerybuilder.query.builder.QueryBuilder;
import com.pvpindex.factions.data.model.FactionMissionModel;
import java.util.List;
import javax.sql.DataSource;
import java.sql.SQLException;

public final class FactionMissionRepository extends ModelRepository<FactionMissionModel> {
    private static final String MEMBER_COUNT = "(CHAR_LENGTH(COALESCE(contributors, '')) "
        + "- CHAR_LENGTH(REPLACE(COALESCE(contributors, ''), ';', '')) + 1)";
    private final DataSource source;

    public FactionMissionRepository(final DataSourceJdbcStore store, final DataSource source) {
        super(store, FactionMissionModel.PREFIX, (id, data) -> FactionMissionModel.empty(id));
        this.source = source;
        TableRegistry.register(FactionMissionModel.PREFIX, "faction_missions", FactionMissionModel.COLUMNS);
    }

    public List<FactionMissionModel> active(final List<String> periods) throws StorageException {
        return query(new QueryBuilder().whereIn("period_key", periods).build());
    }

    /** Completed rewards can remain pending while the faction bank is disabled. */
    public List<FactionMissionModel> pending() throws StorageException {
        if (source == null) {
            return query(new QueryBuilder().build()).stream()
                .filter(row -> !row.rewarded() && row.progress() >= row.target()).toList();
        }
        final var ids = new java.util.ArrayList<String>();
        try (var connection = source.getConnection();
             var statement = connection.prepareStatement(
                 "SELECT id FROM faction_missions WHERE rewarded = 0 AND progress >= target AND "
                     + MEMBER_COUNT + " >= required_members");
             var rows = statement.executeQuery()) {
            while (rows.next()) {
                ids.add(rows.getString(1));
            }
        } catch (SQLException e) {
            throw new StorageException("Could not load pending mission rewards", e);
        }
        final var result = new java.util.ArrayList<FactionMissionModel>();
        for (int start = 0; start < ids.size(); start += 500) {
            final var batch = ids.subList(start, Math.min(start + 500, ids.size()));
            result.addAll(query(new QueryBuilder().whereIn("id", batch).build()));
        }
        return result;
    }

    public void deleteFaction(final String id) throws StorageException {
        deleteWhere("faction_id", id);
    }

    /** Bounded cleanup, run outside gameplay events. */
    public void prune(final long before) throws StorageException {
        if (source == null) {
            return;
        }
        try (var connection = source.getConnection();
             var statement = connection.prepareStatement(
                 "DELETE FROM faction_missions WHERE period_end < ? AND (rewarded = 1 OR progress < target OR "
                     + MEMBER_COUNT + " < required_members) LIMIT 500")) {
            statement.setLong(1, before);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new StorageException("Could not prune faction missions", e);
        }
    }
}
