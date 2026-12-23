package com.pvpindex.factions.engine;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.config.NotificationsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.scheduler.TaskScheduler;
import com.pvpindex.factions.service.RaidRules;
import com.pvpindex.factions.util.MsgUtil;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Notifies defenders when an enemy enters their land. */
public final class EngineTerritoryAlerts implements Listener {
    private final Repositories repos;
    private final NotificationsConfig config;
    private final TaskScheduler scheduler;
    private final Logger logger;
    private final ConcurrentHashMap<UUID, Long> lastAlert = new ConcurrentHashMap<>();

    public EngineTerritoryAlerts(final Repositories repos, final NotificationsConfig config,
            final TaskScheduler scheduler, final Logger logger) {
        this.repos = repos;
        this.config = config;
        this.scheduler = scheduler;
        this.logger = logger;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(final PlayerMoveEvent event) {
        if (!config.isTerritoryAlertsEnabled() || event.getTo() == null
                || !event.getFrom().getWorld().equals(event.getTo().getWorld())) {
            return;
        }
        final int x = event.getTo().getBlockX() >> 4;
        final int z = event.getTo().getBlockZ() >> 4;
        final int fromX = event.getFrom().getBlockX() >> 4;
        final int fromZ = event.getFrom().getBlockZ() >> 4;
        if (x == fromX && z == fromZ) {
            return;
        }
        final Player intruder = event.getPlayer();
        try {
            final String world = event.getTo().getWorld().getName();
            final String target = repos.board().factionIdAt(world, x, z).orElse(null);
            if (target == null || FactionModel.SAFEZONE_ID.equals(target) || FactionModel.WARZONE_ID.equals(target)
                    || target.equals(repos.board().factionIdAt(world, fromX, fromZ).orElse(null))) {
                return;
            }
            final var member = repos.players().find(intruder.getUniqueId().toString()).orElse(null);
            if (member == null || !member.isInFaction() || target.equals(member.getFactionId())) {
                return;
            }
            final var defender = repos.factions().find(target).orElse(null);
            if (defender == null || defender.getRelationsJson() == null
                    || !defender.getRelationsJson().contains("\"" + member.getFactionId() + "\":\"ENEMY\"")) {
                return;
            }
            final long now = System.currentTimeMillis();
            final long cooldown = Math.max(1, config.getTerritoryAlertCooldownSeconds()) * 1000L;
            final UUID id = intruder.getUniqueId();
            final Long previous = lastAlert.putIfAbsent(id, now);
            if (previous != null && (now - previous < cooldown || !lastAlert.replace(id, previous, now))) {
                return;
            }
            final String name = intruder.getName();
            scheduler.runAsync(() -> {
                try {
                    RaidRules.recordEvent(repos, target, member.getFactionId(), "ENTRY", world, x, z,
                        "Enemy " + name + " entered " + world + " " + x + "," + z);
                } catch (StorageException e) {
                    logger.log(Level.WARNING, "Failed to record hostile territory entry", e);
                }
            });
            for (final String recipient : repos.players().findIdsByFactionId(target)) {
                final Player online;
                try {
                    online = Bukkit.getPlayer(UUID.fromString(recipient));
                } catch (IllegalArgumentException ignored) {
                    continue;
                }
                if (online != null) {
                    scheduler.runSyncForPlayer(online, () -> MsgUtil.sendKey(online, "territory.alert",
                        "<red>Enemy {player} entered your territory at {x}, {z} in {world}.",
                        "player", name, "x", String.valueOf(x), "z", String.valueOf(z), "world", world));
                }
            }
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Failed to evaluate territory alert", e);
        }
    }

    @EventHandler
    public void onQuit(final PlayerQuitEvent event) {
        lastAlert.remove(event.getPlayer().getUniqueId());
    }
}
