package com.pvpindex.factions.mission;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.event.FactionJoinEvent;
import com.pvpindex.factions.event.FactionLeaveEvent;
import java.time.Instant;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Observe successful gameplay events at MONITOR priority. */
public final class MissionListener implements Listener {
    private final MissionService service;
    private final Repositories repos;
    private final Logger log;
    private volatile long nextWarning;

    public MissionListener(final MissionService service, final Repositories repos, final Logger log) {
        this.service = service;
        this.repos = repos;
        this.log = log;
    }

    private static String address(final Player player) {
        return player.getAddress() == null || player.getAddress().getAddress() == null
            ? null : player.getAddress().getAddress().getHostAddress();
    }

    public void action(final Player player, final String faction, final MissionType type, final String world,
            final org.bukkit.Material material, final boolean own, final String subject) {
        action(player, faction, type, world, material, own, subject, null);
    }

    private void action(final Player player, final String faction, final MissionType type, final String world,
            final org.bukkit.Material material, final boolean own, final String subject, final String enemyFaction) {
        if (!service.catalog().uses(type) || !service.catalog().allows(player.getGameMode())) {
            return;
        }
        final long age = service.catalog().minAgeHours() * 3600000L;
        if (age > 0 && (player.getFirstPlayed() <= 0
                || System.currentTimeMillis() - player.getFirstPlayed() < age)) {
            return;
        }
        service.record(faction, player.getUniqueId(), player.getName(), type, world, material, own, subject,
            service.catalog().sharedIp() ? address(player) : null, enemyFaction, Instant.now());
    }

    public void raidTransition(final String faction, final boolean started, final String opponent) {
        if (!service.catalog().uses(MissionType.RAID_WIN)
                && !service.catalog().uses(MissionType.RAID_DEFENSE_WIN)) {
            return;
        }
        try {
            if (started) {
                com.pvpindex.factions.service.RaidRules.missionRaidStart(repos, faction, System.currentTimeMillis());
            } else {
                final long win = com.pvpindex.factions.service.RaidRules.missionRaidEnd(repos, faction, opponent != null);
                if (win > 0) {
                    service.raidDefenseWin(faction, win, Instant.now());
                }
            }
        } catch (StorageException e) {
            warn(e);
        }
    }

    public void overclaim(final Player player, final String attacker, final String defender, final String world) {
        if (!service.catalog().uses(MissionType.RAID_WIN)
                && !service.catalog().uses(MissionType.RAID_DEFENSE_WIN)) {
            return;
        }
        try {
            if (com.pvpindex.factions.service.RaidRules.missionRaidOverclaim(
                    repos, defender, System.currentTimeMillis())) {
                action(player, attacker, MissionType.RAID_WIN, world, null, false, defender);
            }
        } catch (StorageException e) {
            warn(e);
        }
    }

    public static boolean ore(final org.bukkit.Material material) {
        return material != null && (material.name().endsWith("_ORE") || material == org.bukkit.Material.ANCIENT_DEBRIS);
    }

    private void block(final Player player, final org.bukkit.block.Block block, final MissionType type) {
        if (!service.catalog().enabled() || !service.catalog().uses(type)) {
            return;
        }
        try {
            final String faction = service.faction(player.getUniqueId());
            if (faction == null) {
                return;
            }
            final String world = block.getWorld().getName();
            final boolean own = service.catalog().needsTerritory(type) && repos.board()
                .factionIdAt(world, block.getX() >> 4, block.getZ() >> 4).filter(faction::equals).isPresent();
            action(player, faction, type, world, block.getType(), own,
                world + ":" + block.getX() + ":" + block.getY() + ":" + block.getZ());
        } catch (StorageException e) {
            warn(e);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(final BlockBreakEvent event) {
        block(event.getPlayer(), event.getBlock(), MissionType.BLOCK_BREAK);
        if (ore(event.getBlock().getType())) {
            block(event.getPlayer(), event.getBlock(), MissionType.ORE_MINE);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(final BlockPlaceEvent event) {
        if (event.canBuild()) {
            block(event.getPlayer(), event.getBlockPlaced(), MissionType.BLOCK_PLACE);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(final PlayerDeathEvent event) {
        if (!service.catalog().enabled() || !service.catalog().uses(MissionType.ENEMY_KILL)
                && !service.catalog().uses(MissionType.DEFEND_TERRITORY)
                && !service.catalog().uses(MissionType.DEFEND_RAID)
                && !service.catalog().uses(MissionType.RAID_DEFENSE_WIN)) {
            return;
        }
        final Player victim = event.getEntity();
        final Player killer = victim.getKiller();
        if (killer == null || killer.getUniqueId().equals(victim.getUniqueId())) {
            return;
        }
        if (service.catalog().rejectSameIpKills() && address(killer) != null
                && address(killer).equals(address(victim))) {
            return;
        }
        try {
            final String source = service.faction(killer.getUniqueId());
            final String target = service.faction(victim.getUniqueId());
            if (source == null || target == null || source.equals(target)) {
                return;
            }
            final var faction = repos.factions().find(source).orElse(null);
            final String relations = faction == null ? "" : faction.getRelationsJson();
            if (relations.replaceAll("\\s", "").contains("\"" + target + "\":\"ENEMY\"")) {
                action(killer, source, MissionType.ENEMY_KILL, victim.getWorld().getName(), null, false,
                    victim.getUniqueId().toString(), target);
                if (service.catalog().uses(MissionType.DEFEND_TERRITORY)
                        || service.catalog().uses(MissionType.DEFEND_RAID)
                        || service.catalog().uses(MissionType.RAID_DEFENSE_WIN)) {
                    final var location = victim.getLocation();
                    final String world = victim.getWorld().getName();
                    if (repos.board().factionIdAt(world, location.getBlockX() >> 4, location.getBlockZ() >> 4)
                            .filter(source::equals).isPresent()) {
                        action(killer, source, MissionType.DEFEND_TERRITORY, world, null, true,
                            victim.getUniqueId().toString(), target);
                        if (faction.isRaidable()) {
                            if (service.catalog().uses(MissionType.RAID_DEFENSE_WIN)) {
                                com.pvpindex.factions.service.RaidRules.noteOpponent(repos, source, target);
                            }
                            action(killer, source, MissionType.DEFEND_RAID, world, null, true,
                                victim.getUniqueId().toString(), target);
                        }
                    }
                }
            }
        } catch (StorageException e) {
            warn(e);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onJoin(final FactionJoinEvent event) { service.invalidate(event.getPlayerUUID()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLeave(final FactionLeaveEvent event) { service.invalidate(event.getPlayerUUID()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDisband(final com.pvpindex.factions.event.FactionDisbandEvent event) {
        service.invalidateFaction(event.getFaction().getId());
    }

    @EventHandler
    public void onQuit(final PlayerQuitEvent event) { service.invalidate(event.getPlayer().getUniqueId()); }

    private void warn(final StorageException e) {
        final long now = System.currentTimeMillis();
        if (now >= nextWarning) {
            nextWarning = now + 60000;
            log.log(Level.WARNING, "Could not track faction mission", e);
        }
    }
}
