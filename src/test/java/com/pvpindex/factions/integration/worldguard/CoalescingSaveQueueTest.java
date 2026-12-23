package com.pvpindex.factions.integration.worldguard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class CoalescingSaveQueueTest {

    @Test
    void combinesRequestsAndFlushesPendingSaves() {
        final List<Runnable> tasks = new ArrayList<>();
        final List<String> saves = new ArrayList<>();
        final var queue = new CoalescingSaveQueue<String>(tasks::add, key -> saves.add(key));
        queue.request("world");
        queue.request("world");
        assertEquals(1, tasks.size());
        tasks.remove(0).run();
        assertEquals(List.of("world"), saves);
        queue.request("other");
        queue.close();
        tasks.remove(0).run();
        assertEquals(List.of("world", "other"), saves);
    }

    @Test
    void retriesFailedSaveOnClose() {
        final List<Runnable> tasks = new ArrayList<>();
        final AtomicBoolean success = new AtomicBoolean(false);
        final AtomicInteger attempts = new AtomicInteger();
        final var queue = new CoalescingSaveQueue<String>(tasks::add, key -> {
            attempts.incrementAndGet();
            return success.get();
        });
        queue.request("world");
        tasks.remove(0).run();
        success.set(true);
        queue.close();
        assertTrue(tasks.isEmpty());
        assertEquals(2, attempts.get());
    }
}
