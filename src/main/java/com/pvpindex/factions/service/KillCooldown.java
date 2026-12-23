package com.pvpindex.factions.service;

import java.util.LinkedHashMap;
import java.util.Map;

/** Bounds repeated rewards for the same pair, including reciprocal kills. */
public final class KillCooldown {
    private final Map<String, Long> expires = new LinkedHashMap<>();
    private final int capacity;

    public KillCooldown(final int capacity) {
        this.capacity = Math.max(1, capacity);
    }

    public synchronized boolean allow(final String first, final String second, final long now, final long duration) {
        if (duration <= 0) {
            return true;
        }
        final String key = first.compareTo(second) < 0 ? first + ":" + second : second + ":" + first;
        final Long until = expires.get(key);
        if (until != null && until > now) {
            return false;
        }
        expires.remove(key);
        expires.put(key, now + duration);
        if (expires.size() > capacity) {
            expires.remove(expires.keySet().iterator().next());
        }
        return true;
    }
}
