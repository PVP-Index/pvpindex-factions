package com.pvpindex.factions.engine;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pvpindex.factions.config.NotificationsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.repository.AuditLogRepository;
import com.pvpindex.factions.data.repository.BoardRepository;
import com.pvpindex.factions.data.repository.FactionRepository;
import com.pvpindex.factions.data.repository.PlayerRepository;
import com.pvpindex.factions.scheduler.TaskScheduler;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerMoveEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EngineTerritoryAlertsTest {
    @Mock private Repositories repos;
    @Mock private NotificationsConfig config;
    @Mock private TaskScheduler scheduler;
    @Mock private BoardRepository board;
    @Mock private PlayerRepository players;
    @Mock private FactionRepository factions;
    @Mock private AuditLogRepository audits;
    @Mock(mockMaker = org.mockito.MockMakers.INLINE) private PlayerMoveEvent event;
    @Mock private Player player;
    @Mock private Location from;
    @Mock private Location to;
    @Mock private World world;
    private final UUID id = UUID.randomUUID();
    private EngineTerritoryAlerts engine;

    @BeforeEach
    void setUp() throws Exception {
        when(repos.board()).thenReturn(board);
        when(repos.players()).thenReturn(players);
        when(repos.factions()).thenReturn(factions);
        when(repos.auditLogs()).thenReturn(audits);
        when(config.isTerritoryAlertsEnabled()).thenReturn(true);
        when(config.getTerritoryAlertCooldownSeconds()).thenReturn(60);
        when(event.getFrom()).thenReturn(from);
        when(event.getTo()).thenReturn(to);
        when(event.getPlayer()).thenReturn(player);
        when(from.getWorld()).thenReturn(world);
        when(to.getWorld()).thenReturn(world);
        when(world.getName()).thenReturn("world");
        when(to.getBlockX()).thenReturn(16);
        when(player.getUniqueId()).thenReturn(id);
        when(player.getName()).thenReturn("Intruder");
        when(board.factionIdAt("world", 1, 0)).thenReturn(Optional.of("defender"));
        final PlayerModel member = new PlayerModel(id.toString());
        member.setFactionId("attacker");
        when(players.find(id.toString())).thenReturn(Optional.of(member));
        when(players.findIdsByFactionId("defender")).thenReturn(List.of());
        final FactionModel defender = new FactionModel("defender");
        defender.setRelationsJson("{\"attacker\":\"ENEMY\"}");
        when(factions.find("defender")).thenReturn(Optional.of(defender));
        doAnswer(call -> {
            call.<Runnable>getArgument(0).run();
            return null;
        }).when(scheduler).runAsync(any(Runnable.class));
        engine = new EngineTerritoryAlerts(repos, config, scheduler, Logger.getLogger("test"));
    }

    @Test
    void hostileEntryIsRecordedOnceUntilCooldownIsReset() throws Exception {
        engine.onMove(event);
        engine.onMove(event);
        verify(audits, times(2)).save(any());
        final var quit = org.mockito.Mockito.mock(org.bukkit.event.player.PlayerQuitEvent.class,
            org.mockito.Mockito.withSettings().mockMaker(org.mockito.MockMakers.INLINE));
        when(quit.getPlayer()).thenReturn(player);
        engine.onQuit(quit);
        engine.onMove(event);
        verify(audits, times(4)).save(any());
    }

    @Test
    void sameChunkAndDisabledAlertsAvoidStorage() throws Exception {
        when(to.getBlockX()).thenReturn(15);
        engine.onMove(event);
        when(config.isTerritoryAlertsEnabled()).thenReturn(false);
        engine.onMove(event);
        verify(board, never()).factionIdAt(any(), org.mockito.ArgumentMatchers.anyInt(),
            org.mockito.ArgumentMatchers.anyInt());
        verify(audits, never()).save(any());
    }
}
