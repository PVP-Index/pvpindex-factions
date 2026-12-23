package com.pvpindex.factions.data.repository;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.github.ezframework.jaloquent.model.ModelRepository;
import com.github.ezframework.jaloquent.model.TableRegistry;
import com.github.ezframework.jaloquent.store.sql.DataSourceJdbcStore;
import com.github.ezframework.javaquerybuilder.query.builder.QueryBuilder;
import com.github.ezframework.javaquerybuilder.query.Query;
import com.pvpindex.factions.data.ClaimIndex;
import com.pvpindex.factions.data.DirtyFactions;
import com.pvpindex.factions.data.model.BoardEntry;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Optional;

/**
 * Repository for {@link BoardEntry} (chunk claim) instances.
 *
 * <p>Maintains a {@link ClaimIndex} that is written through on every mutation, so hot
 * read paths ({@link #factionIdAt}, {@link #countByFactionId}) never touch the database
 * once {@link #loadIndex()} has run. The database remains the source of truth; every
 * mutating method here writes to the database first and updates the index only on success.
 */
public class BoardRepository extends ModelRepository<BoardEntry> {

    private final ClaimIndex index = new ClaimIndex();
    private final Object writeLock = new Object();
    private DirtyFactions dirtyFactions;

    public void trackChanges(final DirtyFactions tracker) {
        this.dirtyFactions = tracker;
    }

    private void changed(final String id, final String nextOwner) {
        if (dirtyFactions == null) {
            return;
        }
        if (!index.isLoaded()) {
            dirtyFactions.markAll();
            return;
        }
        dirtyFactions.mark(index.factionAt(id).orElse(null));
        dirtyFactions.mark(nextOwner);
    }

    private void changedAll() {
        if (dirtyFactions != null) {
            dirtyFactions.markAll();
        }
    }

    public BoardRepository(final DataSourceJdbcStore store) {
        super(store, BoardEntry.PREFIX, (id, data) -> new BoardEntry(id));
        TableRegistry.register(BoardEntry.PREFIX, "board", BoardEntry.COLUMNS);
    }

    /** @return the in-memory claim index (exposed for tests and diagnostics) */
    public ClaimIndex index() {
        return index;
    }

    /**
     * (Re)build the in-memory claim index from the database. Call once at startup after
     * the schema exists, and again if the board table was changed outside this repository.
     *
     * @throws StorageException on database error
     */
    public void loadIndex() throws StorageException {
        synchronized (writeLock) {
            final Map<String, String> all = new HashMap<>();
            for (final BoardEntry entry : query(new QueryBuilder().build())) {
                if (entry.getFactionId() != null) {
                    all.put(entry.getId(), entry.getFactionId());
                }
            }
            index.replaceAll(all);
        }
    }

    /**
     * Resolve the owning faction of a chunk. Served from the in-memory index once loaded;
     * falls back to a database lookup before that.
     *
     * @param worldName Bukkit world name
     * @param chunkX chunk X coordinate
     * @param chunkZ chunk Z coordinate
     * @return the faction id, or empty if unclaimed
     * @throws StorageException on database error (fallback path only)
     */
    public Optional<String> factionIdAt(
            final String worldName, final int chunkX, final int chunkZ) throws StorageException {
        if (index.isLoaded()) {
            return index.factionAt(BoardEntry.buildId(worldName, chunkX, chunkZ));
        }
        return findByChunk(worldName, chunkX, chunkZ).map(BoardEntry::getFactionId);
    }

    @Override
    public void save(final BoardEntry entry) throws StorageException {
        synchronized (writeLock) {
            super.save(entry);
            changed(entry.getId(), entry.getFactionId());
            if (entry.getFactionId() == null) {
                index.remove(entry.getId());
            } else {
                index.put(entry.getId(), entry.getFactionId());
            }
        }
    }

    @Override
    public void delete(final String id) throws StorageException {
        synchronized (writeLock) {
            super.delete(id);
            changed(id, null);
            index.remove(id);
        }
    }

    @Override
    public void deleteAll(final List<String> ids) throws StorageException {
        synchronized (writeLock) {
            super.deleteAll(ids);
            changedAll();
            ids.forEach(index::remove);
        }
    }

    @Override
    public void deleteWhere(final String column, final Object value) throws StorageException {
        synchronized (writeLock) {
            super.deleteWhere(column, value);
            changedAll();
            if ("faction_id".equals(column) && value != null) {
                index.removeFaction(value.toString());
            } else {
                resync();
            }
        }
    }

    @Override
    public void deleteWhere(final Query query) throws StorageException {
        synchronized (writeLock) {
            super.deleteWhere(query);
            changedAll();
            resync();
        }
    }

    @Override
    public void deleteWhereInSubquery(final String column, final Query subquery) throws StorageException {
        synchronized (writeLock) {
            super.deleteWhereInSubquery(column, subquery);
            changedAll();
            resync();
        }
    }

    @Override
    public void deleteWhereExists(final Query subquery) throws StorageException {
        synchronized (writeLock) {
            super.deleteWhereExists(subquery);
            changedAll();
            resync();
        }
    }

    private void resync() throws StorageException {
        if (index.isLoaded()) {
            loadIndex();
        }
    }

    /**
     * Find the BoardEntry for the given chunk, if claimed.
     *
     * @param worldName Bukkit world name
     * @param chunkX chunk X coordinate
     * @param chunkZ chunk Z coordinate
     * @return the entry, or empty if unclaimed
     * @throws StorageException on database error
     */
    public Optional<BoardEntry> findByChunk(
            final String worldName, final int chunkX, final int chunkZ)
            throws StorageException {
        return find(BoardEntry.buildId(worldName, chunkX, chunkZ));
    }

    /**
     * Return all chunks claimed by a given faction.
     *
     * @param factionId faction UUID string
     * @return list of claimed BoardEntries
     * @throws StorageException on database error
     */
    public List<BoardEntry> findByFactionId(final String factionId) throws StorageException {
        return query(new QueryBuilder().whereEquals("faction_id", factionId).build());
    }

    /** Read a stable page of claims for integration initialization. */
    public List<BoardEntry> findPageAfter(final String afterId, final int limit) throws StorageException {
        final QueryBuilder query = new QueryBuilder();
        if (afterId != null) {
            query.whereGreaterThan("id", afterId);
        }
        return query(query.orderBy("id", true).limit(Math.max(1, limit)).build());
    }

    /**
     * Count the number of chunks claimed by a faction (index-backed once loaded).
     *
     * @param factionId faction UUID string
     * @return land count
     * @throws StorageException on database error
     */
    public int countByFactionId(final String factionId) throws StorageException {
        if (index.isLoaded()) {
            return index.count(factionId);
        }
        return findByFactionId(factionId).size();
    }

    /**
     * Delete all claims belonging to a faction (e.g. when faction is disbanded).
     *
     * @param factionId faction UUID string
     * @throws StorageException on database error
     */
    public void deleteByFactionId(final String factionId) throws StorageException {
        deleteWhere("faction_id", factionId);
    }

    /**
     * Convenience: claim a chunk for a faction, creating or overwriting the entry.
     *
     * @param worldName Bukkit world name
     * @param chunkX chunk X coordinate
     * @param chunkZ chunk Z coordinate
     * @param factionId faction UUID string
     * @throws StorageException on database error
     */
    public void claimChunk(
            final String worldName, final int chunkX, final int chunkZ,
            final String factionId) throws StorageException {
        final BoardEntry entry = new BoardEntry(BoardEntry.buildId(worldName, chunkX, chunkZ));
        entry.setFactionId(factionId);
        save(entry);
    }

    /**
     * Convenience: unclaim a chunk.
     *
     * @param worldName Bukkit world name
     * @param chunkX chunk X coordinate
     * @param chunkZ chunk Z coordinate
     * @throws StorageException on database error
     */
    public void unclaimChunk(
            final String worldName, final int chunkX, final int chunkZ)
            throws StorageException {
        delete(BoardEntry.buildId(worldName, chunkX, chunkZ));
    }
}
