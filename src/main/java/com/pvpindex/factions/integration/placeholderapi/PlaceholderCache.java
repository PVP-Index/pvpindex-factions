package com.pvpindex.factions.integration.placeholderapi;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

/** Bounded, thread-safe cache of resolved placeholder values. */
final class PlaceholderCache {

    @FunctionalInterface
    interface Loader<E extends Exception> {
        String load() throws E;
    }

    private static final int CAPACITY = 4096;

    private record Key(String playerId, String params) { }
    private record Entry(String value, long expiresAtMillis) { }

    private final Map<Key, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);
    private final Map<String, Set<Key>> keysByPlayer = new HashMap<>();
    private final long ttlMillis;
    private final LongSupplier clockMillis;
    private long generation;

    PlaceholderCache(final int ttlSeconds) {
        this(ttlSeconds, System::currentTimeMillis);
    }

    PlaceholderCache(final int ttlSeconds, final LongSupplier clockMillis) {
        this.ttlMillis = Math.max(0, ttlSeconds) * 1000L;
        this.clockMillis = clockMillis;
    }

    boolean isEnabled() {
        return ttlMillis > 0;
    }

    <E extends Exception> String get(final String playerId, final String params, final Loader<E> loader) throws E {
        if (!isEnabled()) {
            return loader.load();
        }
        final Key key = new Key(playerId, params);
        final long version;
        synchronized (this) {
            final Entry entry = entries.get(key);
            if (entry != null && entry.expiresAtMillis() > clockMillis.getAsLong()) {
                return entry.value();
            }
            remove(key);
            version = generation;
        }
        final String value = loader.load();
        if (value == null) {
            return null;
        }
        synchronized (this) {
            if (version == generation) {
                entries.put(key, new Entry(value, clockMillis.getAsLong() + ttlMillis));
                keysByPlayer.computeIfAbsent(playerId, ignored -> new HashSet<>()).add(key);
                if (entries.size() > CAPACITY) {
                    remove(entries.keySet().iterator().next());
                }
            }
        }
        return value;
    }

    private void remove(final Key key) {
        entries.remove(key);
        final Set<Key> keys = keysByPlayer.get(key.playerId());
        if (keys != null) {
            keys.remove(key);
            if (keys.isEmpty()) {
                keysByPlayer.remove(key.playerId());
            }
        }
    }

    synchronized void invalidatePlayer(final String playerId) {
        generation++;
        final Set<Key> keys = keysByPlayer.remove(playerId);
        if (keys != null) {
            keys.forEach(entries::remove);
        }
    }

    synchronized void invalidateAll() {
        generation++;
        entries.clear();
        keysByPlayer.clear();
    }

    synchronized int size() {
        return entries.size();
    }
}
