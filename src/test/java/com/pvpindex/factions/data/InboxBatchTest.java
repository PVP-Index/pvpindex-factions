package com.pvpindex.factions.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pvpindex.factions.command.TestDatabase;
import com.pvpindex.factions.data.model.FactionInboxEntry;
import java.util.List;
import org.junit.jupiter.api.Test;

class InboxBatchTest {

    @Test
    void deletesOnlyRequestedEntries() throws Exception {
        try (var db = TestDatabase.h2()) {
            final var inbox = db.repositories().inbox();
            for (final String id : List.of("one", "two", "three")) {
                final var entry = new FactionInboxEntry(id);
                entry.setPlayerId("player");
                entry.setMessage("message");
                entry.setCreatedAt(1L);
                entry.setAnnouncement(false);
                inbox.save(entry);
            }
            inbox.deleteEntries(List.of("one", "three"));
            assertEquals(List.of("two"), inbox.findByPlayerId("player").stream()
                .map(FactionInboxEntry::getId).toList());
            inbox.deleteEntries(List.of());
            assertTrue(inbox.find("two").isPresent());
        }
    }
}
