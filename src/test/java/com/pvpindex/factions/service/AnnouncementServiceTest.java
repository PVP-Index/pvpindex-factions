package com.pvpindex.factions.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionInboxEntry;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.repository.FactionInboxRepository;
import com.pvpindex.factions.data.repository.PlayerRepository;
import com.pvpindex.factions.scheduler.TaskScheduler;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AnnouncementServiceTest {
    @Mock private Repositories repos;
    @Mock private PlayerRepository players;
    @Mock private FactionInboxRepository inbox;
    @Mock private TaskScheduler scheduler;

    @Test
    void queuesOneEntryForEachOfflineMember() throws Exception {
        final PlayerModel first = new PlayerModel(UUID.randomUUID().toString());
        final PlayerModel second = new PlayerModel(UUID.randomUUID().toString());
        when(repos.players()).thenReturn(players);
        when(repos.inbox()).thenReturn(inbox);
        when(players.findByFactionId("faction")).thenReturn(List.of(first, second));
        final var inline = org.mockito.Mockito.withSettings().mockMaker(org.mockito.MockMakers.INLINE);
        try (var ignored = mockStatic(Bukkit.class, inline)) {
            assertTrue(AnnouncementService.send(scheduler, repos, Logger.getLogger("test"), "faction", "Hello"));
        }
        @SuppressWarnings({"unchecked", "rawtypes"})
        final ArgumentCaptor<List<FactionInboxEntry>> entries = ArgumentCaptor.forClass((Class) List.class);
        verify(inbox).saveBatch(entries.capture());
        assertEquals(List.of(first.getId(), second.getId()),
            entries.getValue().stream().map(FactionInboxEntry::getPlayerId).toList());
        assertTrue(entries.getValue().stream().allMatch(FactionInboxEntry::isAnnouncement));
    }

    @Test
    void deliveryMovesStorageOffPlayerThreadAndSuppressesDuplicates() throws Exception {
        final var entry = new FactionInboxEntry(UUID.randomUUID().toString());
        entry.setMessage("Hello");
        final var player = org.mockito.Mockito.mock(org.bukkit.entity.Player.class);
        final var tasks = new java.util.ArrayDeque<Runnable>();
        final var playerTasks = new java.util.ArrayDeque<Runnable>();
        when(repos.inbox()).thenReturn(inbox);
        when(inbox.find(entry.getId())).thenReturn(java.util.Optional.of(entry));
        when(player.isOnline()).thenReturn(true);
        org.mockito.Mockito.doAnswer(call -> {
            tasks.add(call.getArgument(0));
            return null;
        }).when(scheduler).runAsync(org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.doAnswer(call -> {
            playerTasks.add(call.getArgument(1));
            return null;
        }).when(scheduler).runSyncForPlayer(org.mockito.ArgumentMatchers.eq(player),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        final var logger = Logger.getLogger("test");
        AnnouncementService.deliver(scheduler, player, entry, repos, logger);
        AnnouncementService.deliver(scheduler, player, entry, repos, logger);
        assertEquals(1, tasks.size());
        org.mockito.Mockito.verify(inbox, org.mockito.Mockito.never()).find(entry.getId());
        tasks.remove().run();
        assertEquals(1, playerTasks.size());
        try (var ignored = mockStatic(com.pvpindex.factions.util.MsgUtil.class,
                org.mockito.Mockito.withSettings().mockMaker(org.mockito.MockMakers.INLINE))) {
            playerTasks.remove().run();
        }
        org.mockito.Mockito.verify(inbox, org.mockito.Mockito.never()).deleteEntry(entry.getId());
        tasks.remove().run();
        verify(inbox).deleteEntry(entry.getId());
    }

    @Test
    void missingAnnouncementReleasesDeliveryGuard() throws Exception {
        final var entry = new FactionInboxEntry(UUID.randomUUID().toString());
        final var player = org.mockito.Mockito.mock(org.bukkit.entity.Player.class);
        final var tasks = new java.util.ArrayDeque<Runnable>();
        when(repos.inbox()).thenReturn(inbox);
        org.mockito.Mockito.doAnswer(call -> {
            tasks.add(call.getArgument(0));
            return null;
        }).when(scheduler).runAsync(org.mockito.ArgumentMatchers.any());
        final var logger = Logger.getLogger("test");
        AnnouncementService.deliver(scheduler, player, entry, repos, logger);
        tasks.remove().run();
        AnnouncementService.deliver(scheduler, player, entry, repos, logger);
        assertEquals(1, tasks.size());
        tasks.remove().run();
        org.mockito.Mockito.verify(scheduler, org.mockito.Mockito.never())
            .runSyncForPlayer(org.mockito.ArgumentMatchers.eq(player),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }
}
