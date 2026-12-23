package com.pvpindex.factions.integration;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.BoardEntry;
import com.pvpindex.factions.scheduler.TaskScheduler;
import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.plugin.Plugin;

/** Reads claim pages asynchronously and applies each page on the global scheduler. */
public final class ClaimScan<T> {
    @FunctionalInterface
    public interface Prepare<T> {
        T prepare(List<BoardEntry> claims) throws StorageException;
    }

    private static final int PAGE_SIZE = 100;
    private final Plugin plugin;
    private final TaskScheduler scheduler;
    private final Repositories repos;
    private final Logger logger;
    private final Prepare<T> prepare;
    private final Consumer<T> apply;
    private final Runnable finished;

    public ClaimScan(final Plugin plugin, final TaskScheduler scheduler, final Repositories repos,
            final Logger logger, final Prepare<T> prepare, final Consumer<T> apply, final Runnable finished) {
        this.plugin = plugin;
        this.scheduler = scheduler;
        this.repos = repos;
        this.logger = logger;
        this.prepare = prepare;
        this.apply = apply;
        this.finished = finished;
    }

    public void start() {
        read(null);
    }

    private void read(final String afterId) {
        if (!plugin.isEnabled()) {
            return;
        }
        scheduler.runAsync(() -> {
            try {
                final List<BoardEntry> claims = repos.board().findPageAfter(afterId, PAGE_SIZE);
                final T page = prepare.prepare(claims);
                scheduler.runSync(() -> {
                    if (!plugin.isEnabled()) {
                        return;
                    }
                    apply.accept(page);
                    if (claims.size() < PAGE_SIZE) {
                        finished.run();
                    } else {
                        final String next = claims.get(claims.size() - 1).getId();
                        scheduler.runSyncLater(() -> read(next), 1);
                    }
                });
            } catch (StorageException e) {
                logger.log(Level.WARNING, "Claim integration scan failed", e);
            }
        });
    }
}
