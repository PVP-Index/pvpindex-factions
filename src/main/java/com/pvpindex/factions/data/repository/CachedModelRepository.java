package com.pvpindex.factions.data.repository;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.github.ezframework.jaloquent.model.Model;
import com.github.ezframework.jaloquent.model.ModelRepository;
import com.github.ezframework.jaloquent.model.TransactionCallback;
import com.github.ezframework.jaloquent.store.sql.DataSourceJdbcStore;
import com.github.ezframework.javaquerybuilder.query.Query;
import com.pvpindex.factions.data.DirtyFactions;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

/**
 * Bounded, write-invalidated cache of model attributes. Every caller receives a fresh model
 * so edits to a loaded model cannot change cached state before a successful save.
 */
public abstract class CachedModelRepository<T extends Model> extends ModelRepository<T> {
    private static final long TTL_NANOS = TimeUnit.SECONDS.toNanos(30);
    private static final AtomicLong TRANSACTION_EPOCH = new AtomicLong();
    private static final ThreadLocal<Boolean> IN_TRANSACTION = ThreadLocal.withInitial(() -> false);

    private record Entry(Map<String, Object> attributes, long created, long epoch) {
    }

    private final Map<String, Entry> cache = new LinkedHashMap<>(16, 0.75f, true);
    private final Function<String, T> factory;
    private final int capacity;
    private long generation;
    protected DirtyFactions dirtyFactions;

    protected static boolean inTransaction() {
        return IN_TRANSACTION.get();
    }

    protected static long transactionEpoch() {
        return TRANSACTION_EPOCH.get();
    }

    public void trackChanges(final DirtyFactions tracker) {
        this.dirtyFactions = tracker;
    }

    protected CachedModelRepository(final DataSourceJdbcStore store, final String prefix,
            final Function<String, T> factory, final int capacity) {
        super(store, prefix, (id, data) -> factory.apply(id));
        this.factory = factory;
        this.capacity = capacity;
    }

    @Override
    public Optional<T> find(final String id) throws StorageException {
        if (id == null || IN_TRANSACTION.get()) {
            return super.find(id);
        }
        final long now = System.nanoTime();
        final long epoch = TRANSACTION_EPOCH.get();
        final long version;
        synchronized (cache) {
            final Entry entry = cache.get(id);
            if (entry != null && entry.epoch() == epoch && now - entry.created() < TTL_NANOS) {
                final T copy = factory.apply(id);
                copy.fromMap(entry.attributes());
                return Optional.of(copy);
            }
            cache.remove(id);
            version = generation;
        }
        final Optional<T> loaded = super.find(id);
        if (loaded.isPresent()) {
            final Map<String, Object> attributes = new HashMap<>(loaded.get().toMap());
            synchronized (cache) {
                if (version == generation && epoch == TRANSACTION_EPOCH.get()) {
                    cache.put(id, new Entry(attributes, now, epoch));
                    if (cache.size() > capacity) {
                        cache.remove(cache.keySet().iterator().next());
                    }
                }
            }
        }
        return loaded;
    }

    protected final void invalidate(final String id) {
        synchronized (cache) {
            generation++;
            if (id == null) {
                cache.clear();
            } else {
                cache.remove(id);
            }
        }
    }

    @Override
    public void save(final T model) throws StorageException {
        try {
            super.save(model);
        } finally {
            invalidate(model.getId());
        }
    }

    @Override
    public void delete(final String id) throws StorageException {
        try {
            super.delete(id);
        } finally {
            invalidate(id);
            if (dirtyFactions != null) {
                dirtyFactions.markAll();
            }
        }
    }

    @Override
    public void deleteAll(final List<String> ids) throws StorageException {
        try {
            super.deleteAll(ids);
        } finally {
            invalidate(null);
            if (dirtyFactions != null) {
                dirtyFactions.markAll();
            }
        }
    }

    @Override
    public void deleteWhere(final String column, final Object value) throws StorageException {
        try {
            super.deleteWhere(column, value);
        } finally {
            invalidate(null);
            if (dirtyFactions != null) {
                dirtyFactions.markAll();
            }
        }
    }

    @Override
    public void deleteWhere(final Query query) throws StorageException {
        try {
            super.deleteWhere(query);
        } finally {
            invalidate(null);
            if (dirtyFactions != null) {
                dirtyFactions.markAll();
            }
        }
    }

    @Override
    public void deleteWhereInSubquery(final String column, final Query query) throws StorageException {
        try {
            super.deleteWhereInSubquery(column, query);
        } finally {
            invalidate(null);
            if (dirtyFactions != null) {
                dirtyFactions.markAll();
            }
        }
    }

    @Override
    public void deleteWhereExists(final Query query) throws StorageException {
        try {
            super.deleteWhereExists(query);
        } finally {
            invalidate(null);
            if (dirtyFactions != null) {
                dirtyFactions.markAll();
            }
        }
    }

    @Override
    public void transaction(final TransactionCallback callback) throws StorageException {
        final boolean nested = IN_TRANSACTION.get();
        IN_TRANSACTION.set(true);
        if (dirtyFactions != null) {
            dirtyFactions.begin();
        }
        try {
            super.transaction(callback);
        } finally {
            if (dirtyFactions != null) {
                dirtyFactions.end();
            }
            TRANSACTION_EPOCH.incrementAndGet();
            IN_TRANSACTION.set(nested);
        }
    }
}
