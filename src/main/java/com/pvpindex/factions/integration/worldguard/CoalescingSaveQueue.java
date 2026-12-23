package com.pvpindex.factions.integration.worldguard;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Serializes saves per key and combines requests made while a save is in progress. */
final class CoalescingSaveQueue<K> {
    private static final class State<K> {
        private final K key;
        private final Object ioLock = new Object();
        private long requested;
        private long saved;
        private boolean running;

        State(final K key) {
            this.key = key;
        }
    }

    private final Map<K, State<K>> states = new HashMap<>();
    private final Consumer<Runnable> schedule;
    private final Predicate<K> save;
    private boolean closed;

    CoalescingSaveQueue(final Consumer<Runnable> schedule, final Predicate<K> save) {
        this.schedule = schedule;
        this.save = save;
    }

    void request(final K key) {
        final State<K> state;
        synchronized (this) {
            if (closed) {
                return;
            }
            state = states.computeIfAbsent(key, State::new);
            state.requested++;
            if (state.running) {
                return;
            }
            state.running = true;
        }
        schedule.accept(() -> drain(state));
    }

    private void drain(final State<K> state) {
        while (true) {
            synchronized (state.ioLock) {
                final long version;
                synchronized (this) {
                    if (closed) {
                        state.running = false;
                        return;
                    }
                    version = state.requested;
                }
                final boolean success = save.test(state.key);
                synchronized (this) {
                    if (!success) {
                        state.running = false;
                        return;
                    }
                    state.saved = version;
                    if (state.requested == version) {
                        state.running = false;
                        return;
                    }
                }
            }
        }
    }

    /** Flush outstanding requests after preventing new background saves. */
    void close() {
        final ArrayList<State<K>> pending;
        synchronized (this) {
            closed = true;
            pending = new ArrayList<>(states.values());
        }
        for (final State<K> state : pending) {
            synchronized (state.ioLock) {
                synchronized (this) {
                    if (state.saved == state.requested) {
                        continue;
                    }
                }
                if (save.test(state.key)) {
                    synchronized (this) {
                        state.saved = state.requested;
                    }
                }
            }
        }
    }
}
