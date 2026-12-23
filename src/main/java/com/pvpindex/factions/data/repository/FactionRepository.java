package com.pvpindex.factions.data.repository;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.github.ezframework.jaloquent.model.TableRegistry;
import com.github.ezframework.jaloquent.store.sql.DataSourceJdbcStore;
import com.github.ezframework.javaquerybuilder.query.builder.QueryBuilder;
import com.pvpindex.factions.data.model.FactionModel;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import javax.sql.DataSource;
import java.util.List;
import java.util.Set;
import java.util.ArrayList;
import java.util.Optional;

/**
 * Repository for {@link FactionModel} instances.
 */
public class FactionRepository extends CachedModelRepository<FactionModel> {

    private final DataSource dataSource;

    public FactionRepository(final DataSourceJdbcStore store) {
        this(store, null);
    }

    public FactionRepository(final DataSourceJdbcStore store, final DataSource dataSource) {
        super(store, FactionModel.PREFIX, FactionModel::empty, 8192);
        this.dataSource = dataSource;
        TableRegistry.register(FactionModel.PREFIX, "factions", FactionModel.COLUMNS);
    }

    @Override
    public void save(final FactionModel faction) throws StorageException {
        super.save(faction);
        if (dirtyFactions != null) {
            dirtyFactions.mark(faction.getId());
        }
    }

    /**
     * Find all factions.
     *
     * @return list of all factions (never null, may be empty)
     * @throws StorageException on database error
     */
    public List<FactionModel> findAll() throws StorageException {
        return query(new QueryBuilder().build());
    }

    /** Load a bounded set of factions without issuing a query per faction. */
    public List<FactionModel> findByIds(final Set<String> ids) throws StorageException {
        final List<FactionModel> result = new ArrayList<>();
        final List<String> list = new ArrayList<>(ids);
        for (int i = 0; i < list.size(); i += 500) {
            result.addAll(query(new QueryBuilder()
                .whereIn("id", list.subList(i, Math.min(i + 500, list.size()))).build()));
        }
        return result;
    }

    /**
     * Find a faction by its case-insensitive name.
     *
     * @param name faction name to search
     * @return first matching faction or empty
     * @throws StorageException on database error
     */
    public Optional<FactionModel> findByName(final String name) throws StorageException {
        final List<FactionModel> results = query(
            new QueryBuilder().whereEquals("name", name).build()
        );
        return results.isEmpty() ? Optional.empty() : Optional.of(results.get(0));
    }

    /**
     * Count the total number of factions in the database.
     *
     * @return faction count
     * @throws StorageException on database error
     */
    public int countAll() throws StorageException {
        if (dataSource == null || inTransaction()) {
            return findAll().size();
        }
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT COUNT(*) FROM factions");
             ResultSet result = statement.executeQuery()) {
            return result.next() ? result.getInt(1) : 0;
        } catch (SQLException e) {
            throw new StorageException("Failed to count factions", e);
        }
    }
}
