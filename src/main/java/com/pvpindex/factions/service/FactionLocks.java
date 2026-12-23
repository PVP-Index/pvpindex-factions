package com.pvpindex.factions.service;

/** Bounded locks for bank and upgrade changes. Acquire pairs in index order. */
public final class FactionLocks {
    private static final Object[] LOCKS = new Object[256];

    static {
        java.util.Arrays.setAll(LOCKS, ignored -> new Object());
    }

    private FactionLocks() { }

    private static int index(final String id) {
        return (id.hashCode() ^ (id.hashCode() >>> 16)) & (LOCKS.length - 1);
    }

    public static Object lock(final String id) { return LOCKS[index(id)]; }

    public record Pair(Object first, Object second) { }

    public static Pair pair(final String a, final String b) {
        final int first = index(a);
        final int second = index(b);
        return new Pair(LOCKS[Math.min(first, second)], LOCKS[Math.max(first, second)]);
    }
}
