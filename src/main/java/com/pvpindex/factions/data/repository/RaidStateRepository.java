package com.pvpindex.factions.data.repository;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.github.ezframework.jaloquent.model.TableRegistry;
import com.github.ezframework.jaloquent.store.sql.DataSourceJdbcStore;
import com.pvpindex.factions.data.model.RaidState;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/** Bounded cache including absent states. Updates are serialized per repository. */
public final class RaidStateRepository extends CachedModelRepository<RaidState> {
    private record Entry(Optional<RaidState> state, long expires) { }
    private final Map<String, Entry> states = new LinkedHashMap<>(16, 0.75f, true);

    public RaidStateRepository(final DataSourceJdbcStore store) {
        super(store, RaidState.PREFIX, RaidState::new, 16384);
        TableRegistry.register(RaidState.PREFIX, "raid_states", RaidState.COLUMNS);
    }

    public java.util.List<RaidState> allStates() throws StorageException {
        return query(new com.github.ezframework.javaquerybuilder.query.builder.QueryBuilder().build());
    }

    /** Return a detached snapshot, including a cached miss. */
    public synchronized Optional<RaidState> state(final String id) throws StorageException {
        final long now = System.nanoTime();
        Entry entry = states.get(id);
        if (entry == null || now - entry.expires() >= 0) {
            entry = new Entry(find(id), now + TimeUnit.SECONDS.toNanos(30));
            states.put(id, entry);
            if (states.size() > 16384) {
                states.remove(states.keySet().iterator().next());
            }
        }
        return entry.state().map(original -> {
            final RaidState copy = new RaidState(id);
            copy.fromMap(original.toMap());
            return copy;
        });
    }

    @Override
    public synchronized void save(final RaidState state) throws StorageException {
        try {
            super.save(state);
        } finally {
            states.remove(state.getId());
        }
    }

    @Override
    public synchronized void delete(final String id) throws StorageException {
        try {
            super.delete(id);
        } finally {
            states.remove(id);
        }
    }
}
