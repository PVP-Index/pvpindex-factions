package com.pvpindex.factions.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.BoardEntry;
import com.pvpindex.factions.data.repository.BoardRepository;
import com.pvpindex.factions.scheduler.TaskScheduler;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

class ClaimScanTest {
    @Test
    void processesPagesAndFinishes() throws Exception {
        final Plugin plugin = mock(Plugin.class);
        final TaskScheduler scheduler = mock(TaskScheduler.class);
        final Repositories repos = mock(Repositories.class);
        final BoardRepository board = mock(BoardRepository.class);
        when(plugin.isEnabled()).thenReturn(true);
        when(repos.board()).thenReturn(board);
        final List<BoardEntry> first = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            first.add(new BoardEntry("claim-" + i));
        }
        when(board.findPageAfter(isNull(), org.mockito.ArgumentMatchers.eq(100))).thenReturn(first);
        when(board.findPageAfter("claim-99", 100)).thenReturn(List.of(new BoardEntry("last")));
        doAnswer(call -> {
            call.<Runnable>getArgument(0).run();
            return null;
        }).when(scheduler).runAsync(any());
        doAnswer(call -> {
            call.<Runnable>getArgument(0).run();
            return null;
        }).when(scheduler).runSync(any());
        doAnswer(call -> {
            call.<Runnable>getArgument(0).run();
            return null;
        }).when(scheduler).runSyncLater(any(), org.mockito.ArgumentMatchers.eq(1L));
        final AtomicInteger count = new AtomicInteger();
        final AtomicInteger finished = new AtomicInteger();
        new ClaimScan<>(plugin, scheduler, repos, Logger.getLogger("test"), claims -> claims,
            claims -> count.addAndGet(claims.size()), finished::incrementAndGet).start();
        assertEquals(101, count.get());
        assertEquals(1, finished.get());
        verify(board).findPageAfter("claim-99", 100);
    }

    @Test
    void stopsWhenPluginIsDisabled() {
        final Plugin plugin = mock(Plugin.class);
        final TaskScheduler scheduler = mock(TaskScheduler.class);
        new ClaimScan<>(plugin, scheduler, mock(Repositories.class), Logger.getLogger("test"),
            claims -> claims, ignored -> { }, () -> { }).start();
        org.mockito.Mockito.verifyNoInteractions(scheduler);
    }
}
