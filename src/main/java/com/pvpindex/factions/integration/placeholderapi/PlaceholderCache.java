package com.pvpindex.factions.integration.placeholderapi;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Small thread-safe TTL cache for resolved placeholder values.
 *
 * <p>Keys are {@code <player uuid>|<placeholder>}. A non-positive TTL disables caching entirely.
 * Expired entries are replaced lazily on access and swept when the map grows past a threshold.
 */
final class PlaceholderCache {

    /** Loader that may throw a checked exception. */
    @FunctionalInterface
    interface Loader<E extends Exception> {
        String load() throws E;
    }

    private static final int SWEEP_THRESHOLD = 4096;

    private record Entry(String value, long expiresAtMillis) { }

    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();
    private final long ttlMillis;
    private final LongSupplier clockMillis;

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

    /**
     * Returns the cached value for the key or loads and caches it. A {@code null} loader result
     * (unknown placeholder) is returned as-is and never cached.
     */
    <E extends Exception> String get(final String playerId, final String params, final Loader<E> loader)
        throws E {
        if (!isEnabled()) {
            return loader.load();
        }
        final String key = playerId + "|" + params;
        final long now = clockMillis.getAsLong();
        final Entry cached = entries.get(key);
        if (cached != null && cached.expiresAtMillis() > now) {
            return cached.value();
        }
        final String value = loader.load();
        if (value == null) {
            entries.remove(key);
            return null;
        }
        if (entries.size() >= SWEEP_THRESHOLD) {
            entries.entrySet().removeIf(e -> e.getValue().expiresAtMillis() <= now);
        }
        entries.put(key, new Entry(value, now + ttlMillis));
        return value;
    }

    /** Drops every cached value for one player. */
    void invalidatePlayer(final String playerId) {
        final String prefix = playerId + "|";
        entries.keySet().removeIf(k -> k.startsWith(prefix));
    }

    /** Drops everything (faction-level changes can affect any member). */
    void invalidateAll() {
        entries.clear();
    }

    int size() {
        return entries.size();
    }
}
