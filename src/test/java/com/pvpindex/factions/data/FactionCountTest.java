package com.pvpindex.factions.data;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pvpindex.factions.command.TestDatabase;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.repository.FactionRepository;
import org.junit.jupiter.api.Test;

class FactionCountTest {

    @Test
    void countRespectsTransaction() throws Exception {
        try (var db = TestDatabase.h2()) {
            final var factions = new FactionRepository(db.store(), db.dataSource());
            factions.transaction(() -> {
                final var faction = new FactionModel("first");
                faction.setName("First");
                factions.save(faction);
                assertEquals(1, factions.countAll());
            });
        }
    }

    @Test
    void countUsesCurrentDatabaseContents() throws Exception {
        try (var db = TestDatabase.h2()) {
            final var factions = new FactionRepository(db.store(), db.dataSource());
            assertEquals(0, factions.countAll());
            final var first = new FactionModel("first");
            first.setName("First");
            final var second = new FactionModel("second");
            second.setName("Second");
            factions.save(first);
            factions.save(second);
            assertEquals(2, factions.countAll());
            factions.delete("first");
            assertEquals(1, factions.countAll());
        }
    }
}
