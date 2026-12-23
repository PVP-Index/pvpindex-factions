package com.pvpindex.factions.integration.placeholderapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.repository.PlayerRepository;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;
import org.bukkit.OfflinePlayer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("PlaceholderCache")
class PlaceholderCacheTest {

    private final AtomicLong clock = new AtomicLong(1_000L);

    @Test
    @DisplayName("cache hit avoids a second load")
    void hitAvoidsSecondLoad() {
        final PlaceholderCache cache = new PlaceholderCache(5, clock::get);
        final AtomicInteger loads = new AtomicInteger();

        assertEquals("v1", cache.get("p", "x", () -> "v" + loads.incrementAndGet()));
        assertEquals("v1", cache.get("p", "x", () -> "v" + loads.incrementAndGet()));
        assertEquals(1, loads.get());
    }

    @Test
    @DisplayName("TTL expiry refetches")
    void expiryRefetches() {
        final PlaceholderCache cache = new PlaceholderCache(5, clock::get);
        final AtomicInteger loads = new AtomicInteger();

        cache.get("p", "x", () -> "v" + loads.incrementAndGet());
        clock.addAndGet(4_999L);
        assertEquals("v1", cache.get("p", "x", () -> "v" + loads.incrementAndGet()));
        clock.addAndGet(1L);
        assertEquals("v2", cache.get("p", "x", () -> "v" + loads.incrementAndGet()));
    }

    @Test
    @DisplayName("TTL of 0 disables caching")
    void zeroDisables() {
        final PlaceholderCache cache = new PlaceholderCache(0, clock::get);
        final AtomicInteger loads = new AtomicInteger();

        cache.get("p", "x", () -> "v" + loads.incrementAndGet());
        cache.get("p", "x", () -> "v" + loads.incrementAndGet());
        assertFalse(cache.isEnabled());
        assertEquals(2, loads.get());
        assertEquals(0, cache.size());
    }

    @Test
    @DisplayName("null results are not cached")
    void nullNotCached() {
        final PlaceholderCache cache = new PlaceholderCache(5, clock::get);
        final AtomicInteger loads = new AtomicInteger();

        assertNull(cache.get("p", "x", () -> {
            loads.incrementAndGet();
            return null;
        }));
        assertNull(cache.get("p", "x", () -> {
            loads.incrementAndGet();
            return null;
        }));
        assertEquals(2, loads.get());
    }

    @Test
    @DisplayName("invalidatePlayer only drops that player")
    void invalidatePlayerIsScoped() {
        final PlaceholderCache cache = new PlaceholderCache(5, clock::get);
        cache.get("a", "x", () -> "1");
        cache.get("a", "y", () -> "2");
        cache.get("b", "x", () -> "3");

        cache.invalidatePlayer("a");

        assertEquals(1, cache.size());
        assertEquals("3", cache.get("b", "x", () -> "other"));
        assertEquals("new", cache.get("a", "x", () -> "new"));
    }

    @Test
    void cacheEvictsLeastRecentlyUsedEntries() {
        final PlaceholderCache cache = new PlaceholderCache(60, clock::get);
        for (int i = 0; i < 4096; i++) {
            final String id = "player-" + i;
            cache.get(id, "x", () -> id);
        }
        cache.get("player-0", "x", () -> "unexpected");
        cache.get("new", "x", () -> "new");
        assertEquals(4096, cache.size());
        assertEquals("player-0", cache.get("player-0", "x", () -> "unexpected"));
        assertEquals("reloaded", cache.get("player-1", "x", () -> "reloaded"));
    }

    @Test
    @DisplayName("invalidateAll empties the cache")
    void invalidateAllClears() {
        final PlaceholderCache cache = new PlaceholderCache(5, clock::get);
        cache.get("a", "x", () -> "1");
        cache.get("b", "x", () -> "2");

        cache.invalidateAll();

        assertEquals(0, cache.size());
        assertTrue(cache.isEnabled());
    }

    @Test
    @DisplayName("FactionsPlaceholders hits the repository once per TTL window and after invalidation")
    void placeholdersUseCache() throws Exception {
        final Repositories repos = mock(Repositories.class);
        final PlayerRepository players = mock(PlayerRepository.class);
        final OfflinePlayer offline = mock(OfflinePlayer.class);
        final UUID uuid = UUID.randomUUID();
        final PlayerModel model = new PlayerModel(uuid.toString());
        when(offline.getUniqueId()).thenReturn(uuid);
        when(repos.players()).thenReturn(players);
        when(players.find(uuid.toString())).thenReturn(Optional.of(model));

        final FactionsPlaceholders placeholders = new FactionsPlaceholders(
            repos, Logger.getLogger("test"), new PlaceholderCache(5, clock::get));

        placeholders.onRequest(offline, "player_power");
        placeholders.onRequest(offline, "player_power");
        verify(players, times(1)).find(uuid.toString());

        placeholders.invalidatePlayer(uuid);
        placeholders.onRequest(offline, "player_power");
        verify(players, times(2)).find(uuid.toString());

        placeholders.invalidateAll();
        placeholders.onRequest(offline, "player_power");
        verify(players, times(3)).find(uuid.toString());

        clock.addAndGet(5_000L);
        placeholders.onRequest(offline, "player_power");
        verify(players, times(4)).find(uuid.toString());
    }

    @Test
    @DisplayName("FactionsPlaceholders with cache disabled queries every time")
    void placeholdersDisabledCache() throws Exception {
        final Repositories repos = mock(Repositories.class);
        final PlayerRepository players = mock(PlayerRepository.class);
        final OfflinePlayer offline = mock(OfflinePlayer.class);
        final UUID uuid = UUID.randomUUID();
        when(offline.getUniqueId()).thenReturn(uuid);
        when(repos.players()).thenReturn(players);
        when(players.find(uuid.toString())).thenReturn(Optional.empty());

        final FactionsPlaceholders placeholders =
            new FactionsPlaceholders(repos, Logger.getLogger("test"), 0);
        placeholders.onRequest(offline, "player_power");
        placeholders.onRequest(offline, "player_power");

        verify(players, times(2)).find(uuid.toString());
    }
}
