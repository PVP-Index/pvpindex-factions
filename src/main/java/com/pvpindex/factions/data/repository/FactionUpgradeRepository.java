package com.pvpindex.factions.data.repository;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.github.ezframework.jaloquent.model.TableRegistry;
import com.github.ezframework.jaloquent.store.sql.DataSourceJdbcStore;
import com.github.ezframework.javaquerybuilder.query.builder.QueryBuilder;
import com.pvpindex.factions.data.model.FactionUpgradeModel;
import java.util.List;

public final class FactionUpgradeRepository extends CachedModelRepository<FactionUpgradeModel> {
    public FactionUpgradeRepository(final DataSourceJdbcStore store) {
        super(store, FactionUpgradeModel.PREFIX, FactionUpgradeModel::empty, 8192);
        TableRegistry.register(FactionUpgradeModel.PREFIX, "faction_upgrades", FactionUpgradeModel.COLUMNS);
    }

    public List<FactionUpgradeModel> findAll() throws StorageException {
        return query(new QueryBuilder().build());
    }
}
