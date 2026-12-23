package com.pvpindex.factions.engine;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.config.NotificationsConfig;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.InvitationModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.scheduler.TaskScheduler;
import com.pvpindex.factions.service.FactionService;
import com.pvpindex.factions.service.AnnouncementService;
import com.pvpindex.factions.service.InviteService;
import com.pvpindex.factions.util.MsgUtil;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;

/**
 * Sends pending invite summaries when players join.
 */
public final class EngineNotifications implements Listener {

    private final InviteService inviteService;
    private final FactionService factionService;
    private final Repositories repos;
    private final Logger logger;
    private final NotificationsConfig notificationsConfig;
    private TaskScheduler taskScheduler;

    public EngineNotifications(
            final InviteService inviteService,
            final FactionService factionService,
            final Repositories repos,
            final Logger logger) {
        this(inviteService, factionService, repos, logger, null);
    }

    public EngineNotifications(
            final InviteService inviteService,
            final FactionService factionService,
            final Repositories repos,
            final Logger logger,
            final NotificationsConfig notificationsConfig) {
        this.inviteService = inviteService;
        this.factionService = factionService;
        this.repos = repos;
        this.logger = logger;
        this.notificationsConfig = notificationsConfig;
    }

    public void register(final Plugin plugin, final TaskScheduler scheduler) {
        this.taskScheduler = scheduler;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler
    public void onJoin(final PlayerJoinEvent event) {
        final Player player = event.getPlayer();
        if (taskScheduler == null) {
            return;
        }
        taskScheduler.runAsync(() -> {
            try {
                final List<InvitationModel> invites =
                    inviteService.listActiveInvitesForPlayer(player.getUniqueId());
                final PlayerModel model = repos.players().findOrCreate(player.getUniqueId().toString());
                if (!invites.isEmpty() && model.hasInviteNotifications()) {
                    taskScheduler.runSyncForPlayer(player, () -> sendInviteSummary(player, invites));
                }

                final List<com.pvpindex.factions.data.model.FactionInboxEntry> inboxEntries =
                    repos.inbox().findByPlayerId(player.getUniqueId().toString());
                final var announcements = inboxEntries.stream()
                    .filter(com.pvpindex.factions.data.model.FactionInboxEntry::isAnnouncement).toList();
                if (!announcements.isEmpty()) {
                    announcements.forEach(entry -> AnnouncementService.deliver(
                        taskScheduler, player, entry, repos, logger));
                }
                final var regular = inboxEntries.stream().filter(entry -> !entry.isAnnouncement()).toList();
                if (!regular.isEmpty()
                        && (notificationsConfig == null || notificationsConfig.isInboxEnabled())) {
                    final int maxEntries = notificationsConfig == null
                        ? 20 : notificationsConfig.getInboxMaxPerLogin();
                    final List<com.pvpindex.factions.data.model.FactionInboxEntry> toDeliver =
                        regular.size() > maxEntries
                            ? regular.subList(0, maxEntries) : regular;
                    taskScheduler.runSyncForPlayer(player, () -> {
                        if (player.isOnline()) {
                            deliverInbox(player, toDeliver);
                            taskScheduler.runAsync(() -> removeDelivered(toDeliver));
                        }
                    });
                }

                // Show faction MOTD if one is set and the player has not disabled it
                final com.pvpindex.factions.data.model.FactionModel motdFaction =
                    factionService.getFactionByPlayer(player.getUniqueId()).orElse(null);
                if (motdFaction != null && model.hasMotdNotifications()) {
                    final String motd = motdFaction.getMotd();
                    if (motd != null && !motd.isEmpty()) {
                        taskScheduler.runSyncForPlayer(player, () -> {
                            MsgUtil.sendKey(player, "motd.header",
                                "<gold>== <yellow>Faction MOTD</yellow> ==");
                            MsgUtil.sendKey(player, "motd.display", "<gray>{motd}", "motd", motd);
                        });
                    }
                }
            } catch (Exception e) {
                logger.warning("Failed to send join notifications: " + e.getMessage());
            }
        });
    }

    private void sendInviteSummary(final Player player, final List<InvitationModel> invites) {
        MsgUtil.sendKey(
            player,
            "invite.summary",
            "<gold>You have <white>{count}</white> pending faction invite(s):",
            "count",
            Integer.toString(invites.size()));
        for (final InvitationModel invite : invites) {
            final String faction = factionService.getFactionById(invite.getFactionId())
                .map(FactionModel::getName).orElse("Unknown");
            final String inviter = resolvePlayerName(invite.getInviterId());
            MsgUtil.send(player, MsgUtil.inviteListEntry(player, faction, inviter));
        }
    }

    private String resolvePlayerName(final String uuidStr) {
        try {
            final OfflinePlayer player = Bukkit.getOfflinePlayer(UUID.fromString(uuidStr));
            return player.getName() == null ? uuidStr : player.getName();
        } catch (Exception ignored) {
            return uuidStr == null ? "Unknown" : uuidStr;
        }
    }

    private void deliverInbox(
            final Player player,
            final List<com.pvpindex.factions.data.model.FactionInboxEntry> entries) {
        MsgUtil.sendKey(
            player,
            "notifications.inbox-header",
            "<gold>Missed faction notifications (<white>{count}</white>):",
            "count", Integer.toString(entries.size()));
        for (final com.pvpindex.factions.data.model.FactionInboxEntry entry : entries) {
            MsgUtil.send(player, entry.getMessage());
        }

    }
    private void removeDelivered(final List<com.pvpindex.factions.data.model.FactionInboxEntry> entries) {
        try {
            repos.inbox().deleteEntries(entries.stream()
                .map(com.pvpindex.factions.data.model.FactionInboxEntry::getId).toList());
        } catch (StorageException e) {
            logger.log(java.util.logging.Level.WARNING, "Failed to remove delivered inbox entries", e);
        }
    }
}
