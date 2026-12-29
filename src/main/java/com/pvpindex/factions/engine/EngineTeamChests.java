package com.pvpindex.factions.engine;

import com.pvpindex.factions.scheduler.TaskScheduler;
import com.pvpindex.factions.event.FactionLeaveEvent;
import java.util.function.BooleanSupplier;
import com.pvpindex.factions.service.ChestMergeGuard;
import com.pvpindex.factions.service.TeamChestService;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/**
 * Tracks open faction chest inventories and persists them on close.
 *
 * <p>Each viewer works on a private copy of the stored contents, so a chest may only be
 * open by one player at a time; a second copy would overwrite the first one on save.
 */
public class EngineTeamChests implements Listener, ChestMergeGuard {

    /** Result of {@link #openChest}. */
    public enum OpenResult {
        OPENED,
        NOT_FOUND,
        IN_USE,
        CANCELLED
    }

    private static final int CHEST_SIZE = 54;

    private final TeamChestService teamChestService;
    private final Logger logger;
    private TaskScheduler scheduler;
    private final Map<UUID, OpenChestSession> sessions = new ConcurrentHashMap<>();
    private final Map<ChestKey, UUID> locks = new ConcurrentHashMap<>();

    public EngineTeamChests(final TeamChestService teamChestService, final Logger logger) {
        this.teamChestService = teamChestService;
        this.logger = logger;
    }

    public void register(final Plugin plugin) {
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public OpenResult openChest(final Player player, final String factionId, final String chestName, final String title) {
        final UUID playerId = player.getUniqueId();
        // Save and release any chest this player still has open before starting another session.
        if (sessions.containsKey(playerId)) {
            player.closeInventory();
            finish(player, sessions.get(playerId));
        }
        final ChestKey key = new ChestKey(factionId, chestName.toLowerCase(Locale.ROOT));
        // Lock before loading, so the contents cannot change between the read and the save.
        synchronized (locks) {
            if (locks.putIfAbsent(key, playerId) != null) {
                return OpenResult.IN_USE;
            }
        }
        boolean opened = false;
        try {
            final var contentsOpt = teamChestService.getChestContents(factionId, chestName);
            if (contentsOpt.isEmpty()) {
                return OpenResult.NOT_FOUND;
            }
            final Inventory inventory = Bukkit.createInventory(player, CHEST_SIZE, title);
            final List<ItemStack> contents = contentsOpt.get();
            for (int i = 0; i < Math.min(contents.size(), CHEST_SIZE); i++) {
                inventory.setItem(i, contents.get(i));
            }
            sessions.put(playerId, new OpenChestSession(key, inventory));
            // Null means another plugin cancelled the open, so no close event will follow.
            opened = player.openInventory(inventory) != null;
            return opened ? OpenResult.OPENED : OpenResult.CANCELLED;
        } finally {
            if (!opened) {
                sessions.remove(playerId);
                locks.remove(key, playerId);
            }
        }
    }

    @Override
    public boolean isInUse(final String factionId) {
        return locks.keySet().stream().anyMatch(key -> key.factionId().equals(factionId));
    }

    @Override
    public boolean runIfIdle(final String factionId, final BooleanSupplier action) {
        synchronized (locks) {
            return !isInUse(factionId) && action.getAsBoolean();
        }
    }

    public void setScheduler(final TaskScheduler scheduler) {
        this.scheduler = scheduler;
    }

    /** Close the chest of a player who is no longer in the faction; the close event saves it. */
    @EventHandler
    public void onFactionLeave(final FactionLeaveEvent event) {
        final OpenChestSession session = sessions.get(event.getPlayerUUID());
        final Player player = session == null ? null : Bukkit.getPlayer(event.getPlayerUUID());
        if (player == null || !session.key().factionId().equals(event.getFaction().getId())) {
            return;
        }
        if (scheduler == null) {
            player.closeInventory();
        } else {
            scheduler.runSyncForPlayer(player, player::closeInventory);
        }
    }

    @EventHandler
    public void onInventoryClose(final InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) {
            return;
        }
        final OpenChestSession session = sessions.get(player.getUniqueId());
        if (session == null || !session.inventory().equals(event.getInventory())) {
            return;
        }
        finish(player, session);
    }

    /**
     * Save and close every open chest. Called on shutdown, where no close event reaches
     * the plugin because it is already disabled.
     */
    public void closeAll() {
        for (final Map.Entry<UUID, OpenChestSession> entry : sessions.entrySet()) {
            final Player player = Bukkit.getPlayer(entry.getKey());
            persist(entry.getValue());
            sessions.remove(entry.getKey());
            locks.remove(entry.getValue().key(), entry.getKey());
            if (player == null) {
                continue;
            }
            try {
                player.closeInventory();
            } catch (RuntimeException e) {
                // Folia rejects this off the player's region thread; the contents are already saved.
                logger.fine("Could not close team chest for " + entry.getKey() + ": " + e.getMessage());
            }
        }
    }

    private void finish(final Player player, final OpenChestSession session) {
        final UUID playerId = player.getUniqueId();
        if (session == null || !sessions.remove(playerId, session)) {
            return;
        }
        try {
            persist(session);
        } finally {
            locks.remove(session.key(), playerId);
        }
    }

    private void persist(final OpenChestSession session) {
        final ChestKey key = session.key();
        final List<ItemStack> items = new ArrayList<>(session.inventory().getSize());
        for (final ItemStack item : session.inventory().getContents()) {
            items.add(item);
        }
        if (!teamChestService.setChestContents(key.factionId(), key.chestName(), items)) {
            logger.warning("Failed to persist team chest " + key.chestName() + " for faction " + key.factionId());
        }
    }

    private record ChestKey(String factionId, String chestName) {
    }

    private record OpenChestSession(ChestKey key, Inventory inventory) {
    }
}
