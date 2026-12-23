package com.pvpindex.factions.data.repository;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.github.ezframework.jaloquent.model.ModelRepository;
import com.github.ezframework.jaloquent.model.TableRegistry;
import com.github.ezframework.jaloquent.store.sql.DataSourceJdbcStore;
import com.github.ezframework.javaquerybuilder.query.builder.QueryBuilder;
import com.pvpindex.factions.data.model.CompetitionStateModel;
import java.util.List;

public class CompetitionRepository extends ModelRepository<CompetitionStateModel> {
    public CompetitionRepository(final DataSourceJdbcStore store) {
        super(store, CompetitionStateModel.PREFIX, (id, data) -> new CompetitionStateModel(id));
        TableRegistry.register(CompetitionStateModel.PREFIX, "competition_state", CompetitionStateModel.COLUMNS);
    }

    public List<CompetitionStateModel> all() throws StorageException {
        return query(new QueryBuilder().build());
    }
}
