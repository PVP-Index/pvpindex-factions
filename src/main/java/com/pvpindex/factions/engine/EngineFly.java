package com.pvpindex.factions.engine;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.Relation;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.scheduler.CancelableTask;
import com.pvpindex.factions.scheduler.TaskScheduler;
import com.pvpindex.factions.service.FactionService;
import com.pvpindex.factions.util.MsgUtil;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

/**
 * Switches faction flight off once the player is no longer entitled to it. Checked on a
 * short timer so that leaving, kicks, unclaims, teleports and approaching enemies are all covered.
 */
public class EngineFly implements Listener {

    private static final long PERIOD_TICKS = 10L;
    private static final long FALL_PROTECTION_MILLIS = 15_000L;

    private final FactionService factionService;
    private final Repositories repos;
    private final FactionsConfig config;
    private final TaskScheduler scheduler;
    private final Logger logger;
    private final Map<UUID, Long> fallProtectedUntil = new ConcurrentHashMap<>();
    private CancelableTask task;

    public EngineFly(
            final FactionService factionService,
            final Repositories repos,
            final FactionsConfig config,
            final TaskScheduler scheduler,
            final Logger logger) {
        this.factionService = factionService;
        this.repos = repos;
        this.config = config;
        this.scheduler = scheduler;
        this.logger = logger;
    }

    public void start(final Plugin plugin) {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        task = scheduler.scheduleAsyncTimer(() -> scheduler.runSync(this::checkAll), PERIOD_TICKS, PERIOD_TICKS);
    }

    /** Ground every flying player on shutdown, so flight never outlives the plugin. */
    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (final Player player : Bukkit.getOnlinePlayers()) {
            if (factionService.isFactionFlyEnabled(player.getUniqueId())) {
                try {
                    disable(player);
                } catch (RuntimeException e) {
                    // Folia rejects this off the player's region thread.
                    logger.fine("Could not disable flight for " + player.getUniqueId() + ": " + e.getMessage());
                }
            }
        }
    }

    private void checkAll() {
        for (final Player player : Bukkit.getOnlinePlayers()) {
            if (factionService.isFactionFlyEnabled(player.getUniqueId())) {
                scheduler.runSyncForPlayer(player, () -> check(player));
            }
        }
    }

    /** Disable the player's faction flight if it is no longer allowed where they are. */
    void check(final Player player) {
        if (!factionService.isFactionFlyEnabled(player.getUniqueId()) || isAllowed(player)) {
            return;
        }
        disable(player);
        MsgUtil.sendKey(player, "fly.disabled", "<yellow>Faction fly disabled.");
    }

    private boolean isAllowed(final Player player) {
        if (!config.isFlyEnabled()) {
            return false;
        }
        try {
            final PlayerModel member = repos.players().find(player.getUniqueId().toString()).orElse(null);
            if (member == null || !member.isInFaction()) {
                return false;
            }
            final Chunk chunk = player.getLocation().getChunk();
            if (config.isFlyRequireOwnTerritory() && !member.getFactionId().equals(repos.board()
                    .factionIdAt(chunk.getWorld().getName(), chunk.getX(), chunk.getZ()).orElse(null))) {
                return false;
            }
            return !config.isFlyDisableOnThreat() || !enemyIn(chunk, member.getFactionId());
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Failed to check faction flight", e);
            return false;
        }
    }

    private boolean enemyIn(final Chunk chunk, final String factionId) throws StorageException {
        final FactionModel own = repos.factions().find(factionId).orElse(null);
        if (own == null) {
            return false;
        }
        for (final Entity entity : chunk.getEntities()) {
            if (!(entity instanceof Player other)) {
                continue;
            }
            final PlayerModel model = repos.players().find(other.getUniqueId().toString()).orElse(null);
            // Enemy relations are stored on both sides, so reading our own is enough.
            if (model != null && model.isInFaction() && own.getRelationsJson() != null
                    && own.getRelationsJson().contains(
                        "\"" + model.getFactionId() + "\":\"" + Relation.ENEMY.name() + "\"")) {
                return true;
            }
        }
        return false;
    }

    private void disable(final Player player) {
        factionService.setFactionFlyEnabled(player.getUniqueId(), false);
        // Creative and spectator flight does not come from this plugin.
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        if (player.isFlying() && config.isFlyPreventFallDamage()) {
            fallProtectedUntil.put(player.getUniqueId(), System.currentTimeMillis() + FALL_PROTECTION_MILLIS);
        }
        player.setFlying(false);
        player.setAllowFlight(false);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFallDamage(final EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL || !(event.getEntity() instanceof Player player)) {
            return;
        }
        final Long until = fallProtectedUntil.remove(player.getUniqueId());
        if (until != null && until >= System.currentTimeMillis()) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(final PlayerQuitEvent event) {
        if (factionService.isFactionFlyEnabled(event.getPlayer().getUniqueId())) {
            disable(event.getPlayer());
        }
    }
}
