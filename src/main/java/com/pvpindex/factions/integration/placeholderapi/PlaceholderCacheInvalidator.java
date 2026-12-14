package com.pvpindex.factions.integration.placeholderapi;

import com.pvpindex.factions.event.FactionBankTransactionEvent;
import com.pvpindex.factions.event.FactionChunkClaimEvent;
import com.pvpindex.factions.event.FactionChunkUnclaimEvent;
import com.pvpindex.factions.event.FactionCreateEvent;
import com.pvpindex.factions.event.FactionDisbandEvent;
import com.pvpindex.factions.event.FactionJoinEvent;
import com.pvpindex.factions.event.FactionLeaveEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * Clears the placeholder cache when faction state changes. Events can fire just before the change
 * is persisted, so the TTL remains the final backstop for staleness.
 */
public final class PlaceholderCacheInvalidator implements Listener {

    private final FactionsPlaceholders placeholders;

    public PlaceholderCacheInvalidator(final FactionsPlaceholders placeholders) {
        this.placeholders = placeholders;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onJoin(final FactionJoinEvent event) {
        placeholders.invalidateAll();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLeave(final FactionLeaveEvent event) {
        placeholders.invalidateAll();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCreate(final FactionCreateEvent event) {
        placeholders.invalidateAll();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDisband(final FactionDisbandEvent event) {
        placeholders.invalidateAll();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClaim(final FactionChunkClaimEvent event) {
        placeholders.invalidateAll();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onUnclaim(final FactionChunkUnclaimEvent event) {
        placeholders.invalidateAll();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBank(final FactionBankTransactionEvent event) {
        placeholders.invalidateAll();
    }
}
