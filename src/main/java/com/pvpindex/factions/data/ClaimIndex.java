package com.pvpindex.factions.data;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Thread-safe in-memory index of claimed chunks ({@code world:x:z} to faction id).
 *
 * <p>The database remains the source of truth. This index is a read-through cache that
 * is populated from the {@code board} table at startup and kept in sync by write-through
 * from {@link com.pvpindex.factions.data.repository.BoardRepository}. It lets hot Bukkit
 * event handlers resolve territory ownership without a synchronous database query.
 *
 * <p>Until {@link #replaceAll(Map)} has been called the index reports itself as not
 * {@linkplain #isLoaded() loaded}, and callers must fall back to the database.
 */
public final class ClaimIndex {

    private static final class State {
        private final ConcurrentHashMap<String, String> chunkToFaction = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, AtomicInteger> factionCounts = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, java.util.Set<String>> factionChunks = new ConcurrentHashMap<>();
    }

    private volatile State state = new State();
    private volatile boolean loaded;

    /** @return true once the index has been populated from the database */
    public boolean isLoaded() {
        return loaded;
    }

    /**
     * Replace the full contents of the index (used for the initial load and for resync).
     *
     * @param entries chunk id ({@code world:x:z}) to faction id
     */
    public synchronized void replaceAll(final Map<String, String> entries) {
        final State replacement = new State();
        for (final Map.Entry<String, String> entry : entries.entrySet()) {
            replacement.chunkToFaction.put(entry.getKey(), entry.getValue());
            replacement.factionChunks.computeIfAbsent(entry.getValue(), key -> ConcurrentHashMap.newKeySet())
                .add(entry.getKey());
            replacement.factionCounts.computeIfAbsent(entry.getValue(), key -> new AtomicInteger()).incrementAndGet();
        }
        state = replacement;
        loaded = true;
    }

    /**
     * Record that a chunk is owned by a faction, replacing any previous owner.
     *
     * @param chunkId chunk id ({@code world:x:z})
     * @param factionId owning faction id
     */
    public synchronized void put(final String chunkId, final String factionId) {
        final String previous = state.chunkToFaction.put(chunkId, factionId);
        if (factionId.equals(previous)) {
            return;
        }
        if (previous != null) {
            removeFromFaction(previous, chunkId);
            decrement(previous);
        }
        state.factionChunks.computeIfAbsent(factionId, key -> ConcurrentHashMap.newKeySet()).add(chunkId);
        state.factionCounts.computeIfAbsent(factionId, k -> new AtomicInteger()).incrementAndGet();
    }

    /**
     * Remove a chunk from the index.
     *
     * @param chunkId chunk id ({@code world:x:z})
     */
    public synchronized void remove(final String chunkId) {
        final String previous = state.chunkToFaction.remove(chunkId);
        if (previous != null) {
            removeFromFaction(previous, chunkId);
            decrement(previous);
        }
    }

    /**
     * Remove every chunk owned by a faction.
     *
     * @param factionId faction id
     */
    public synchronized void removeFaction(final String factionId) {
        final var chunks = state.factionChunks.remove(factionId);
        if (chunks != null) {
            chunks.forEach(state.chunkToFaction::remove);
        }
        state.factionCounts.remove(factionId);
    }

    /**
     * Look up the owner of a chunk.
     *
     * @param chunkId chunk id ({@code world:x:z})
     * @return the faction id, or empty if unclaimed
     */
    public Optional<String> factionAt(final String chunkId) {
        return Optional.ofNullable(state.chunkToFaction.get(chunkId));
    }

    /**
     * Number of chunks owned by a faction.
     *
     * @param factionId faction id
     * @return claim count
     */
    public int count(final String factionId) {
        final AtomicInteger n = state.factionCounts.get(factionId);
        return n == null ? 0 : Math.max(0, n.get());
    }

    /** Snapshot ownership counts without copying the chunk index. */
    public Map<String, Integer> counts() {
        final Map<String, Integer> result = new java.util.HashMap<>();
        state.factionCounts.forEach((id, count) -> result.put(id, Math.max(0, count.get())));
        return result;
    }

    /** @return total number of indexed chunks */
    public int size() {
        return state.chunkToFaction.size();
    }

    /** @return snapshot of all chunk ids to faction ids (for tests and diagnostics) */
    public Map<String, String> snapshot() {
        return Map.copyOf(state.chunkToFaction);
    }

    private void removeFromFaction(final String factionId, final String chunkId) {
        final var chunks = state.factionChunks.get(factionId);
        if (chunks != null) {
            chunks.remove(chunkId);
            if (chunks.isEmpty()) {
                state.factionChunks.remove(factionId);
            }
        }
    }

    private void decrement(final String factionId) {
        final AtomicInteger n = state.factionCounts.get(factionId);
        if (n != null && n.decrementAndGet() <= 0) {
            state.factionCounts.remove(factionId, n);
        }
    }
}
