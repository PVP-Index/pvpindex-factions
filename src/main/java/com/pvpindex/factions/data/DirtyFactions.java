package com.pvpindex.factions.data;

import java.util.HashSet;
import java.util.Set;

/** Tracks factions whose power or land may require a raidable check. */
public final class DirtyFactions {
    public record Batch(boolean all, Set<String> ids) {
    }

    private Set<String> pending = new HashSet<>();
    private boolean all = true;
    private final ThreadLocal<Changes> transaction = new ThreadLocal<>();

    private static final class Changes {
        private final Set<String> ids = new HashSet<>();
        private boolean all;
        private int depth;
    }

    public void mark(final String id) {
        if (id == null || id.isBlank()) {
            return;
        }
        final Changes changes = transaction.get();
        if (changes != null) {
            changes.ids.add(id);
            return;
        }
        synchronized (this) {
            if (!all) {
                pending.add(id);
            }
        }
    }

    public void markAll() {
        final Changes changes = transaction.get();
        if (changes != null) {
            changes.all = true;
            return;
        }
        synchronized (this) {
            all = true;
            pending.clear();
        }
    }

    /** Defer changes until the enclosing repository transaction completes. */
    public void begin() {
        Changes changes = transaction.get();
        if (changes == null) {
            changes = new Changes();
            transaction.set(changes);
        }
        changes.depth++;
    }

    public void end() {
        final Changes changes = transaction.get();
        if (changes == null || --changes.depth > 0) {
            return;
        }
        transaction.remove();
        if (changes.all) {
            markAll();
        } else {
            changes.ids.forEach(this::mark);
        }
    }

    public synchronized Batch drain() {
        final Batch result = new Batch(all, Set.copyOf(pending));
        all = false;
        pending = new HashSet<>();
        return result;
    }
}
