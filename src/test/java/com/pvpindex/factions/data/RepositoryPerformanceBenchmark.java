package com.pvpindex.factions.data;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pvpindex.factions.command.TestDatabase;
import com.pvpindex.factions.data.repository.PlayerRepository;
import java.sql.PreparedStatement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Opt-in H2 microbenchmark. Run with -Dtest=RepositoryPerformanceBenchmark -Dperf.benchmark=true. */
@EnabledIfSystemProperty(named = "perf.benchmark", matches = "true")
class RepositoryPerformanceBenchmark {

    @Test
    void compareMemberQueries() throws Exception {
        try (var db = TestDatabase.h2()) {
            try (var connection = db.dataSource().getConnection();
                 PreparedStatement insert = connection.prepareStatement(
                     "INSERT INTO players (id, faction_id) VALUES (?, ?)")) {
                connection.setAutoCommit(false);
                for (int i = 0; i < 10_000; i++) {
                    insert.setString(1, "player-" + i);
                    insert.setString(2, "faction-" + i % 100);
                    insert.addBatch();
                }
                insert.executeBatch();
                connection.commit();
            }
            final var players = new PlayerRepository(db.store(), db.dataSource());
            assertEquals(100, players.findByFactionId("faction-0").size());
            assertEquals(100, players.countByFactionId("faction-0"));
            assertEquals(100, players.findIdsByFactionId("faction-0").size());
            for (int i = 0; i < 20; i++) {
                players.findByFactionId("faction-0");
                players.countByFactionId("faction-0");
                players.findIdsByFactionId("faction-0");
            }
            long start = System.nanoTime();
            for (int i = 0; i < 100; i++) {
                players.findByFactionId("faction-" + i);
            }
            final long models = System.nanoTime() - start;
            start = System.nanoTime();
            for (int i = 0; i < 100; i++) {
                players.countByFactionId("faction-" + i);
            }
            final long counts = System.nanoTime() - start;
            start = System.nanoTime();
            for (int i = 0; i < 100; i++) {
                players.findIdsByFactionId("faction-" + i);
            }
            final long ids = System.nanoTime() - start;
            System.out.printf("H2 10,000 players / 100 factions, 100 queries: models %.1f ms, count %.1f ms, IDs %.1f ms%n",
                models / 1e6, counts / 1e6, ids / 1e6);
        }
    }
}
