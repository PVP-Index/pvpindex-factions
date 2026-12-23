package com.pvpindex.factions.competition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pvpindex.factions.competition.CompetitionRecords.WarStatus;
import com.pvpindex.factions.data.Repositories;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CompetitionServiceTest {
    private CompetitionService service;
    private static final long NOW = 1_000_000L;
    private static final CompetitionService.Chunk CHUNK = new CompetitionService.Chunk("world", 0, 0);

    @BeforeEach
    void setup() throws Exception {
        final var repos = mock(Repositories.class);
        final var repository = mock(com.pvpindex.factions.data.repository.CompetitionRepository.class);
        when(repos.competition()).thenReturn(repository);
        when(repository.all()).thenReturn(List.of());
        final var point = new CompetitionConfig.Point("citadel", "world", 0, 0, 1, 3, 1, 10, 2, 2);
        final var config = new CompetitionConfig(true, 1000000, true, true, true, 10, 1, 50, 1,
            60000, 30000, 10000, 5000, 1, 5, 10, 3600000, List.of(100.0), List.of(point));
        service = new CompetitionService(config, repos, Logger.getAnonymousLogger(), false);
        service.load(NOW);
    }

    @Test
    void contestedCaptureResetsAndHoldingScores() {
        final UUID a = UUID.randomUUID();
        final UUID b = UUID.randomUUID();
        service.move(a, "a", CHUNK);
        service.tick(NOW + 1000);
        service.tick(NOW + 2000);
        service.move(b, "b", CHUNK);
        service.tick(NOW + 3000);
        assertEquals(2, service.points().get(0).factions());
        service.remove(b);
        service.tick(NOW + 4000);
        service.tick(NOW + 5000);
        assertNull(service.points().get(0).owner());
        service.tick(NOW + 6000);
        assertEquals("a", service.points().get(0).owner());
        service.tick(NOW + 7000);
        service.tick(NOW + 8000);
        assertEquals(12, service.leaderboard(service.current().id(), 1).get(0).points());
    }

    @Test
    void rapidRecaptureChangesOwnershipWithoutAwardingPoints() {
        final UUID defender = UUID.randomUUID();
        service.move(defender, "a", CHUNK);
        service.tick(NOW + 1000);
        service.tick(NOW + 4000);
        service.remove(defender);
        service.move(UUID.randomUUID(), "b", CHUNK);
        service.tick(NOW + 5000);
        service.tick(NOW + 8000);
        assertEquals("b", service.points().get(0).owner());
        assertTrue(service.leaderboard(service.current().id(), 10).stream().noneMatch(s -> s.faction().equals("b")));
    }

    @Test
    void warRequiresAcceptanceAndKillsAreRateLimited() {
        assertNull(service.declare("a", "b", NOW));
        assertNotNull(service.respond("a", "b", true, NOW));
        assertNull(service.respond("b", "a", true, NOW));
        final UUID a = UUID.randomUUID();
        final UUID b = UUID.randomUUID();
        service.kill("a", "b", a, b, NOW + 1000);
        service.kill("a", "b", a, b, NOW + 2000);
        service.kill("b", "a", b, a, NOW + 3000);
        assertEquals(1, service.wars("a").get(0).firstScore());
        assertEquals(0, service.wars("a").get(0).secondScore());
        service.tick(NOW + 60000);
        assertEquals(WarStatus.ENDED, service.wars("a").get(0).status());
        assertEquals("a", service.wars("a").get(0).winner());
        assertNotNull(service.declare("a", "b", NOW + 60001));
    }

    @Test
    void rolloverPreservesHistoryAndResetsLiveState() {
        final String old = service.current().id();
        assertNull(service.declare("a", "b", NOW));
        assertNull(service.respond("b", "a", true, NOW));
        assertTrue(service.rollover(NOW + 1000, 123));
        assertFalse(service.rollover(NOW + 2000, 123));
        assertEquals(2, service.seasons().size());
        assertTrue(service.seasons().stream().filter(s -> s.id().equals(old)).findFirst().orElseThrow().closed());
        assertEquals(WarStatus.CANCELLED, service.wars("a").get(0).status());
    }

    @Test
    void disbandCancelsWarsAndReleasesPoints() {
        service.move(UUID.randomUUID(), "a", CHUNK);
        service.tick(NOW + 3000);
        assertEquals("a", service.points().get(0).owner());
        service.declare("a", "b", NOW + 3000);
        service.disband("a", NOW + 4000);
        assertNull(service.points().get(0).owner());
        assertEquals(WarStatus.CANCELLED, service.wars("a").get(0).status());
    }
}
