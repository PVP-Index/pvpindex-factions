package com.pvpindex.factions.engine;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.Relation;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.event.FactionChunkClaimEvent;
import com.pvpindex.factions.event.FactionChunkUnclaimEvent;
import com.pvpindex.factions.util.MsgUtil;
import com.pvpindex.factions.service.RoleAccess;
import com.pvpindex.factions.service.RolePermission;
import com.pvpindex.factions.service.RaidRules;
import java.util.List;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.entity.Player;

/**
 * Handles chunk claiming and unclaiming logic with all known bug fixes applied:
 *
 * <ol>
 *   <li>Stale power check - uses real-time DB count, never a cache.</li>
 *   <li>Border logic - allows claim if any neighbor is unclaimed, own faction, or non-enemy.
 *       Rejects if ALL neighbors are enemy territory.</li>
 *   <li>NPE after disband - re-fetches faction inside the per-chunk lock.</li>
 *   <li>Concurrent-claim race - striped per-chunk locks.</li>
 *   <li>Stale max-land cache - always computed fresh from DB.</li>
 * </ol>
 */
public class EngineChunkChange {

    private com.pvpindex.factions.mission.MissionListener missionListener;

    public void setMissionListener(final com.pvpindex.factions.mission.MissionListener listener) {
        missionListener = listener;
    }

    private final Repositories repos;
    private final FactionsConfig config;
    private final Logger logger;

    /** Guards concurrent claim attempts for the same chunk. */
    private final Object[] claimLocks = createClaimLocks();

    private static Object[] createClaimLocks() {
        final Object[] locks = new Object[256];
        java.util.Arrays.setAll(locks, index -> new Object());
        return locks;
    }

    private Object claimLock(final String key) {
        return claimLocks[Math.floorMod(key.hashCode(), claimLocks.length)];
    }

    public EngineChunkChange(
            final Repositories repos,
            final FactionsConfig config,
            final Logger logger) {
        this.repos = repos;
        this.config = config;
        this.logger = logger;
    }

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    /**
     * Attempt to claim a chunk for the faction the given player belongs to.
     *
     * @param player the player issuing the claim
     * @param chunk  the chunk to claim
     * @return {@code true} if the claim succeeded
     */
    public boolean claim(final Player player, final Chunk chunk) {
        return claim(player, chunk, false);
    }

    /** Claim a chunk, optionally suppressing individual player messages for bulk operations. */
    public boolean claim(final Player player, final Chunk chunk, final boolean quiet) {
        final String chunkKey = buildKey(chunk);
        final Object lock = claimLock(chunkKey);
        synchronized (lock) {
            try {
                // 1. Resolve player model
                final Optional<PlayerModel> pmOpt = repos.players().find(player.getUniqueId().toString());
                if (pmOpt.isEmpty() || !pmOpt.get().isInFaction()) {
                    send(player, quiet, "<red>You are not in a faction.");
                    return false;
                }
                if (!RoleAccess.allows(repos, pmOpt.get(), RolePermission.LAND)) {
                    sendKey(player, quiet, "permissions.land-denied", "<red>Your role cannot manage land.");
                    return false;
                }
                final String factionId = pmOpt.get().getFactionId();

                // 2. Re-fetch faction (Bug fix #3 - disband during claim)
                final Optional<FactionModel> factionOpt = repos.factions().find(factionId);
                if (factionOpt.isEmpty()) {
                    send(player, quiet, "<red>Your faction no longer exists.");
                    return false;
                }
                final FactionModel faction = factionOpt.get();

                // 3. Check chunk is not already claimed - or attempt an overclaim
                final Optional<String> existing = repos.board().factionIdAt(
                    chunk.getWorld().getName(), chunk.getX(), chunk.getZ());
                FactionModel victimFaction = null;
                if (existing.isPresent()) {
                    final String existingFactionId = existing.get();
                    if (!config.isOverclaimingEnabled()) {
                        send(player, quiet, "<red>This chunk is already claimed.");
                        return false;
                    }
                    if (FactionModel.SAFEZONE_ID.equals(existingFactionId)
                            || FactionModel.WARZONE_ID.equals(existingFactionId)) {
                        send(player, quiet, "<red>This chunk is already claimed.");
                        return false;
                    }
                    if (existingFactionId.equals(factionId)) {
                        send(player, quiet, "<red>This chunk is already claimed by your faction.");
                        return false;
                    }
                    if (config.isOverclaimRequireEnemyRelation()
                            && getRelation(faction, existingFactionId) != Relation.ENEMY) {
                        send(player, quiet,
                            "<red>You can only overclaim land from factions you are at war with.");
                        return false;
                    }
                    final Optional<FactionModel> victimOpt = repos.factions().find(existingFactionId);
                    if (victimOpt.isPresent()) {
                        final FactionModel candidate = victimOpt.get();
                        final boolean raidable = config.isDtrMode()
                            ? RaidRules.dtrRaidable(repos, config, existingFactionId, System.currentTimeMillis())
                            : repos.board().countByFactionId(existingFactionId) > computeMaxLand(candidate, existingFactionId);
                        if (config.getRaidRecoverySeconds() > 0
                                && RaidRules.inRecovery(repos, existingFactionId, System.currentTimeMillis())) {
                            send(player, quiet, MsgUtil.message("raids.recovering",
                                "<green>This faction is protected during raid recovery."));
                            return false;
                        }
                        if (!raidable) {
                            send(player, quiet, MsgUtil.replace(
                                MsgUtil.message("claim.enemy-not-raidable",
                                    "<red>{faction} still has enough power"
                                    + " - you cannot overclaim their land yet."),
                                "faction", candidate.getName()));
                            return false;
                        }
                        // F5: Offline protection - block overclaim while all defenders are offline
                        if (config.isOfflineProtectionEnabled()) {
                            final boolean hasOnline = repos.players()
                                    .findIdsByFactionId(existingFactionId).stream()
                                    .anyMatch(m -> {
                                        try {
                                            return Bukkit.getPlayer(
                                                    java.util.UUID.fromString(m)) != null;
                                        } catch (IllegalArgumentException ignored) {
                                            return false;
                                        }
                                    });
                            if (!hasOnline) {
                                send(player, quiet, MsgUtil.replace(
                                    MsgUtil.message("claim.enemy-offline-protected",
                                        "<red>{faction} is offline - you cannot overclaim"
                                        + " their land while all members are offline."),
                                    "faction", candidate.getName()));
                                return false;
                            }
                        }
                        // F6: War shield - block overclaim during the faction's protection window
                        if (config.isWarShieldEnabled()
                                && com.pvpindex.factions.service.ShieldRules.scheduled(candidate, config)
                                && (!config.isShieldActivationBlockedDuringRaid()
                                    || !com.pvpindex.factions.service.ShieldRules.raidActive(
                                        repos, config, existingFactionId, System.currentTimeMillis()))) {
                            send(player, quiet, MsgUtil.replace(
                                MsgUtil.message("claim.shield-active",
                                    "<red>{faction} has an active war shield"
                                    + " - their territory is protected right now."),
                                "faction", candidate.getName()));
                            return false;
                        }
                        victimFaction = candidate;
                    }
                    // victimFaction null means victim row is gone - allow the claim to clean it up
                }

                // 4. Power / land check (Bug fixes #1 and #5 - real-time, no cache)
                final int currentLand = repos.board().countByFactionId(factionId);
                final int maxLand = computeMaxLand(faction, factionId);
                if (currentLand >= maxLand) {
                    send(player, quiet, "<red>Your faction does not have enough power to claim more land.");
                    return false;
                }

                // 5. Border check (Bug fix #2 - correct adjacency logic)
                // Skipped when overclaiming - any underpowered enemy chunk is fair game.
                if (victimFaction == null && !isValidBorder(chunk, factionId, faction)) {
                    send(player, quiet, "<red>You may only claim land that borders your own territory or wilderness.");
                    return false;
                }

                // 6. Fire cancellable plugin event
                final FactionChunkClaimEvent event = new FactionChunkClaimEvent(
                    faction, player.getUniqueId(),
                    chunk.getWorld().getName(), chunk.getX(), chunk.getZ(), victimFaction);
                Bukkit.getPluginManager().callEvent(event);
                if (event.isCancelled()) {
                    return false;
                }

                // 7. Persist
                repos.board().claimChunk(chunk.getWorld().getName(), chunk.getX(), chunk.getZ(), factionId);
                if (missionListener != null && victimFaction == null) {
                    final String world = chunk.getWorld().getName();
                    missionListener.action(player, factionId, com.pvpindex.factions.mission.MissionType.CLAIM,
                        world, null, true, world + ":" + chunk.getX() + ":" + chunk.getZ());
                }
                if (faction.isRaidable() && victimFaction == null) {
                    try {
                        RaidRules.recordEvent(repos, factionId, victimFaction == null ? null : victimFaction.getId(),
                            "CLAIM", chunk.getWorld().getName(), chunk.getX(), chunk.getZ(), "Territory claimed");
                    } catch (StorageException e) {
                        logger.log(Level.WARNING, "Failed to record raid territory change", e);
                    }
                }

                // Notify parties on overclaim
                if (victimFaction != null) {
                    if (missionListener != null) {
                        missionListener.overclaim(player, factionId, victimFaction.getId(), chunk.getWorld().getName());
                    }
                    try {
                        RaidRules.noteOpponent(repos, victimFaction.getId(), factionId);
                        if (config.isWarShieldEnabled()) {
                            com.pvpindex.factions.service.ShieldRules.markHostile(
                                repos, victimFaction.getId(), System.currentTimeMillis());
                        }
                        RaidRules.recordEvent(repos, victimFaction.getId(), factionId, "OVERCLAIM",
                            chunk.getWorld().getName(), chunk.getX(), chunk.getZ(),
                            "Overclaimed by " + faction.getName() + " from " + victimFaction.getName());
                    } catch (StorageException e) {
                        logger.log(Level.WARNING, "Failed to record raid", e);
                    }
                    send(player, quiet, MsgUtil.replace(
                        MsgUtil.message("claim.overclaimed",
                            "<green>You overclaimed a chunk from <yellow>{faction}<green>!"),
                        "faction", victimFaction.getName()));
                    final String victimFactionId = victimFaction.getId();
                    final int remaining = repos.board().countByFactionId(victimFactionId);
                    final String victimMsg = MsgUtil.replace(
                        MsgUtil.replace(
                            MsgUtil.message("claim.overclaimed-victim",
                                "<red><yellow>{attacker}<red> overclaimed a chunk from your territory!"
                                + " <yellow>{remaining}<red> chunk(s) remain."),
                            "attacker", faction.getName()),
                        "remaining", String.valueOf(remaining));
                    final List<String> victimMembers =
                        repos.players().findIdsByFactionId(victimFactionId);
                    for (final String memberId : victimMembers) {
                        final Player memberPlayer;
                        try {
                            memberPlayer = Bukkit.getPlayer(java.util.UUID.fromString(memberId));
                        } catch (IllegalArgumentException ignored) {
                            continue;
                        }
                        if (memberPlayer != null) {
                            MsgUtil.send(memberPlayer, victimMsg);
                        }
                    }
                }
                return true;
            } catch (StorageException e) {
                logger.log(Level.SEVERE, "Failed to claim chunk " + chunkKey, e);
                send(player, quiet, "<red>An internal error occurred. Please try again.");
                return false;
            }
        }
    }

    /**
     * Attempt to unclaim a chunk on behalf of a player.
     *
     * @param player the player issuing the unclaim
     * @param chunk  the chunk to unclaim
     * @return {@code true} if the unclaim succeeded
     */
    public boolean unclaim(final Player player, final Chunk chunk) {
        return unclaim(player, chunk, false);
    }

    /** Unclaim a chunk, optionally suppressing individual player messages for bulk operations. */
    public boolean unclaim(final Player player, final Chunk chunk, final boolean quiet) {
        return unclaim(player, chunk.getWorld().getName(), chunk.getX(), chunk.getZ(), quiet);
    }

    /** Unclaim by coordinates, without loading the chunk or needing its world to be loaded. */
    public boolean unclaim(
            final Player player, final String worldName, final int chunkX, final int chunkZ, final boolean quiet) {
        final String chunkKey = worldName + ":" + chunkX + ":" + chunkZ;
        final Object lock = claimLock(chunkKey);
        synchronized (lock) {
            try {
                final Optional<PlayerModel> pmOpt = repos.players().find(player.getUniqueId().toString());
                if (pmOpt.isEmpty() || !pmOpt.get().isInFaction()) {
                    send(player, quiet, "<red>You are not in a faction.");
                    return false;
                }
                if (!RoleAccess.allows(repos, pmOpt.get(), RolePermission.LAND)) {
                    sendKey(player, quiet, "permissions.land-denied", "<red>Your role cannot manage land.");
                    return false;
                }
                final String factionId = pmOpt.get().getFactionId();

                final Optional<String> entry = repos.board().factionIdAt(
                    worldName, chunkX, chunkZ);
                if (entry.isEmpty()) {
                    send(player, quiet, "<red>This chunk is not claimed.");
                    return false;
                }
                if (!factionId.equals(entry.get())) {
                    send(player, quiet, "<red>You can only unclaim your own faction's territory.");
                    return false;
                }

                final Optional<FactionModel> factionOpt = repos.factions().find(factionId);
                if (factionOpt.isEmpty()) {
                    // Faction gone - clean up the claim anyway
                    repos.board().unclaimChunk(worldName, chunkX, chunkZ);
                    return true;
                }

                final FactionChunkUnclaimEvent event = new FactionChunkUnclaimEvent(
                    factionOpt.get(), player.getUniqueId(),
                    worldName, chunkX, chunkZ);
                Bukkit.getPluginManager().callEvent(event);
                if (event.isCancelled()) {
                    return false;
                }

                repos.board().unclaimChunk(worldName, chunkX, chunkZ);
                if (factionOpt.get().isRaidable()) {
                    try {
                        RaidRules.recordEvent(repos, factionId, null, "UNCLAIM", worldName,
                            chunkX, chunkZ, "Territory unclaimed");
                    } catch (StorageException e) {
                        logger.log(Level.WARNING, "Failed to record raid territory change", e);
                    }
                }
                return true;
            } catch (StorageException e) {
                logger.log(Level.SEVERE, "Failed to unclaim chunk " + chunkKey, e);
                send(player, quiet, "<red>An internal error occurred. Please try again.");
                return false;
            }
        }
    }

    private static void send(final Player player, final boolean quiet, final String message) {
        if (!quiet) {
            MsgUtil.send(player, message);
        }
    }

    private static void sendKey(
            final Player player, final boolean quiet, final String key, final String fallback) {
        if (!quiet) {
            MsgUtil.sendKey(player, key, fallback);
        }
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    /**
     * Max land = total faction power (sum of member power + faction power boost) / land-per-power ratio.
     *
     * <p>Bug fix #1 and #5: computed from current database aggregates.</p>
     *
     * <p>F1 - inactive exclusion: members offline longer than the configured threshold do
     * not contribute to the total, discouraging dead factions from holding territory.</p>
     */
    public int computeMaxLand(final FactionModel faction, final String factionId)
            throws StorageException {
        if (config.isDtrMode()) {
            return RaidRules.dtrLandLimit(config, repos.players().countByFactionId(factionId), factionId);
        }
        final long cutoff = config.isPowerInactiveExclusionEnabled()
            ? System.currentTimeMillis() - config.getPowerInactiveDays() * 24L * 3600L * 1000L : 0L;
        final double totalPower = faction.getPowerBoost() + config.factionPowerBonus(factionId)
            + repos.players().liveMetrics(factionId, cutoff).activePower();
        final double landPerPower = config.getLandPerPower();
        if (landPerPower <= 0) {
            return config.getMaxLand();
        }
        return config.upgrades().claims(factionId, (int) (totalPower / landPerPower), config.getMaxLand());
    }

    /**
     * Check that the chunk borders acceptable territory.
     *
     * <p>Bug fix #2: A claim is valid if at least one of the 4 cardinal neighbors is:
     * <ul>
     *   <li>unclaimed (wilderness), or</li>
     *   <li>owned by the same faction, or</li>
     *   <li>owned by a faction that is not {@link Relation#ENEMY}.</li>
     * </ul>
     * A claim is invalid only when ALL neighbors are enemy territory.
     */
    private boolean isValidBorder(
            final Chunk chunk, final String factionId, final FactionModel faction)
            throws StorageException {
        // First claim by this faction is always valid (no existing land yet)
        if (repos.board().countByFactionId(factionId) == 0) {
            return true;
        }

        final int[][] offsets = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        final String worldName = chunk.getWorld().getName();
        for (final int[] offset : offsets) {
            final Optional<String> neighbor = repos.board().factionIdAt(
                worldName, chunk.getX() + offset[0], chunk.getZ() + offset[1]);
            if (neighbor.isEmpty()) {
                // Wilderness border - valid
                return true;
            }
            final String neighborFactionId = neighbor.get();
            if (factionId.equals(neighborFactionId)) {
                // Own territory - valid
                return true;
            }
            // Check relation to neighbor faction
            final Relation rel = getRelation(faction, neighborFactionId);
            if (rel != Relation.ENEMY) {
                return true;
            }
        }
        // All neighbors are enemy territory - not valid
        return false;
    }

    /** Determine the {@link Relation} between two factions. */
    private Relation getRelation(final FactionModel faction, final String otherFactionId)
            throws StorageException {
        if (FactionModel.SAFEZONE_ID.equals(otherFactionId)
                || FactionModel.WARZONE_ID.equals(otherFactionId)) {
            return Relation.NEUTRAL;
        }
        final Optional<FactionModel> other = repos.factions().find(otherFactionId);
        if (other.isEmpty()) {
            return Relation.NEUTRAL;
        }
        final String relationJson = faction.getRelationsJson();
        if (relationJson == null) {
            return Relation.NEUTRAL;
        }
        // Simple lookup in the relations map stored as JSON {"<id>":"ALLY",...}
        // We use a lightweight parse rather than a full Gson dependency inside the engine.
        final String token = "\"" + otherFactionId + "\":\"";
        final int start = relationJson.indexOf(token);
        if (start < 0) {
            return Relation.NEUTRAL;
        }
        final int valueStart = start + token.length();
        final int valueEnd = relationJson.indexOf('"', valueStart);
        if (valueEnd < 0) {
            return Relation.NEUTRAL;
        }
        try {
            return Relation.valueOf(relationJson.substring(valueStart, valueEnd));
        } catch (IllegalArgumentException e) {
            return Relation.NEUTRAL;
        }
    }

    private static String buildKey(final Chunk chunk) {
        return chunk.getWorld().getName() + ":" + chunk.getX() + ":" + chunk.getZ();
    }
}
