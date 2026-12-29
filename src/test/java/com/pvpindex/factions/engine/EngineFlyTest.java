package com.pvpindex.factions.engine;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.repository.BoardRepository;
import com.pvpindex.factions.data.repository.FactionRepository;
import com.pvpindex.factions.data.repository.PlayerRepository;
import com.pvpindex.factions.scheduler.TaskScheduler;
import com.pvpindex.factions.service.FactionService;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;

class EngineFlyTest {

    private final FactionService service = mock(FactionService.class);
    private final Repositories repos = mock(Repositories.class);
    private final FactionsConfig config = mock(FactionsConfig.class);
    private final PlayerRepository players = mock(PlayerRepository.class);
    private final BoardRepository board = mock(BoardRepository.class);
    private final FactionRepository factions = mock(FactionRepository.class);
    private final Player player = mock(Player.class);
    private final Chunk chunk = mock(Chunk.class);
    private final UUID uuid = UUID.randomUUID();
    private final PlayerModel model = new PlayerModel(uuid.toString());
    private final FactionModel own = new FactionModel("own");
    private EngineFly engine;

    private static <T> T mockFinal(final Class<T> type) {
        return mock(type, withSettings().mockMaker(MockMakers.INLINE));
    }

    @BeforeEach
    void setUp() throws Exception {
        when(repos.players()).thenReturn(players);
        when(repos.board()).thenReturn(board);
        when(repos.factions()).thenReturn(factions);
        when(factions.find("own")).thenReturn(Optional.of(own));
        model.setFactionId("own");
        when(players.find(uuid.toString())).thenReturn(Optional.of(model));
        final World world = mock(World.class);
        when(world.getName()).thenReturn("world");
        when(chunk.getWorld()).thenReturn(world);
        when(chunk.getEntities()).thenReturn(new Entity[0]);
        final Location location = mock(Location.class);
        when(location.getChunk()).thenReturn(chunk);
        when(player.getLocation()).thenReturn(location);
        when(player.getUniqueId()).thenReturn(uuid);
        when(player.isFlying()).thenReturn(true);
        when(board.factionIdAt("world", 0, 0)).thenReturn(Optional.of("own"));
        when(config.isFlyEnabled()).thenReturn(true);
        when(config.isFlyRequireOwnTerritory()).thenReturn(true);
        when(config.isFlyDisableOnThreat()).thenReturn(true);
        when(config.isFlyPreventFallDamage()).thenReturn(true);
        when(service.isFactionFlyEnabled(uuid)).thenReturn(true);
        engine = new EngineFly(service, repos, config, mock(TaskScheduler.class), Logger.getLogger("test"));
    }

    @Test
    void keepsFlightAtHome() {
        engine.check(player);
        verify(player, never()).setAllowFlight(false);
    }

    @Test
    void revokesOutsideOwnTerritoryAndSparesTheFall() throws Exception {
        when(board.factionIdAt("world", 0, 0)).thenReturn(Optional.of("enemy"));
        engine.check(player);
        verify(player).setAllowFlight(false);
        verify(service).setFactionFlyEnabled(uuid, false);

        final EntityDamageEvent fall = mockFinal(EntityDamageEvent.class);
        when(fall.getCause()).thenReturn(EntityDamageEvent.DamageCause.FALL);
        when(fall.getEntity()).thenReturn(player);
        engine.onFallDamage(fall);
        verify(fall).setCancelled(true);
    }

    @Test
    void revokesAfterLeavingTheFaction() {
        model.setFactionId(null);
        engine.check(player);
        verify(player).setAllowFlight(false);
    }

    @Test
    void revokesWhenAnEnemyIsInTheChunk() throws Exception {
        final Player enemy = mock(Player.class);
        final UUID enemyId = UUID.randomUUID();
        when(enemy.getUniqueId()).thenReturn(enemyId);
        final PlayerModel enemyModel = new PlayerModel(enemyId.toString());
        enemyModel.setFactionId("foe");
        when(players.find(enemyId.toString())).thenReturn(Optional.of(enemyModel));
        own.setRelationsJson("{\"foe\":\"ENEMY\"}");
        when(chunk.getEntities()).thenReturn(new Entity[] {enemy});
        engine.check(player);
        verify(player).setAllowFlight(false);
    }

    @Test
    void ignoresPlayersNotUsingFactionFly() {
        when(service.isFactionFlyEnabled(uuid)).thenReturn(false);
        model.setFactionId(null);
        engine.check(player);
        verify(player, never()).setAllowFlight(any(Boolean.class));
    }
}
