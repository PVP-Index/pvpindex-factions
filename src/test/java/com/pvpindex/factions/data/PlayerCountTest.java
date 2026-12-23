package com.pvpindex.factions.data;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pvpindex.factions.command.TestDatabase;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.repository.PlayerRepository;
import org.junit.jupiter.api.Test;

class PlayerCountTest {

    @Test
    void countsCurrentMembersIncludingTransactionWrites() throws Exception {
        try (var db = TestDatabase.h2()) {
            final var players = new PlayerRepository(db.store(), db.dataSource());
            final var first = new PlayerModel("first");
            first.setFactionId("faction");
            players.save(first);
            assertEquals(1, players.countByFactionId("faction"));
            assertEquals(java.util.List.of("first"), players.findIdsByFactionId("faction"));
            assertEquals(0, players.countByFactionId("other"));
            players.transaction(() -> {
                final var second = new PlayerModel("second");
                second.setFactionId("faction");
                players.save(second);
                assertEquals(2, players.countByFactionId("faction"));
            });
            assertEquals(2, players.countByFactionId("faction"));
        }
    }
}
