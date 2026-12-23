package com.pvpindex.factions.service;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionInboxEntry;
import com.pvpindex.factions.scheduler.TaskScheduler;
import com.pvpindex.factions.util.MsgUtil;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** Queues one delivery for each current member, including offline members. */
public final class AnnouncementService {
    private static final Set<String> DELIVERING = ConcurrentHashMap.newKeySet();

    private AnnouncementService() {
    }

    public static boolean send(final TaskScheduler scheduler, final Repositories repos, final Logger logger,
            final String factionId, final String message) {
        final java.util.List<com.pvpindex.factions.data.model.PlayerModel> members;
        try {
            members = repos.players().findByFactionId(factionId);
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Failed to load announcement recipients", e);
            return false;
        }
        boolean success = true;
        for (int start = 0; start < members.size(); start += 100) {
            final var recipients = members.subList(start, Math.min(start + 100, members.size()));
            final var entries = new java.util.ArrayList<FactionInboxEntry>();
            for (final var member : recipients) {
                final FactionInboxEntry entry = new FactionInboxEntry(UUID.randomUUID().toString());
                entry.setPlayerId(member.getId());
                entry.setMessage(message);
                entry.setCreatedAt(System.currentTimeMillis());
                entry.setAnnouncement(true);
                entries.add(entry);
            }
            try {
                repos.inbox().saveBatch(entries);
            } catch (StorageException e) {
                success = false;
                logger.log(Level.WARNING, "Failed to queue announcement batch for " + factionId, e);
                continue;
            }
            for (final var entry : entries) {
                try {
                    final Player online = Bukkit.getPlayer(UUID.fromString(entry.getPlayerId()));
                    if (online != null) {
                        deliver(scheduler, online, entry, repos, logger);
                    }
                } catch (IllegalArgumentException e) {
                    success = false;
                    logger.log(Level.WARNING, "Invalid announcement recipient " + entry.getPlayerId(), e);
                }
            }
        }
        return success;
    }

    /** Deliver on the player's thread while keeping database work off that thread. */
    public static void deliver(final TaskScheduler scheduler, final Player player, final FactionInboxEntry entry,
            final Repositories repos, final Logger logger) {
        final String id = entry.getId();
        if (!DELIVERING.add(id)) {
            return;
        }
        try {
            scheduler.runAsync(() -> {
                try {
                    // A join can race with an online delivery using an older inbox snapshot.
                    if (repos.inbox().find(id).isEmpty()) {
                        DELIVERING.remove(id);
                        return;
                    }
                    scheduler.runSyncForPlayer(player, () -> {
                        try {
                            if (!player.isOnline()) {
                                DELIVERING.remove(id);
                                return;
                            }
                            MsgUtil.send(player, entry.getMessage());
                            scheduler.runAsync(() -> {
                                try {
                                    repos.inbox().deleteEntry(id);
                                } catch (StorageException e) {
                                    logger.log(Level.WARNING, "Failed to remove delivered announcement " + id, e);
                                } finally {
                                    DELIVERING.remove(id);
                                }
                            });
                        } catch (RuntimeException e) {
                            DELIVERING.remove(id);
                            logger.log(Level.WARNING, "Failed to send announcement " + id, e);
                        }
                    }, () -> DELIVERING.remove(id));
                } catch (StorageException | RuntimeException e) {
                    DELIVERING.remove(id);
                    logger.log(Level.WARNING, "Failed to prepare announcement " + id, e);
                }
            });
        } catch (RuntimeException e) {
            DELIVERING.remove(id);
            logger.log(Level.WARNING, "Failed to schedule announcement " + id, e);
        }
    }
}
