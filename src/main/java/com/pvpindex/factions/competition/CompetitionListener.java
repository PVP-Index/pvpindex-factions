package com.pvpindex.factions.competition;

import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.event.FactionCreateEvent;
import com.pvpindex.factions.event.FactionDisbandEvent;
import com.pvpindex.factions.event.FactionJoinEvent;
import com.pvpindex.factions.event.FactionLeaveEvent;
import com.pvpindex.factions.scheduler.TaskScheduler;
import java.net.InetSocketAddress;
import java.util.Objects;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.Plugin;

/** Tracks only players inside configured control point chunks. */
public final class CompetitionListener implements Listener {
    private final CompetitionService service;
    private final Repositories repos;
    private final TaskScheduler scheduler;
    private final Plugin plugin;
    private final java.util.concurrent.ConcurrentMap<UUID, java.util.Optional<String>> members =
        new java.util.concurrent.ConcurrentHashMap<>();

    public CompetitionListener(final CompetitionService service, final Repositories repos,
            final TaskScheduler scheduler, final Plugin plugin) {
        this.service = service;
        this.repos = repos;
        this.scheduler = scheduler;
        this.plugin = plugin;
    }

    private static CompetitionService.Chunk chunk(final Location location) {
        return new CompetitionService.Chunk(location.getWorld().getName(), location.getBlockX() >> 4,
            location.getBlockZ() >> 4);
    }

    private String faction(final UUID player) {
        return members.computeIfAbsent(player, id -> {
            try {
                return repos.players().find(id.toString()).filter(p -> p.isInFaction())
                    .map(p -> p.getFactionId());
            } catch (com.github.ezframework.jaloquent.exception.StorageException e) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "Could not resolve competition faction", e);
                return java.util.Optional.empty();
            }
        }).orElse(null);
    }

    private void update(final Player player, final Location location) {
        if (location == null || location.getWorld() == null) {
            return;
        }
        final var chunk = chunk(location);
        service.move(player.getUniqueId(), service.tracks(chunk) ? faction(player.getUniqueId()) : null, chunk);
    }

    public void start() {
        for (final Player player : plugin.getServer().getOnlinePlayers()) {
            scheduler.runSyncForPlayer(player, () -> update(player, player.getLocation()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void move(final PlayerMoveEvent event) {
        if (event instanceof PlayerTeleportEvent || event.getTo() == null) {
            return;
        }
        if ((event.getFrom().getBlockX() >> 4) != (event.getTo().getBlockX() >> 4)
                || (event.getFrom().getBlockZ() >> 4) != (event.getTo().getBlockZ() >> 4)) {
            update(event.getPlayer(), event.getTo());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleport(final PlayerTeleportEvent event) { update(event.getPlayer(), event.getTo()); }

    @EventHandler
    public void world(final PlayerChangedWorldEvent event) { update(event.getPlayer(), event.getPlayer().getLocation()); }

    @EventHandler
    public void join(final PlayerJoinEvent event) { update(event.getPlayer(), event.getPlayer().getLocation()); }

    @EventHandler
    public void quit(final PlayerQuitEvent event) {
        final UUID id = event.getPlayer().getUniqueId();
        members.remove(id);
        service.remove(id);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void factionCreate(final FactionCreateEvent event) {
        setFaction(event.getCreatorUUID(), event.getFaction().getId());
    }

    private void setFaction(final UUID id, final String faction) {
        members.put(id, java.util.Optional.of(faction));
        final Player player = plugin.getServer().getPlayer(id);
        if (player != null) {
            scheduler.runSyncForPlayer(player, () -> service.move(id, faction, chunk(player.getLocation())));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void factionJoin(final FactionJoinEvent event) {
        setFaction(event.getPlayerUUID(), event.getFaction().getId());
    }

    @EventHandler
    public void factionLeave(final FactionLeaveEvent event) {
        members.put(event.getPlayerUUID(), java.util.Optional.empty());
        service.remove(event.getPlayerUUID());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void disband(final FactionDisbandEvent event) {
        service.disband(event.getFaction().getId(), System.currentTimeMillis());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void death(final PlayerDeathEvent event) {
        final Player victim = event.getEntity();
        final Player killer = victim.getKiller();
        if (killer == null || killer.getUniqueId().equals(victim.getUniqueId())) {
            return;
        }
        final InetSocketAddress a = killer.getAddress();
        final InetSocketAddress b = victim.getAddress();
        if (a != null && b != null && Objects.equals(a.getAddress(), b.getAddress())) {
            return;
        }
        service.kill(faction(killer.getUniqueId()), faction(victim.getUniqueId()), killer.getUniqueId(),
            victim.getUniqueId(), System.currentTimeMillis());
    }
}
