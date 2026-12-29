package com.pvpindex.factions.engine;

import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerBucketEntityEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.ArmorStand;
import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.FactionFlag;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.integration.worldguard.TerritoryGuard;
import com.pvpindex.factions.service.FlagService;
import com.pvpindex.factions.service.Alliances;
import com.pvpindex.factions.service.RoleAccess;
import com.pvpindex.factions.service.RolePermission;
import com.pvpindex.factions.util.MsgUtil;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.block.Block;
import org.bukkit.entity.ChestBoat;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.minecart.HopperMinecart;
import org.bukkit.entity.minecart.StorageMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.plugin.Plugin;

/**
 * Prevents hostile interactions in claimed territory when the attacker has no permission.
 *
 * <p>Rules:
 * <ul>
 *   <li>Safezone: no pvp, no block break/place by non-members.</li>
 *   <li>Warzone: pvp allowed, no block break/place.</li>
 *   <li>Enemy territory: no block break/place.</li>
 *   <li>Own territory: access by role.</li>
 *   <li>Mutual ally territory: build by default, no containers by default.</li>
 * </ul>
 */
public final class EngineProtection implements Listener {

    private final Repositories repos;
    private final FactionsConfig config;
    private final FlagService flagService;
    private final TerritoryGuard territoryGuard;
    private final boolean wgSync;
    private final Logger logger;

    public EngineProtection(
            final Repositories repos,
            final FactionsConfig config,
            final FlagService flagService,
            final TerritoryGuard territoryGuard,
            final Logger logger) {
        this.repos = repos;
        this.config = config;
        this.flagService = flagService;
        this.territoryGuard = territoryGuard;
        this.wgSync = territoryGuard != null && territoryGuard.syncsBuildProtection();
        this.logger = logger;
    }

    public void register(final Plugin plugin) {
        org.bukkit.Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(final BlockBreakEvent event) {
        final boolean allowed = (wgSync
            ? canModifyWgSync(event.getPlayer(), event.getBlock())
            : canModify(event.getPlayer(), event.getBlock().getChunk()))
            && mayBreakContents(event.getPlayer(), event.getBlock());
        if (!allowed) {
            event.setCancelled(true);
            MsgUtil.sendKey(event.getPlayer(), "custom.protection.no-break",
                "<red>You may not break blocks in this territory.");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(final BlockPlaceEvent event) {
        final boolean allowed = wgSync
            ? canModifyWgSync(event.getPlayer(), event.getBlock())
            : canModify(event.getPlayer(), event.getBlock().getChunk());
        if (!allowed) {
            event.setCancelled(true);
            MsgUtil.sendKey(event.getPlayer(), "custom.protection.no-place",
                "<red>You may not place blocks in this territory.");
        }
    }

    /**
     * WG-sync mode: un-cancel events that WG denied for allies or override-mode admins.
     * Runs after WG (NORMAL) and our own HIGH handler so it only sees WG-cancelled events.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBlockBreakAllyUnlock(final BlockBreakEvent event) {
        if (!wgSync || !event.isCancelled()) {
            return;
        }
        if (tryUnlockForAlliedPlayer(event.getPlayer(), event.getBlock())
                && mayBreakContents(event.getPlayer(), event.getBlock())) {
            event.setCancelled(false);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBlockPlaceAllyUnlock(final BlockPlaceEvent event) {
        if (!wgSync || !event.isCancelled()) {
            return;
        }
        if (tryUnlockForAlliedPlayer(event.getPlayer(), event.getBlock())) {
            event.setCancelled(false);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(final PlayerBucketEmptyEvent event) {
        if (!mayBuildAt(event.getPlayer(), event.getBlock())) {
            event.setCancelled(true);
            MsgUtil.sendKey(event.getPlayer(), "custom.protection.no-place",
                "<red>You may not place blocks in this territory.");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(final PlayerBucketFillEvent event) {
        if (!mayBuildAt(event.getPlayer(), event.getBlock())) {
            event.setCancelled(true);
            sendNoBreak(event.getPlayer());
        }
    }

    /** Scooping up fish and axolotls. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEntity(final PlayerBucketEntityEvent event) {
        if (!mayBuildAt(event.getPlayer(), event.getEntity().getLocation().getBlock())) {
            event.setCancelled(true);
            sendNoBreak(event.getPlayer());
        }
    }

    // Armor stands, item frames and paintings

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArmorStandManipulate(final PlayerArmorStandManipulateEvent event) {
        if (!mayTouchDecoration(event.getPlayer(), event.getRightClicked())) {
            event.setCancelled(true);
            sendNoBreak(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onItemFrameUse(final PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof ItemFrame frame && !mayTouchDecoration(event.getPlayer(), frame)) {
            event.setCancelled(true);
            sendNoBreak(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDecorationDamage(final EntityDamageByEntityEvent event) {
        final org.bukkit.entity.Entity target = event.getEntity();
        if (!(target instanceof ItemFrame || target instanceof ArmorStand)) {
            return;
        }
        final Player attacker = responsiblePlayer(event.getDamager());
        if (attacker != null) {
            if (!mayTouchDecoration(attacker, target)) {
                event.setCancelled(true);
                sendNoBreak(attacker);
            }
        } else if (config.isDecorationProtectionEnabled() && isExplosive(event.getDamager())
                && isProtectedFromExplosion(target.getLocation().getBlock(), new HashMap<>(), new HashMap<>())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingBreak(final HangingBreakEvent event) {
        if (event instanceof HangingBreakByEntityEvent byEntity) {
            final Player remover = responsiblePlayer(byEntity.getRemover());
            if (remover != null) {
                if (!mayTouchDecoration(remover, event.getEntity())) {
                    event.setCancelled(true);
                    sendNoBreak(remover);
                }
                return;
            }
        }
        if (config.isDecorationProtectionEnabled() && event.getCause() == HangingBreakEvent.RemoveCause.EXPLOSION
                && isProtectedFromExplosion(event.getEntity().getLocation().getBlock(), new HashMap<>(), new HashMap<>())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingPlace(final HangingPlaceEvent event) {
        final Player player = event.getPlayer();
        if (player != null && config.isDecorationProtectionEnabled()
                && !mayBuildAt(player, event.getEntity().getLocation().getBlock())) {
            event.setCancelled(true);
        }
    }

    /** Armor stands and end crystals are placed as entities, so no block event fires. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPlace(final EntityPlaceEvent event) {
        final Player player = event.getPlayer();
        if (player != null && (event.getEntity() instanceof ArmorStand || event.getEntity() instanceof EnderCrystal)
                && !mayBuildAt(player, event.getEntity().getLocation().getBlock())) {
            event.setCancelled(true);
        }
    }

    private boolean mayBuildAt(final Player player, final Block block) {
        return wgSync ? canModifyWgSync(player, block) : canModify(player, block.getChunk());
    }

    /** Frames and stands hold items, so they need both build and container access. */
    private boolean mayTouchDecoration(final Player player, final org.bukkit.entity.Entity entity) {
        if (!config.isDecorationProtectionEnabled()) {
            return true;
        }
        final Block block = entity.getLocation().getBlock();
        return mayBuildAt(player, block) && mayUseContainer(player, block.getChunk());
    }

    private static Player responsiblePlayer(final org.bukkit.entity.Entity source) {
        if (source instanceof Projectile projectile) {
            return projectile.getShooter() instanceof Player shooter ? shooter : null;
        }
        return source instanceof Player player ? player : null;
    }

    private static boolean isExplosive(final org.bukkit.entity.Entity source) {
        return source instanceof org.bukkit.entity.Explosive || source instanceof org.bukkit.entity.Creeper
            || source instanceof org.bukkit.entity.TNTPrimed || source instanceof EnderCrystal;
    }

    private void sendNoBreak(final Player player) {
        MsgUtil.sendKey(player, "custom.protection.no-break", "<red>You may not break blocks in this territory.");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onContainerAccess(final PlayerInteractEvent event) {
        if (event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null
                || !isContainer(event.getClickedBlock())) {
            return;
        }
        if (!mayUseContainer(event.getPlayer(), event.getClickedBlock().getChunk())) {
            event.setCancelled(true);
            sendContainerDenied(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStorageEntityAccess(final PlayerInteractEntityEvent event) {
        if (isStorageVehicle(event.getRightClicked())
                && !mayUseContainer(event.getPlayer(), event.getRightClicked().getLocation().getChunk())) {
            event.setCancelled(true);
            sendContainerDenied(event.getPlayer());
        }
    }

    /** Destroying a storage minecart or boat drops its contents. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStorageVehicleDamage(final VehicleDamageEvent event) {
        if (!isStorageVehicle(event.getVehicle())) {
            return;
        }
        final org.bukkit.entity.Entity source = event.getAttacker() instanceof Projectile projectile
            && projectile.getShooter() instanceof Player shooter ? shooter : event.getAttacker();
        if (source instanceof Player player && !mayUseContainer(player, event.getVehicle().getLocation().getChunk())) {
            event.setCancelled(true);
            sendContainerDenied(player);
        }
    }

    private static boolean isContainer(final Block block) {
        return block.getState() instanceof org.bukkit.inventory.InventoryHolder;
    }

    private static boolean isStorageVehicle(final org.bukkit.entity.Entity entity) {
        return entity instanceof StorageMinecart || entity instanceof HopperMinecart || entity instanceof ChestBoat;
    }

    private void sendContainerDenied(final Player player) {
        MsgUtil.sendKey(player, "custom.protection.no-container",
            "<red>You may not access containers here.");
    }

    private boolean mayUseContainer(final Player player, final org.bukkit.Chunk chunk) {
        if (player.hasPermission("factions.bypass")) {
            return true;
        }
        try {
            final String owner = repos.board().factionIdAt(
                chunk.getWorld().getName(), chunk.getX(), chunk.getZ()).orElse(null);
            if (owner == null) {
                return true;
            }
            final PlayerModel member = repos.players().find(player.getUniqueId().toString()).orElse(null);
            if (member != null && member.isOverriding()) {
                return true;
            }
            if (FactionModel.SAFEZONE_ID.equals(owner)) {
                return !config.isSafeZoneEnabled() || !config.isSystemZoneContainerProtectionEnabled();
            }
            if (FactionModel.WARZONE_ID.equals(owner)) {
                return !config.isWarZoneEnabled() || !config.isSystemZoneContainerProtectionEnabled();
            }
            final boolean inFaction = member != null && member.isInFaction();
            if (inFaction && member.getFactionId().equals(owner)) {
                return RoleAccess.allows(repos, member, RolePermission.ACCESS);
            }
            if (!config.isContainerProtectionEnabled()) {
                return true;
            }
            return inFaction && config.isAllyContainerAccessEnabled() && mutualAllies(member.getFactionId(), owner);
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Failed to evaluate container access", e);
            return false;
        }
    }

    private boolean mutualAllies(final String first, final String second) throws StorageException {
        final Optional<FactionModel> a = repos.factions().find(first);
        final Optional<FactionModel> b = repos.factions().find(second);
        return a.isPresent() && b.isPresent() && Alliances.isMutual(a.get(), b.get());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPvp(final EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        final Player attacker;
        if (event.getDamager() instanceof Player player) {
            attacker = player;
        } else if (event.getDamager() instanceof Projectile projectile
                && projectile.getShooter() instanceof Player player) {
            attacker = player;
        } else {
            return;
        }
        if (attacker.hasPermission("factions.bypass")) {
            return;
        }
        try {
            // Friendly-fire check - applies everywhere (not just claimed land)
            if (flagService != null) {
                final Optional<PlayerModel> attackerModel =
                    repos.players().find(attacker.getUniqueId().toString());
                final Optional<PlayerModel> victimModel =
                    repos.players().find(victim.getUniqueId().toString());
                if (attackerModel.isPresent() && victimModel.isPresent()
                        && attackerModel.get().isInFaction()
                        && attackerModel.get().getFactionId().equals(victimModel.get().getFactionId())) {
                    final Optional<FactionModel> factionOpt =
                        repos.factions().find(attackerModel.get().getFactionId());
                    if (factionOpt.isPresent()
                            && !flagService.getFlag(factionOpt.get(), FactionFlag.FRIENDLY_FIRE)) {
                        event.setCancelled(true);
                        MsgUtil.sendKey(attacker, "custom.protection.friendly-fire-disabled",
                            "<red>Friendly fire is disabled in your faction.");
                        return;
                    }
                }
            }

            final org.bukkit.Chunk chunk = event.getEntity().getLocation().getChunk();
            final Optional<String> entry = repos.board().factionIdAt(
                chunk.getWorld().getName(), chunk.getX(), chunk.getZ());
            if (entry.isEmpty()) {
                // Wilderness - PvP follows server rules
                return;
            }
            final String factionId = entry.get();
            if (FactionModel.SAFEZONE_ID.equals(factionId) && config.isSafeZoneEnabled()) {
                event.setCancelled(true);
                MsgUtil.sendKey(attacker, "custom.protection.pvp-safezone",
                    "<red>PvP is disabled in the Safezone.");
                return;
            }
            if (FactionModel.WARZONE_ID.equals(factionId)) {
                // Warzone: PvP always allowed
                return;
            }
            // Regular faction territory - check PvP flag
            if (flagService != null) {
                final Optional<FactionModel> claimOwner = repos.factions().find(factionId);
                if (claimOwner.isPresent()
                        && !flagService.getFlag(claimOwner.get(), FactionFlag.PVP)) {
                    event.setCancelled(true);
                    MsgUtil.sendKey(attacker, "custom.protection.pvp-territory",
                        "<red>PvP is disabled in this territory.");
                }
            }
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Failed to evaluate PvP protection", e);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(final EntityExplodeEvent event) {
        final Map<String, Boolean> protection = new HashMap<>();
        final Map<ExplosionChunk, Optional<String>> owners = new HashMap<>();
        event.blockList().removeIf(block -> isProtectedFromExplosion(block, protection, owners));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(final BlockExplodeEvent event) {
        final Map<String, Boolean> protection = new HashMap<>();
        final Map<ExplosionChunk, Optional<String>> owners = new HashMap<>();
        event.blockList().removeIf(block -> isProtectedFromExplosion(block, protection, owners));
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockSpread(final BlockSpreadEvent event) {
        // Cancel fire spread in territory where the fire-spread flag is off
        if (event.getSource().getType() != org.bukkit.Material.FIRE) {
            return;
        }
        try {
            final org.bukkit.Chunk chunk = event.getSource().getChunk();
            final Optional<String> entry = repos.board().factionIdAt(
                chunk.getWorld().getName(), chunk.getX(), chunk.getZ());
            if (entry.isEmpty()) {
                return;
            }
            final String factionId = entry.get();
            if (FactionModel.SAFEZONE_ID.equals(factionId)
                    || FactionModel.WARZONE_ID.equals(factionId)) {
                return;
            }
            if (flagService != null) {
                final Optional<FactionModel> factionOpt = repos.factions().find(factionId);
                if (factionOpt.isPresent()
                        && !flagService.getFlag(factionOpt.get(), FactionFlag.FIRE_SPREAD)) {
                    event.setCancelled(true);
                }
            }
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Failed to check fire-spread protection", e);
        }
    }

    private record ExplosionChunk(String world, int x, int z) {
    }

    private boolean isProtectedFromExplosion(final Block block, final Map<String, Boolean> protection,
            final Map<ExplosionChunk, Optional<String>> owners) {
        try {
            final ExplosionChunk chunk = new ExplosionChunk(block.getWorld().getName(), block.getX() >> 4, block.getZ() >> 4);
            Optional<String> entry = owners.get(chunk);
            if (entry == null) {
                entry = repos.board().factionIdAt(chunk.world(), chunk.x(), chunk.z());
                owners.put(chunk, entry);
            }
            if (entry.isEmpty()) {
                return false;
            }
            final String factionId = entry.get();
            final Boolean cached = protection.get(factionId);
            if (cached != null) {
                return cached;
            }
            final boolean protectedFaction = isFactionProtectedFromExplosion(factionId);
            protection.put(factionId, protectedFaction);
            return protectedFaction;
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Failed to check explosion protection", e);
            return true; // Fail-safe: protect on error
        }
    }

    private boolean isFactionProtectedFromExplosion(final String factionId) throws StorageException {
        if (FactionModel.SAFEZONE_ID.equals(factionId) || FactionModel.WARZONE_ID.equals(factionId)) {
            return true;
        }
        if (flagService == null) {
            return true;
        }
        return repos.factions().find(factionId)
            .map(faction -> !flagService.getFlag(faction, FactionFlag.EXPLOSIONS))
            .orElse(true);
    }

    /**
     * Fast-path for WG-sync mode. WG already validated membership at NORMAL priority;
     * by the time this runs (HIGH, ignoreCancelled=true) WG has cancelled enemy blocks.
     * We only do a DB lookup for wilderness (no faction region) and bypass permission.
     */
    private boolean canModifyWgSync(final Player player, final org.bukkit.block.Block block) {
        if (player.hasPermission("factions.bypass")) {
            return true;
        }
        // WorldGuard handles membership; enforce role restrictions for members here.
        if (territoryGuard.isFactionRegion(block.getLocation())) {
            try {
                final var member = repos.players().find(player.getUniqueId().toString()).orElse(null);
                final var chunk = block.getChunk();
                final String owner = repos.board().factionIdAt(
                    chunk.getWorld().getName(), chunk.getX(), chunk.getZ()).orElse(null);
                if (member != null && member.isInFaction() && member.getFactionId().equals(owner)) {
                    return member.isOverriding() || RoleAccess.allows(repos, member, RolePermission.BUILD);
                }
                return true;
            } catch (StorageException e) {
                logger.log(Level.WARNING, "Failed to evaluate role permissions", e);
                return false;
            }
        }
        // No WG faction region → wilderness or un-synced; fall through to DB check
        return canModify(player, block.getChunk());
    }

    /**
     * Returns true if the block event should be un-cancelled for the player.
     * Used by the HIGHEST handlers in WG-sync mode to restore access for allies and
     * override-mode admins who were denied by WG at NORMAL priority.
     */
    private boolean tryUnlockForAlliedPlayer(final Player player,
            final org.bukkit.block.Block block) {
        try {
            if (!territoryGuard.isFactionRegion(block.getLocation())) {
                return false; // not a faction region - let WG decision stand
            }
            if (player.hasPermission("factions.bypass")) {
                return true;
            }
            final Optional<PlayerModel> pm = repos.players().find(player.getUniqueId().toString());
            if (pm.isPresent() && pm.get().isOverriding()) {
                return true;
            }
            if (pm.isEmpty() || !pm.get().isInFaction()) {
                return false;
            }
            final Optional<String> entry = repos.board().factionIdAt(
                block.getWorld().getName(), block.getChunk().getX(), block.getChunk().getZ());
            if (entry.isEmpty()) {
                return false;
            }
            final String factionId = entry.get();
            if (FactionModel.SAFEZONE_ID.equals(factionId)
                    || FactionModel.WARZONE_ID.equals(factionId)) {
                return false;
            }
            if (factionId.equals(pm.get().getFactionId())) {
                return RoleAccess.allows(repos, pm.get(), RolePermission.BUILD);
            }
            final Optional<FactionModel> playerFaction =
                repos.factions().find(pm.get().getFactionId());
            if (playerFaction.isEmpty()) {
                return false;
            }
            return config.isAllyBuildEnabled() && mutualAllies(pm.get().getFactionId(), factionId);
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Failed to evaluate ally unlock", e);
            return false;
        }
    }

    private boolean mayBreakContents(final Player player, final Block block) {
        return !isContainer(block) || mayUseContainer(player, block.getChunk());
    }

    private boolean canModify(final Player player, final org.bukkit.Chunk chunk) {
        try {
            if (player.hasPermission("factions.bypass")) {
                return true;
            }
            final Optional<String> entry = repos.board().factionIdAt(
                chunk.getWorld().getName(), chunk.getX(), chunk.getZ());
            if (entry.isEmpty()) {
                return true; // Wilderness - allowed
            }
            final Optional<PlayerModel> pm = repos.players().find(player.getUniqueId().toString());
            if (pm.isPresent() && pm.get().isOverriding()) {
                return true;
            }
            final String factionId = entry.get();
            if (FactionModel.SAFEZONE_ID.equals(factionId) && config.isSafeZoneEnabled()) {
                return false; // Safezone - no building
            }
            if (FactionModel.WARZONE_ID.equals(factionId) && config.isWarZoneEnabled()) {
                return false; // Warzone - no building
            }

            if (pm.isEmpty() || !pm.get().isInFaction()) {
                return false; // Non-member in claimed territory
            }
            if (factionId.equals(pm.get().getFactionId())) {
                return RoleAccess.allows(repos, pm.get(), RolePermission.BUILD);
            }

            // Only a mutual alliance lets outsiders build
            return config.isAllyBuildEnabled() && mutualAllies(pm.get().getFactionId(), factionId);
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Failed to check build protection", e);
            return false; // Fail-safe: deny on error
        }
    }
}
