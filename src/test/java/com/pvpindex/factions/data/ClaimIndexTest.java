package com.pvpindex.factions.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ezframework.javaquerybuilder.query.builder.QueryBuilder;
import com.pvpindex.factions.command.TestDatabase;
import com.pvpindex.factions.data.model.BoardEntry;
import com.pvpindex.factions.data.repository.BoardRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises the claim index against a real embedded H2 board table and asserts after every
 * operation that the index and the database hold exactly the same claims.
 */
class ClaimIndexTest {

    private static final String A = "aaaaaaaa-0000-0000-0000-000000000001";
    private static final String B = "bbbbbbbb-0000-0000-0000-000000000002";

    private TestDatabase db;
    private BoardRepository board;

    @BeforeEach
    void setUp() throws Exception {
        db = TestDatabase.h2();
        board = db.repositories().board();
        board.loadIndex();
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    private void assertInSync() throws Exception {
        final Map<String, String> fromDb = new HashMap<>();
        for (final BoardEntry e : board.query(new QueryBuilder().build())) {
            fromDb.put(e.getId(), e.getFactionId());
        }
        assertEquals(fromDb, board.index().snapshot(), "index drifted from database");
        final Map<String, Integer> counts = new HashMap<>();
        fromDb.values().forEach(f -> counts.merge(f, 1, Integer::sum));
        for (final String f : new String[] {A, B}) {
            assertEquals(counts.getOrDefault(f, 0), board.countByFactionId(f), "count drift for " + f);
            assertEquals(counts.getOrDefault(f, 0), board.findByFactionId(f).size());
        }
    }

    @Test
    void factionRemovalPreservesReassignedChunks() {
        final ClaimIndex index = new ClaimIndex();
        index.replaceAll(Map.of("world:0:0", A, "world:1:0", A, "world:2:0", B));
        index.put("world:0:0", B);
        index.remove("world:1:0");
        index.put("world:3:0", A);
        index.removeFaction(A);
        assertEquals(Map.of("world:0:0", B, "world:2:0", B), index.snapshot());
        assertEquals(2, index.count(B));
        assertEquals(0, index.count(A));
        index.removeFaction(B);
        assertEquals(0, index.size());
    }

    @Test
    void repeatedOwnerDoesNotChangeCount() {
        final ClaimIndex index = new ClaimIndex();
        index.put("world:0:0", A);
        index.put("world:0:0", A);
        assertEquals(1, index.count(A));
        assertEquals(Optional.of(A), index.factionAt("world:0:0"));
    }

    @Test
    @DisplayName("claim, overclaim and unclaim write through")
    void claimOverclaimUnclaim() throws Exception {
        board.claimChunk("world", 0, 0, A);
        board.claimChunk("world", 1, 0, A);
        board.claimChunk("nether", 0, 0, A);
        assertInSync();
        assertEquals(Optional.of(A), board.factionIdAt("world", 0, 0));
        assertEquals(3, board.countByFactionId(A));

        board.claimChunk("world", 0, 0, B); // overclaim
        assertInSync();
        assertEquals(Optional.of(B), board.factionIdAt("world", 0, 0));
        assertEquals(2, board.countByFactionId(A));
        assertEquals(1, board.countByFactionId(B));

        board.unclaimChunk("world", 1, 0);
        assertInSync();
        assertEquals(Optional.empty(), board.factionIdAt("world", 1, 0));
        board.unclaimChunk("world", 99, 99); // unclaiming an unclaimed chunk is a no-op
        assertInSync();
    }

    @Test
    @DisplayName("unclaim-all / disband (deleteByFactionId) removes only that faction")
    void deleteByFaction() throws Exception {
        board.claimChunk("world", 0, 0, A);
        board.claimChunk("world", 1, 0, A);
        board.claimChunk("world", 2, 0, B);
        board.deleteByFactionId(A);
        assertInSync();
        assertEquals(0, board.countByFactionId(A));
        assertEquals(Optional.of(B), board.factionIdAt("world", 2, 0));
    }

    @Test
    @DisplayName("merge-style save of an existing entry moves ownership")
    void mergeReassign() throws Exception {
        board.claimChunk("world", 0, 0, A);
        board.claimChunk("world", 1, 0, A);
        for (final BoardEntry e : board.findByFactionId(A)) {
            e.setFactionId(B);
            board.save(e);
        }
        assertInSync();
        assertEquals(2, board.countByFactionId(B));
        assertEquals(0, board.countByFactionId(A));
    }

    @Test
    @DisplayName("query-based deletes resync the index")
    void queryDeleteResyncs() throws Exception {
        board.claimChunk("world", 0, 0, A);
        board.claimChunk("world", 1, 0, B);
        board.deleteWhere(new QueryBuilder().whereEquals("faction_id", B).build());
        assertInSync();
        board.deleteAll(List.of(BoardEntry.buildId("world", 0, 0)));
        assertInSync();
        assertEquals(0, board.index().size());
    }

    @Test
    @DisplayName("loadIndex rebuilds from the database; unloaded index falls back to the database")
    void loadAndFallback() throws Exception {
        board.claimChunk("world", 7, 7, A);
        // Simulate an index that is stale relative to the database, then rebuild it.
        board.index().remove(BoardEntry.buildId("world", 7, 7));
        assertTrue(board.factionIdAt("world", 7, 7).isEmpty());
        board.loadIndex();
        assertEquals(Optional.of(A), board.factionIdAt("world", 7, 7));
        assertInSync();

        // A repository that has never loaded its index answers from the database.
        final BoardRepository unloaded = new BoardRepository(db.store());
        assertFalse(unloaded.index().isLoaded());
        assertEquals(Optional.of(A), unloaded.factionIdAt("world", 7, 7));
        assertEquals(1, unloaded.countByFactionId(A));
    }
}
