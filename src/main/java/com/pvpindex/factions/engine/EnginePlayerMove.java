package com.pvpindex.factions.engine;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.util.MsgUtil;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.plugin.Plugin;

/**
 * Announces territory transitions when a player crosses chunk borders.
 */
public final class EnginePlayerMove implements Listener {

    private final Repositories repos;
    private final FactionsConfig config;
    private final Logger logger;

    public EnginePlayerMove(
            final Repositories repos, final FactionsConfig config, final Logger logger) {
        this.repos = repos;
        this.config = config;
        this.logger = logger;
    }

    public void register(final Plugin plugin) {
        org.bukkit.Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(final PlayerMoveEvent event) {
        if (event.getTo() == null || !event.getFrom().getWorld().equals(event.getTo().getWorld())) {
            return;
        }
        final boolean sameChunk = (event.getFrom().getBlockX() >> 4) == (event.getTo().getBlockX() >> 4)
            && (event.getFrom().getBlockZ() >> 4) == (event.getTo().getBlockZ() >> 4);
        if (sameChunk) {
            return;
        }
        try {
            final String world = event.getFrom().getWorld().getName();
            final Optional<String> fromOwner = repos.board().factionIdAt(
                world, event.getFrom().getBlockX() >> 4, event.getFrom().getBlockZ() >> 4);
            final Optional<String> toOwner = repos.board().factionIdAt(
                world, event.getTo().getBlockX() >> 4, event.getTo().getBlockZ() >> 4);
            if (fromOwner.equals(toOwner)) {
                return;
            }
            final Optional<PlayerModel> playerModelOpt = repos.players().find(event.getPlayer().getUniqueId().toString());
            if (playerModelOpt.isPresent() && !playerModelOpt.get().hasTerritoryTitles()) {
                return;
            }
            final TerritoryInfo fromInfo = resolveTerritory(fromOwner);
            final TerritoryInfo toInfo = resolveTerritory(toOwner);
            if (!fromInfo.id().equals(toInfo.id())) {
                if (toInfo.claimed()) {
                    final String leader = formatLeader(toInfo.faction());
                    final var metrics = repos.players().displayMetrics(toInfo.faction().getId());
                    final int members = metrics.members();
                    final int land = repos.board().countByFactionId(toInfo.faction().getId());
                    final double power = toInfo.faction().getPowerBoost() + config.factionPowerBonus(toInfo.faction().getId())
                        + metrics.power();
                    MsgUtil.send(event.getPlayer(), MsgUtil.factionInfoHover(
                        MsgUtil.replace(
                            MsgUtil.message(event.getPlayer(), "custom.move.enter-claimed",
                                "<gold>You entered claimed faction territory: <white>{faction}"),
                            "faction", toInfo.name()),
                        toInfo.name(),
                        MsgUtil.replace(
                            MsgUtil.message(event.getPlayer(), "custom.move.info-leader",
                                "<gray>Leader: <white>{value}"),
                            "value", leader),
                        MsgUtil.replace(
                            MsgUtil.message(event.getPlayer(), "custom.move.info-members",
                                "<gray>Members: <white>{value}"),
                            "value", String.valueOf(members)),
                        MsgUtil.replace(
                            MsgUtil.message(event.getPlayer(), "custom.move.info-land",
                                "<gray>Land: <white>{value}"),
                            "value", String.valueOf(land)),
                        MsgUtil.replace(
                            MsgUtil.message(event.getPlayer(), "custom.move.info-power",
                                "<gray>Power: <white>{value}"),
                            "value", String.format(java.util.Locale.ROOT, "%.1f", power))));
                } else {
                    MsgUtil.sendKey(event.getPlayer(), "custom.move.enter",
                        "<gray>You entered: <white>{territory}", "territory", toInfo.name());
                }
            }
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Failed to check territory for move event", e);
        }
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    private TerritoryInfo resolveTerritory(final Optional<String> entry) throws StorageException {
        if (entry.isEmpty()) {
            return new TerritoryInfo(FactionModel.WILDERNESS_ID, "Wilderness", false, null);
        }
        final String factionId = entry.get();
        if (FactionModel.SAFEZONE_ID.equals(factionId)) {
            if (config.isSafeZoneEnabled()) {
                return new TerritoryInfo(FactionModel.SAFEZONE_ID, "Safezone", false, null);
            }
            return new TerritoryInfo(FactionModel.WILDERNESS_ID, "Wilderness", false, null);
        }
        if (FactionModel.WARZONE_ID.equals(factionId)) {
            if (config.isWarZoneEnabled()) {
                return new TerritoryInfo(FactionModel.WARZONE_ID, "Warzone", false, null);
            }
            return new TerritoryInfo(FactionModel.WILDERNESS_ID, "Wilderness", false, null);
        }
        final Optional<FactionModel> faction = repos.factions().find(factionId);
        if (faction.isEmpty()) {
            return new TerritoryInfo(FactionModel.WILDERNESS_ID, "Wilderness", false, null);
        }
        return new TerritoryInfo(faction.get().getId(), faction.get().getName(), true, faction.get());
    }

    private String formatLeader(final FactionModel faction) {
        if (faction.getOwnerId() == null || faction.getOwnerId().isBlank()) {
            return "Unknown";
        }
        try {
            final org.bukkit.OfflinePlayer owner = org.bukkit.Bukkit.getOfflinePlayer(
                java.util.UUID.fromString(faction.getOwnerId()));
            return owner.getName() == null ? faction.getOwnerId() : owner.getName();
        } catch (IllegalArgumentException ignored) {
            return faction.getOwnerId();
        }
    }

    private record TerritoryInfo(String id, String name, boolean claimed, FactionModel faction) {
    }
}
