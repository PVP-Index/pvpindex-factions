package com.pvpindex.factions.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class DirtyFactionsTest {
    @Test
    void batchesChangesAndDefersTransactions() {
        final DirtyFactions tracker = new DirtyFactions();
        assertTrue(tracker.drain().all());
        tracker.mark("first");
        tracker.begin();
        tracker.mark("second");
        tracker.begin();
        tracker.mark("third");
        tracker.end();
        assertEquals(Set.of("first"), tracker.drain().ids());
        tracker.end();
        final var batch = tracker.drain();
        assertFalse(batch.all());
        assertEquals(Set.of("second", "third"), batch.ids());
        tracker.begin();
        tracker.markAll();
        tracker.end();
        assertTrue(tracker.drain().all());
    }
}
