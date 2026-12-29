package com.pvpindex.factions.service;

import java.util.Set;
import java.util.Locale;
import java.util.HashSet;
import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.FactionAuditAction;
import com.pvpindex.factions.Relation;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.config.NotificationsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.model.RankModel;
import com.pvpindex.factions.engine.FactionMemberNotifier;
import com.pvpindex.factions.event.FactionCreateEvent;
import com.pvpindex.factions.event.FactionDisbandEvent;
import com.pvpindex.factions.event.FactionJoinEvent;
import com.pvpindex.factions.event.FactionLeaveEvent;
import com.pvpindex.factions.predefined.PredefinedConfigManager;
import com.pvpindex.factions.util.MsgUtil;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import com.pvpindex.factions.api.RoleChangeNotifierHolder;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * Core faction business logic - no TeamsAPI dependency.
 *
 * <p>This class is the single source of truth for faction mutations. It fires
 * only internal faction events (e.g. {@link FactionCreateEvent}). When TeamsAPI
 * is present the {@code api.FactionsTeamsService} adapter wraps this impl and
 * additionally fires the corresponding TeamsAPI events.
 */
public class FactionServiceImpl implements FactionService {

    private final Plugin plugin;
    private final Repositories repos;
    private final FactionsConfig config;
    private final NotificationsConfig notificationsConfig;
    private final Logger logger;
    private final ConcurrentHashMap<UUID, Boolean> flyStateByPlayer = new ConcurrentHashMap<>();
    private AuditService auditService = AuditService.NOOP;
    private ChestMergeGuard chestMergeGuard = ChestMergeGuard.NONE;

    public void setChestMergeGuard(final ChestMergeGuard guard) {
        this.chestMergeGuard = guard != null ? guard : ChestMergeGuard.NONE;
    }

    @Override
    public boolean hasOpenTeamChest(final String factionId) {
        return chestMergeGuard.isInUse(factionId);
    }

    public void setAuditService(final AuditService service) {
        this.auditService = service != null ? service : AuditService.NOOP;
    }

    public FactionServiceImpl(
            final Plugin plugin,
            final Repositories repos,
            final FactionsConfig config,
            final Logger logger) {
        this(plugin, repos, config, null, logger);
    }

    public FactionServiceImpl(
            final Plugin plugin,
            final Repositories repos,
            final FactionsConfig config,
            final NotificationsConfig notificationsConfig,
            final Logger logger) {
        this.plugin = plugin;
        this.repos = repos;
        this.config = config;
        this.notificationsConfig = notificationsConfig;
        this.logger = logger;
    }

    public Plugin getPlugin() {
        return plugin;
    }

    private void deleteRaidState(final String factionId) {
        try {
            repos.raidStates().delete(factionId);
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Failed to clean up raid state for " + factionId, e);
        }
    }

    public Repositories getRepos() {
        return repos;
    }

    public FactionsConfig getConfig() {
        return config;
    }

    public Logger getLogger() {
        return logger;
    }

    // -------------------------------------------------------------------------
    // FactionService implementation
    // -------------------------------------------------------------------------

    @Override
    public boolean isInFaction(final UUID playerUUID) {
        try {
            final Optional<PlayerModel> pm = repos.players().find(playerUUID.toString());
            return pm.isPresent() && pm.get().isInFaction();
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to check isInFaction for " + playerUUID, e);
            return false;
        }
    }

    @Override
    public Optional<FactionModel> getFactionByPlayer(final UUID playerUUID) {
        try {
            final Optional<PlayerModel> pm = repos.players().find(playerUUID.toString());
            if (pm.isEmpty() || !pm.get().isInFaction()) {
                return Optional.empty();
            }
            return repos.factions().find(pm.get().getFactionId());
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to get faction for player " + playerUUID, e);
            return Optional.empty();
        }
    }

    @Override
    public Optional<FactionModel> getFactionByName(final String name) {
        try {
            return repos.factions().findByName(name);
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to get faction by name '" + name + "'", e);
            return Optional.empty();
        }
    }

    @Override
    public Optional<FactionModel> getFactionById(final String id) {
        try {
            return repos.factions().find(id);
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to get faction by id " + id, e);
            return Optional.empty();
        }
    }

    @Override
    public Optional<FactionModel> createFaction(final String name, final UUID ownerUUID) {
        try {
            if (repos.factions().findByName(name).isPresent()) {
                return Optional.empty();  // name taken - caller shows "already taken" message
            }

            final String factionId = UUID.randomUUID().toString();
            final String ownerId = ownerUUID.toString();

            final String memberRankId = UUID.randomUUID().toString();
            final String officerRankId = UUID.randomUUID().toString();
            final String ownerRankId = UUID.randomUUID().toString();

            repos.factions().transaction(() -> {
                final FactionModel faction = new FactionModel(factionId);
                faction.setName(name);
                faction.setOwnerId(ownerId);
                faction.setCreatedAt(System.currentTimeMillis());
                faction.setPowerBoost(0.0);
                faction.setMoney(0.0);
                repos.factions().save(faction);

                final RankModel memberRank = new RankModel(memberRankId);
                memberRank.setFactionId(factionId);
                memberRank.setName(RankModel.RANK_MEMBER);
                memberRank.setPriority(RankModel.PRIORITY_MEMBER);
                memberRank.setPrefix(normalizeDefaultPrefix(config.getDefaultMemberRolePrefix()));
                repos.ranks().save(memberRank);

                final RankModel officerRank = new RankModel(officerRankId);
                officerRank.setFactionId(factionId);
                officerRank.setName(RankModel.RANK_OFFICER);
                officerRank.setPriority(RankModel.PRIORITY_OFFICER);
                officerRank.setPrefix(normalizeDefaultPrefix(config.getDefaultOfficerRolePrefix()));
                repos.ranks().save(officerRank);

                final RankModel ownerRank = new RankModel(ownerRankId);
                ownerRank.setFactionId(factionId);
                ownerRank.setName(RankModel.RANK_OWNER);
                ownerRank.setPriority(RankModel.PRIORITY_OWNER);
                ownerRank.setPrefix(normalizeDefaultPrefix(config.getDefaultOwnerRolePrefix()));
                repos.ranks().save(ownerRank);

                final PlayerModel owner = repos.players().findOrCreate(ownerId);
                owner.setFactionId(factionId);
                owner.setRankId(ownerRankId);
                owner.setJoinedAt(System.currentTimeMillis());
                if (config.isPowerResetOnFactionCreate()) {
                    owner.setPower(0.0);
                    owner.setPowerBoost(0.0);
                }
                owner.setLastActivity(System.currentTimeMillis());
                owner.setOverriding(false);
                owner.setTerritoryTitles(true);
                owner.setTitle(owner.getTitle() == null ? "" : owner.getTitle());
                owner.setAutoTerritoryMode(owner.getAutoTerritoryMode());
                repos.players().save(owner);
            });

            final FactionModel faction = repos.factions().find(factionId).orElseThrow();
            applyPredefinedSeedIfNeeded(faction);
            Bukkit.getPluginManager().callEvent(new FactionCreateEvent(faction, ownerUUID));
            return Optional.of(faction);
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to create faction '" + name + "'", e);
            throw new IllegalStateException("Database error while creating faction", e);
        }
    }

    @Override
    public boolean disbandFaction(final String factionId) {
        synchronized (FactionLocks.lock(factionId)) {
            return disbandFactionLocked(factionId);
        }
    }

    private boolean disbandFactionLocked(final String factionId) {
        try {
            final Optional<FactionModel> opt = repos.factions().find(factionId);
            if (opt.isEmpty()) {
                return false;
            }

            Bukkit.getPluginManager().callEvent(new FactionDisbandEvent(opt.get()));

            try {
                repos.factions().transaction(() -> {
                    repos.missions().deleteFaction(factionId);
                    repos.upgrades().delete(factionId);
                    repos.board().deleteByFactionId(factionId);
                    repos.warps().deleteByFactionId(factionId);
                    repos.teamChests().deleteByFactionId(factionId);
                    repos.invitations().deleteByFactionId(factionId);
                    repos.ranks().deleteByFactionId(factionId);
                    repos.players().clearFactionMembers(factionId);
                    clearIncomingRelations(factionId);
                    repos.factions().delete(factionId);
                });
            } finally {
                resyncClaimIndex();
            }
            config.upgrades().remove(factionId);
            deleteRaidState(factionId);

            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to disband faction " + factionId, e);
            return false;
        }

    }

    @Override
    public boolean removeMember(final String factionId, final UUID playerUUID) {
        try {
            if (RaidRules.rosterLocked(repos, config, factionId)) {
                return false;
            }
            final Optional<FactionModel> faction = repos.factions().find(factionId);
            if (faction.isEmpty()) {
                return false;
            }
            final String playerId = playerUUID.toString();
            final Optional<PlayerModel> pm = repos.players().find(playerId);
            if (pm.isEmpty() || !factionId.equals(pm.get().getFactionId())) {
                return false;
            }

            pm.get().setFactionId(null);
            pm.get().setRankId(null);
            repos.players().save(pm.get());

            Bukkit.getPluginManager().callEvent(new FactionLeaveEvent(faction.get(), playerUUID));
            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to remove member " + playerUUID + " from " + factionId, e);
            return false;
        }
    }

    @Override
    public Collection<FactionModel> getAllFactions() {
        try {
            return new ArrayList<>(repos.factions().findAll());
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to list all factions", e);
            return List.of();
        }
    }

    @Override
    public Optional<RankModel> getRankByPlayer(final UUID playerUUID) {
        try {
            final Optional<PlayerModel> pm = repos.players().find(playerUUID.toString());
            if (pm.isEmpty() || pm.get().getRankId() == null) {
                return Optional.empty();
            }
            return repos.ranks().find(pm.get().getRankId());
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to get rank for player " + playerUUID, e);
            return Optional.empty();
        }
    }

    @Override
    public boolean isOwner(final UUID playerUUID) {
        return getRankByPlayer(playerUUID).map(RankModel::isOwner).orElse(false);
    }

    @Override
    public boolean isOfficerOrAbove(final UUID playerUUID) {
        return getRankByPlayer(playerUUID).map(RankModel::isOfficerOrAbove).orElse(false);
    }

    @Override
    public boolean kickMember(final UUID actorUUID, final UUID targetUUID) {
        try {
            final Optional<PlayerModel> actorPm = repos.players().find(actorUUID.toString());
            final Optional<PlayerModel> targetPm = repos.players().find(targetUUID.toString());
            if (actorPm.isEmpty() || targetPm.isEmpty()) {
                return false;
            }
            final String actorFaction = actorPm.get().getFactionId();
            final String targetFaction = targetPm.get().getFactionId();
            if (actorFaction == null || !actorFaction.equals(targetFaction)) {
                return false;
            }
            if (RaidRules.rosterLocked(repos, config, actorFaction)) {
                return false;
            }

            final Optional<RankModel> actorRank = getRankByPlayer(actorUUID);
            final Optional<RankModel> targetRank = getRankByPlayer(targetUUID);
            if (actorRank.isEmpty() || targetRank.isEmpty()) {
                return false;
            }
            if (!RankAuthority.canManage(actorRank.get(), targetRank.get())) {
                return false;
            }
            targetPm.get().setFactionId(null);
            targetPm.get().setRankId(null);
            repos.players().save(targetPm.get());
            auditService.record(actorFaction, actorUUID, FactionAuditAction.MEMBER_KICK, resolveName(targetUUID));
            // Region access, voice chat and caches all hang off this event.
            final Optional<FactionModel> faction = repos.factions().find(actorFaction);
            if (faction.isPresent()) {
                Bukkit.getPluginManager().callEvent(new FactionLeaveEvent(faction.get(), targetUUID));
            }
            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to kick " + targetUUID + " by " + actorUUID, e);
            return false;
        }
    }

    @Override
    public boolean setFactionHome(final UUID actorUUID, final Location location) {
        final Optional<FactionModel> factionOpt = getFactionByPlayer(actorUUID);
        if (factionOpt.isEmpty()) {
            return false;
        }
        final FactionModel faction = factionOpt.get();
        faction.setHomeWorld(location.getWorld().getName());
        faction.setHomeX(location.getX());
        faction.setHomeY(location.getY());
        faction.setHomeZ(location.getZ());
        faction.setHomeYaw(location.getYaw());
        faction.setHomePitch(location.getPitch());
        try {
            repos.factions().save(faction);
            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to set faction home for " + actorUUID, e);
            return false;
        }
    }

    @Override
    public Optional<Location> getFactionHome(final UUID actorUUID) {
        final Optional<FactionModel> factionOpt = getFactionByPlayer(actorUUID);
        if (factionOpt.isEmpty() || !factionOpt.get().hasHome()) {
            return Optional.empty();
        }
        final FactionModel faction = factionOpt.get();
        final World world = Bukkit.getWorld(faction.getHomeWorld());
        if (world == null) {
            return Optional.empty();
        }
        return Optional.of(new Location(
            world,
            faction.getHomeX(),
            faction.getHomeY(),
            faction.getHomeZ(),
            faction.getHomeYaw(),
            faction.getHomePitch()));
    }

    @Override
    public Optional<Relation> setRelation(
            final UUID actorUUID, final String targetFactionName, final Relation relation) {
        try {
            final Optional<FactionModel> sourceOpt = getFactionByPlayer(actorUUID);
            final Optional<FactionModel> targetOpt = repos.factions().findByName(targetFactionName);
            if (sourceOpt.isEmpty() || targetOpt.isEmpty()) {
                return Optional.empty();
            }
            final FactionModel source = sourceOpt.get();
            final FactionModel target = targetOpt.get();
            if (source.getId().equals(target.getId())) {
                return Optional.empty();
            }
            final Map<String, Relation> sourceMap = parseRelations(source.getRelationsJson());
            final Map<String, Relation> targetMap = parseRelations(target.getRelationsJson());
            final Relation previous = sourceMap.get(target.getId());

            if (!withinRelationLimit(sourceMap, previous, relation)) {
                return Optional.empty();
            }

            sourceMap.put(target.getId(), relation);
            source.setRelationsJson(serializeRelations(sourceMap));
            repos.factions().save(source);
            auditService.record(source.getId(), actorUUID, FactionAuditAction.RELATION_CHANGE,
                relation.name() + " with " + target.getName());

            // Enemies and neutral relations are always mirrored for consistency.
            if (relation == Relation.ENEMY || relation == Relation.NEUTRAL) {
                targetMap.put(source.getId(), relation);
                target.setRelationsJson(serializeRelations(targetMap));
                repos.factions().save(target);
                return Optional.of(relation);
            }

            // Friendly relations are promoted to active when both factions agree.
            if (targetMap.get(source.getId()) == relation) {
                target.setRelationsJson(serializeRelations(targetMap));
                repos.factions().save(target);
            }
            return Optional.of(relation);
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to set relation for " + actorUUID, e);
            return Optional.empty();
        }
    }

    @Override
    public boolean setFactionFlyEnabled(final UUID playerUUID, final boolean enabled) {
        flyStateByPlayer.put(playerUUID, enabled);
        return true;
    }

    @Override
    public boolean isFactionFlyEnabled(final UUID playerUUID) {
        return flyStateByPlayer.getOrDefault(playerUUID, false);
    }

    @Override
    public boolean renameFaction(final UUID actorUUID, final String newName) {
        try {
            final Optional<FactionModel> factionOpt = getFactionByPlayer(actorUUID);
            if (factionOpt.isEmpty()) {
                return false;
            }
            final Optional<FactionModel> byName = repos.factions().findByName(newName);
            if (byName.isPresent() && !byName.get().getId().equals(factionOpt.get().getId())) {
                return false;
            }
            final FactionModel faction = factionOpt.get();
            faction.setName(newName);
            repos.factions().save(faction);
            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to rename faction for actor " + actorUUID, e);
            return false;
        }
    }

    @Override
    public boolean setFactionDescription(final UUID actorUUID, final String description) {
        try {
            final Optional<FactionModel> factionOpt = getFactionByPlayer(actorUUID);
            if (factionOpt.isEmpty()) {
                return false;
            }
            final FactionModel faction = factionOpt.get();
            faction.setDescription(description);
            repos.factions().save(faction);
            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to set faction description for actor " + actorUUID, e);
            return false;
        }
    }

    @Override
    public boolean setFactionMotd(final UUID actorUUID, final String motd) {
        try {
            final Optional<FactionModel> factionOpt = getFactionByPlayer(actorUUID);
            if (factionOpt.isEmpty()) {
                return false;
            }
            final FactionModel faction = factionOpt.get();
            faction.setMotd(motd == null ? "" : motd);
            repos.factions().save(faction);
            auditService.record(faction.getId(), actorUUID, FactionAuditAction.MOTD_SET, "");
            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to set faction MOTD for actor " + actorUUID, e);
            return false;
        }
    }

    @Override
    public boolean isFactionFull(final String factionId) {
        final int maxMembers = config.upgrades().members(factionId, config.getMaxMembers());
        if (maxMembers <= 0) {
            return false;
        }
        try {
            return repos.players().countByFactionId(factionId) >= maxMembers;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to check member count for faction " + factionId, e);
            return false;
        }
    }

    @Override
    public boolean unsetFactionHome(final UUID actorUUID) {
        try {
            final Optional<FactionModel> factionOpt = getFactionByPlayer(actorUUID);
            if (factionOpt.isEmpty()) {
                return false;
            }
            final FactionModel faction = factionOpt.get();
            faction.setHomeWorld(null);
            faction.setHomeX(0.0);
            faction.setHomeY(64.0);
            faction.setHomeZ(0.0);
            faction.setHomeYaw(0.0f);
            faction.setHomePitch(0.0f);
            repos.factions().save(faction);
            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to unset faction home for actor " + actorUUID, e);
            return false;
        }
    }

    @Override
    public boolean transferOwnership(final UUID ownerUUID, final UUID newOwnerUUID) {
        try {
            final Optional<PlayerModel> ownerPm = repos.players().find(ownerUUID.toString());
            final Optional<PlayerModel> targetPm = repos.players().find(newOwnerUUID.toString());
            if (ownerPm.isEmpty() || targetPm.isEmpty()) {
                return false;
            }
            final String factionId = ownerPm.get().getFactionId();
            if (factionId == null || !factionId.equals(targetPm.get().getFactionId())) {
                return false;
            }
            final Optional<RankModel> ownerRank = getRankByPlayer(ownerUUID);
            if (ownerRank.isEmpty() || !ownerRank.get().isOwner()) {
                return false;
            }
            final Optional<RankModel> newOwnerRank = repos.ranks().findOwnerRank(factionId);
            final Optional<RankModel> officerRank = RankAuthority.findByName(
                repos.ranks().findByFactionId(factionId), RankModel.RANK_OFFICER);
            if (newOwnerRank.isEmpty() || officerRank.isEmpty()) {
                return false;
            }
            repos.factions().transaction(() -> {
                ownerPm.get().setRankId(officerRank.get().getId());
                targetPm.get().setRankId(newOwnerRank.get().getId());
                repos.players().save(ownerPm.get());
                repos.players().save(targetPm.get());
                final Optional<FactionModel> faction = repos.factions().find(factionId);
                if (faction.isPresent()) {
                    faction.get().setOwnerId(newOwnerUUID.toString());
                    repos.factions().save(faction.get());
                }
            });
            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to transfer ownership from " + ownerUUID + " to " + newOwnerUUID, e);
            return false;
        }
    }

    @Override
    public boolean promoteMember(final UUID actorUUID, final UUID targetUUID) {
        return changeMemberRank(actorUUID, targetUUID, true);
    }

    @Override
    public boolean demoteMember(final UUID actorUUID, final UUID targetUUID) {
        return changeMemberRank(actorUUID, targetUUID, false);
    }

    @Override
    public List<RankModel> listRoles(final UUID actorUUID) {
        try {
            final Optional<PlayerModel> actorPm = repos.players().find(actorUUID.toString());
            if (actorPm.isEmpty() || actorPm.get().getFactionId() == null) {
                return List.of();
            }
            return repos.ranks().findByFactionId(actorPm.get().getFactionId());
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to list roles for " + actorUUID, e);
            return List.of();
        }
    }

    @Override
    public boolean isCustomRolesEnabled() {
        return config.isCustomRolesEnabled();
    }

    @Override
    public boolean isRoleFactionOverridesEnabled() {
        return config.isRoleFactionOverridesEnabled();
    }

    @Override
    public boolean isRolePrefixesEnabled() {
        return config.isRolePrefixesEnabled();
    }

    @Override
    public CreateRoleResult createRole(final UUID actorUUID, final String name, final int priority, final String prefix) {
        try {
            if (!config.isCustomRolesEnabled() || !config.isRoleFactionOverridesEnabled()) {
                return CreateRoleResult.FEATURE_DISABLED;
            }
            final Optional<PlayerModel> actorPm = repos.players().find(actorUUID.toString());
            final Optional<RankModel> actorRank = getRankByPlayer(actorUUID);
            if (actorPm.isEmpty() || actorPm.get().getFactionId() == null || actorRank.isEmpty()) {
                return CreateRoleResult.NOT_IN_FACTION;
            }
            final String factionId = actorPm.get().getFactionId();
            final String safeName = name == null ? "" : name.trim();
            if (safeName.isBlank()) {
                return CreateRoleResult.INVALID_NAME;
            }
            final List<RankModel> ranks = repos.ranks().findByFactionId(factionId);
            if (RankAuthority.findByName(ranks, safeName).isPresent()) {
                return CreateRoleResult.NAME_TAKEN;
            }
            if (!isValidCustomRolePriority(priority)) {
                return CreateRoleResult.PRIORITY_OUT_OF_RANGE;
            }
            if (!withinCustomRoleCountLimit(ranks)) {
                return CreateRoleResult.ROLE_LIMIT_REACHED;
            }
            if (actorRank.get().getPriority() <= priority) {
                return CreateRoleResult.ACTOR_RANK_INSUFFICIENT;
            }
            final RankModel model = new RankModel(UUID.randomUUID().toString());
            model.setFactionId(factionId);
            model.setName(safeName);
            model.setPriority(priority);
            model.setPrefix(normalizeRolePrefix(prefix));
            repos.ranks().save(model);
            auditService.record(factionId, actorUUID, FactionAuditAction.ROLE_CREATE, model.getName());
            RoleChangeNotifierHolder.getNotifier().roleCreated(model);
            return CreateRoleResult.SUCCESS;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to create role " + name, e);
            return CreateRoleResult.STORAGE_ERROR;
        }
    }

    @Override
    public boolean renameRole(final UUID actorUUID, final String roleName, final String newName) {
        try {
            if (!config.isCustomRolesEnabled()) {
                return false;
            }
            if (!config.isRoleFactionOverridesEnabled()) {
                return false;
            }
            final Optional<PlayerModel> actorPm = repos.players().find(actorUUID.toString());
            final Optional<RankModel> actorRank = getRankByPlayer(actorUUID);
            if (actorPm.isEmpty() || actorPm.get().getFactionId() == null || actorRank.isEmpty()) {
                return false;
            }
            final String safeNewName = newName == null ? "" : newName.trim();
            if (safeNewName.isBlank()) {
                return false;
            }
            final String factionId = actorPm.get().getFactionId();
            final List<RankModel> ranks = repos.ranks().findByFactionId(factionId);
            final Optional<RankModel> targetOpt = RankAuthority.findByName(ranks, roleName);
            if (targetOpt.isEmpty()) {
                return false;
            }
            if (RankAuthority.isProtectedBuiltin(targetOpt.get().getName())) {
                return false;
            }
            if (!RankAuthority.canManage(actorRank.get(), targetOpt.get())) {
                return false;
            }
            final Optional<RankModel> existing = RankAuthority.findByName(ranks, safeNewName);
            if (existing.isPresent() && !existing.get().getId().equals(targetOpt.get().getId())) {
                return false;
            }
            final String oldName = targetOpt.get().getName();
            targetOpt.get().setName(safeNewName);
            repos.ranks().save(targetOpt.get());
            auditService.record(factionId, actorUUID, FactionAuditAction.ROLE_RENAME,
                roleName + " -> " + targetOpt.get().getName());
            RoleChangeNotifierHolder.getNotifier().roleRenamed(targetOpt.get(), oldName);
            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to rename role " + roleName, e);
            return false;
        }
    }

    @Override
    public boolean setRolePriority(final UUID actorUUID, final String roleName, final int priority) {
        try {
            if (!config.isCustomRolesEnabled()) {
                return false;
            }
            if (!config.isRoleFactionOverridesEnabled()) {
                return false;
            }
            final Optional<PlayerModel> actorPm = repos.players().find(actorUUID.toString());
            final Optional<RankModel> actorRank = getRankByPlayer(actorUUID);
            if (actorPm.isEmpty() || actorPm.get().getFactionId() == null || actorRank.isEmpty()) {
                return false;
            }
            if (!isValidCustomRolePriority(priority)) {
                return false;
            }
            final String factionId = actorPm.get().getFactionId();
            final List<RankModel> ranks = repos.ranks().findByFactionId(factionId);
            final Optional<RankModel> targetOpt = RankAuthority.findByName(ranks, roleName);
            if (targetOpt.isEmpty()) {
                return false;
            }
            if (RankAuthority.isProtectedBuiltin(targetOpt.get().getName())) {
                return false;
            }
            if (!RankAuthority.canManage(actorRank.get(), targetOpt.get())) {
                return false;
            }
            if (actorRank.get().getPriority() <= priority) {
                return false;
            }
            targetOpt.get().setPriority(priority);
            repos.ranks().save(targetOpt.get());
            auditService.record(factionId, actorUUID, FactionAuditAction.ROLE_PRIORITY_SET,
                targetOpt.get().getName() + " -> " + priority);
            RoleChangeNotifierHolder.getNotifier().roleUpdated(targetOpt.get());
            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to set role priority for " + roleName, e);
            return false;
        }
    }

    @Override
    public boolean setRolePrefix(final UUID actorUUID, final String roleName, final String prefix) {
        try {
            if (!config.isRolePrefixesEnabled()) {
                return false;
            }
            if (!config.isRoleFactionOverridesEnabled()) {
                return false;
            }
            final Optional<PlayerModel> actorPm = repos.players().find(actorUUID.toString());
            final Optional<RankModel> actorRank = getRankByPlayer(actorUUID);
            if (actorPm.isEmpty() || actorPm.get().getFactionId() == null || actorRank.isEmpty()) {
                return false;
            }
            final String factionId = actorPm.get().getFactionId();
            final List<RankModel> ranks = repos.ranks().findByFactionId(factionId);
            final Optional<RankModel> targetOpt = RankAuthority.findByName(ranks, roleName);
            if (targetOpt.isEmpty()) {
                return false;
            }
            if (!RankAuthority.canManage(actorRank.get(), targetOpt.get())) {
                return false;
            }
            final String normalizedPrefix = normalizeRolePrefix(prefix);
            if (prefix != null && !prefix.isBlank() && normalizedPrefix == null) {
                return false;
            }
            targetOpt.get().setPrefix(normalizedPrefix);
            repos.ranks().save(targetOpt.get());
            auditService.record(factionId, actorUUID, FactionAuditAction.ROLE_PREFIX_SET, targetOpt.get().getName());
            RoleChangeNotifierHolder.getNotifier().roleUpdated(targetOpt.get());
            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to set role prefix for " + roleName, e);
            return false;
        }
    }

    @Override
    public boolean deleteRole(final UUID actorUUID, final String roleName) {
        try {
            if (!config.isCustomRolesEnabled()) {
                return false;
            }
            if (!config.isRoleFactionOverridesEnabled()) {
                return false;
            }
            final Optional<PlayerModel> actorPm = repos.players().find(actorUUID.toString());
            final Optional<RankModel> actorRank = getRankByPlayer(actorUUID);
            if (actorPm.isEmpty() || actorPm.get().getFactionId() == null || actorRank.isEmpty()) {
                return false;
            }
            final String factionId = actorPm.get().getFactionId();
            final List<RankModel> ranks = repos.ranks().findByFactionId(factionId);
            final Optional<RankModel> targetOpt = RankAuthority.findByName(ranks, roleName);
            if (targetOpt.isEmpty()) {
                return false;
            }
            if (RankAuthority.isProtectedBuiltin(targetOpt.get().getName())) {
                return false;
            }
            if (!RankAuthority.canManage(actorRank.get(), targetOpt.get())) {
                return false;
            }
            final boolean inUse = repos.players().findByFactionId(factionId).stream()
                .anyMatch(p -> targetOpt.get().getId().equals(p.getRankId()));
            if (inUse) {
                return false;
            }
            final RankModel toDelete = targetOpt.get();
            repos.ranks().delete(toDelete.getId());
            auditService.record(factionId, actorUUID, FactionAuditAction.ROLE_DELETE, toDelete.getName());
            RoleChangeNotifierHolder.getNotifier().roleDeleted(toDelete);
            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to delete role " + roleName, e);
            return false;
        }
    }

    @Override
    public boolean assignRole(final UUID actorUUID, final UUID targetUUID, final String roleName) {
        try {
            if (!config.isRoleFactionOverridesEnabled()) {
                return false;
            }
            final Optional<PlayerModel> actorPm = repos.players().find(actorUUID.toString());
            final Optional<PlayerModel> targetPm = repos.players().find(targetUUID.toString());
            final Optional<RankModel> actorRank = getRankByPlayer(actorUUID);
            if (actorPm.isEmpty() || targetPm.isEmpty() || actorRank.isEmpty()) {
                return false;
            }
            final String factionId = actorPm.get().getFactionId();
            if (factionId == null || !factionId.equals(targetPm.get().getFactionId())) {
                return false;
            }
            final List<RankModel> ranks = repos.ranks().findByFactionId(factionId);
            final Optional<RankModel> roleOpt = RankAuthority.findByName(ranks, roleName);
            if (roleOpt.isEmpty()) {
                return false;
            }
            final Optional<RankModel> targetCurrent = getRankByPlayer(targetUUID);
            if (targetCurrent.isPresent() && !RankAuthority.canManage(actorRank.get(), targetCurrent.get())) {
                return false;
            }
            if (!RankAuthority.canManage(actorRank.get(), roleOpt.get())) {
                return false;
            }
            targetPm.get().setRankId(roleOpt.get().getId());
            repos.players().save(targetPm.get());
            auditService.record(factionId, actorUUID, FactionAuditAction.ROLE_ASSIGN,
                resolveName(targetUUID) + " -> " + roleOpt.get().getName());
            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to assign role " + roleName + " to " + targetUUID, e);
            return false;
        }
    }


    @Override
    public boolean mergeFaction(final String senderFactionId, final String targetFactionId, final UUID actorUUID) {
        final var locks = FactionLocks.pair(senderFactionId, targetFactionId);
        synchronized (locks.first()) {
            synchronized (locks.second()) {
                return chestMergeGuard.runIfIdle(senderFactionId,
                    () -> mergeFactionLocked(senderFactionId, targetFactionId, actorUUID));
            }
        }
    }

    private boolean mergeFactionLocked(final String senderFactionId, final String targetFactionId, final UUID actorUUID) {
        try {
            if (RaidRules.rosterLocked(repos, config, senderFactionId)
                    || RaidRules.rosterLocked(repos, config, targetFactionId)) {
                return false;
            }
            final Optional<FactionModel> senderOpt = repos.factions().find(senderFactionId);
            final Optional<FactionModel> targetOpt = repos.factions().find(targetFactionId);
            if (senderOpt.isEmpty() || targetOpt.isEmpty()) {
                return false;
            }
            final Optional<RankModel> defaultRankOpt = repos.ranks().findDefaultRank(targetFactionId);
            if (defaultRankOpt.isEmpty()) {
                return false;
            }

            final FactionModel senderFaction = senderOpt.get();
            final FactionModel targetFaction = targetOpt.get();
            final RankModel defaultRank = defaultRankOpt.get();

            // Collect members before the transaction so we can fire events outside it
            final List<UUID> migratedPlayers = repos.players().findByFactionId(senderFactionId)
                .stream()
                .map(pm -> UUID.fromString(pm.getId()))
                .toList();

            final var sourceUpgrades = repos.upgrades().find(senderFactionId).orElse(null);
            final var existingTargetUpgrades = repos.upgrades().find(targetFactionId).orElse(null);
            final int memberLevel = Math.max(
                sourceUpgrades == null ? 0 : sourceUpgrades.getUpgradeLevel(UpgradeType.MEMBERS),
                existingTargetUpgrades == null ? 0 : existingTargetUpgrades.getUpgradeLevel(UpgradeType.MEMBERS));
            final int memberLimit = config.upgrades().membersAtLevel(config.getMaxMembers(), memberLevel);
            if (memberLimit > 0 && (long) repos.players().countByFactionId(senderFactionId)
                    + repos.players().countByFactionId(targetFactionId) > memberLimit) {
                return false;
            }
            try {
                repos.factions().transaction(() -> {
                    if (sourceUpgrades != null) {
                        if (config.isDtrMode()) {
                            final var raid = repos.raidStates().state(targetFactionId).orElse(null);
                            if (raid != null) {
                                final long now = System.currentTimeMillis();
                                raid.setDtr(RaidRules.dtr(raid, config, now, targetFactionId));
                                raid.setDtrUpdated(now);
                                repos.raidStates().save(raid);
                            }
                        }
                        final var targetUpgrades = existingTargetUpgrades == null
                            ? new com.pvpindex.factions.data.model.FactionUpgradeModel(targetFactionId)
                            : existingTargetUpgrades;
                        for (final var type : UpgradeType.values()) {
                            targetUpgrades.setUpgradeLevel(type, Math.max(targetUpgrades.getUpgradeLevel(type),
                                sourceUpgrades.getUpgradeLevel(type)));
                        }
                        repos.upgrades().save(targetUpgrades);
                        repos.upgrades().delete(senderFactionId);
                    }
                    // Transfer bank balance
                    targetFaction.setMoney(targetFaction.getMoney() + senderFaction.getMoney());
                    repos.factions().save(targetFaction);

                    // Transfer claims
                    for (final var entry : repos.board().findByFactionId(senderFactionId)) {
                        entry.setFactionId(targetFactionId);
                        repos.board().save(entry);
                    }

                    // Transfer warps
                    for (final var warp : repos.warps().findByFactionId(senderFactionId)) {
                        warp.setFactionId(targetFactionId);
                        repos.warps().save(warp);
                    }

                    transferTeamChests(senderFactionId, targetFactionId);

                    // Migrate members to target faction at default rank
                    for (final var pm : repos.players().findByFactionId(senderFactionId)) {
                        pm.setFactionId(targetFactionId);
                        pm.setRankId(defaultRank.getId());
                        pm.setJoinedAt(System.currentTimeMillis());
                        repos.players().save(pm);
                    }

                    // Clean up sender faction (no disbandFaction() - assets already transferred)
                    repos.invitations().deleteByFactionId(senderFactionId);
                    repos.mergeRequests().deleteBySenderFactionId(senderFactionId);
                    repos.mergeRequests().deleteByTargetFactionId(senderFactionId);
                    repos.ranks().deleteByFactionId(senderFactionId);
                    clearIncomingRelations(senderFactionId);
                    repos.missions().deleteFaction(senderFactionId);
                    repos.factions().delete(senderFactionId);
                });
            } finally {
                resyncClaimIndex();
            }
            config.upgrades().remove(senderFactionId);
            final var mergedUpgrades = repos.upgrades().find(targetFactionId).orElse(null);
            if (mergedUpgrades != null) {
                config.upgrades().update(mergedUpgrades);
            }
            deleteRaidState(senderFactionId);

            // Fire join events for migrated players outside the transaction
            for (final UUID playerUUID : migratedPlayers) {
                Bukkit.getPluginManager().callEvent(new FactionJoinEvent(targetFaction, playerUUID));
            }

            auditService.record(targetFactionId, actorUUID, FactionAuditAction.MERGE_ACCEPT, senderFaction.getName());
            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to merge faction " + senderFactionId + " into " + targetFactionId, e);
            return false;
        }

    }

    /**
     * Hand the source faction's chests to the target, renaming on a name clash. The target may
     * end up over {@code max-team-chests}: it keeps them all, but cannot create more.
     */
    private void transferTeamChests(final String senderFactionId, final String targetFactionId)
            throws StorageException {
        final Set<String> taken = new HashSet<>();
        for (final var chest : repos.teamChests().findByFactionId(targetFactionId)) {
            taken.add(chest.getName().toLowerCase(Locale.ROOT));
        }
        for (final var chest : repos.teamChests().findByFactionId(senderFactionId)) {
            final String original = chest.getName().toLowerCase(Locale.ROOT);
            String name = original;
            for (int i = 2; !taken.add(name); i++) {
                // The name column holds 64 characters.
                name = original.substring(0, Math.min(original.length(), 56)) + "-" + i;
            }
            chest.setName(name);
            chest.setFactionId(targetFactionId);
            repos.teamChests().save(chest);
        }
    }

    // -------------------------------------------------------------------------
    // Package-level helper used by adapters
    // -------------------------------------------------------------------------

    /**
     * Add {@code playerUUID} to {@code factionId} using the faction's default
     * member rank. Fires {@link FactionJoinEvent}.
     *
     * <p>This method is also used by {@link InviteServiceImpl} after accepting
     * an invite.
     *
     * @return {@code true} if the player was added successfully.
     */
    public boolean joinFaction(final String factionId, final UUID playerUUID) {
        synchronized (FactionLocks.lock(factionId)) {
            return joinFactionLocked(factionId, playerUUID);
        }
    }

    private boolean joinFactionLocked(final String factionId, final UUID playerUUID) {
        try {
            if (RaidRules.rosterLocked(repos, config, factionId)) {
                return false;
            }
            final Optional<FactionModel> faction = repos.factions().find(factionId);
            if (faction.isEmpty()) {
                return false;
            }
            final Optional<RankModel> defaultRank = repos.ranks().findDefaultRank(factionId);
            if (defaultRank.isEmpty()) {
                return false;
            }
            // Enforce member cap (0 = unlimited)
            final int maxMembers = config.upgrades().members(factionId, config.getMaxMembers());
            if (maxMembers > 0
                    && repos.players().countByFactionId(factionId) >= maxMembers) {
                return false;
            }
            final String playerId = playerUUID.toString();

            repos.factions().transaction(() -> {
                final PlayerModel pm = repos.players().findOrCreate(playerId);
                pm.setFactionId(factionId);
                pm.setRankId(defaultRank.get().getId());
                pm.setJoinedAt(System.currentTimeMillis());
                pm.setLastActivity(System.currentTimeMillis());
                repos.players().save(pm);
                repos.invitations().deleteByInviteeId(playerId);
            });

            notifyFactionMembersOnJoin(factionId, playerUUID);
            Bukkit.getPluginManager().callEvent(new FactionJoinEvent(faction.get(), playerUUID));
            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to add member " + playerUUID + " to " + factionId, e);
            return false;
        }
    }

    private void notifyFactionMembersOnJoin(final String factionId, final UUID joinedPlayerUuid) {
        if (notificationsConfig != null && !notificationsConfig.isMemberNotifyPlayerJoined()) {
            return;
        }
        final OfflinePlayer joined = Bukkit.getOfflinePlayer(joinedPlayerUuid);
        final String joinedName = joined.getName() == null ? joinedPlayerUuid.toString() : joined.getName();
        final String message = MsgUtil.replace(
            MsgUtil.message("member.player-joined", "<green>{player} joined your faction."),
            "player", joinedName);
        FactionMemberNotifier.notifyMembers(
            null,
            repos,
            logger,
            factionId,
            member -> !member.getId().equals(joinedPlayerUuid.toString()),
            message);
    }

    private void applyPredefinedSeedIfNeeded(final FactionModel faction) {
        final PredefinedConfigManager manager = PredefinedConfigManager.getInstance();
        if (manager == null || !manager.isEnabled()) {
            return;
        }
        final Optional<PredefinedConfigManager.PredefinedFactionPreset> presetOpt = manager.getPreset(faction.getName());
        if (presetOpt.isEmpty()) {
            return;
        }
        final PredefinedConfigManager.PredefinedFactionPreset preset = presetOpt.get();
        if (preset.created()) {
            return;
        }
        try {
            try {
                repos.factions().transaction(() -> {
                    if (preset.home() != null) {
                        faction.setHomeWorld(preset.home().world());
                        faction.setHomeX(preset.home().x());
                        faction.setHomeY(preset.home().y());
                        faction.setHomeZ(preset.home().z());
                        faction.setHomeYaw(preset.home().yaw());
                        faction.setHomePitch(preset.home().pitch());
                        repos.factions().save(faction);
                    }
                    for (final PredefinedConfigManager.ClaimPreset claim : preset.claims()) {
                        if (repos.board().findByChunk(claim.world(), claim.x(), claim.z()).isEmpty()) {
                            repos.board().claimChunk(claim.world(), claim.x(), claim.z(), faction.getId());
                        }
                    }
                });
            } finally {
                resyncClaimIndex();
            }
            manager.setCreated(preset.name(), true);
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Failed to apply predefined seed for faction " + faction.getName(), e);
        }
    }

    /**
     * Rebuild the in-memory claim index from the database after a multi-step transaction that
     * touched the board. If the transaction rolled back, this discards the index entries that
     * were written through before the rollback, so the index cannot drift from the database.
     */
    private void resyncClaimIndex() {
        try {
            repos.board().loadIndex();
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to resync claim index after transaction", e);
        }
    }

    private Map<String, Relation> parseRelations(final String json) {
        final Map<String, Relation> out = new HashMap<>();
        if (json == null || json.isBlank() || "{}".equals(json.trim())) {
            return out;
        }
        final String trimmed = json.trim();
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            return out;
        }
        final String body = trimmed.substring(1, trimmed.length() - 1).trim();
        if (body.isEmpty()) {
            return out;
        }
        final String[] entries = body.split(",");
        for (final String rawEntry : entries) {
            final String[] kv = rawEntry.split(":", 2);
            if (kv.length != 2) {
                continue;
            }
            final String key = stripQuotes(kv[0].trim());
            final String value = stripQuotes(kv[1].trim());
            try {
                out.put(key, Relation.valueOf(value));
            } catch (IllegalArgumentException ignored) {
                // Ignore invalid serialized relation values.
            }
        }
        return out;
    }

    private String serializeRelations(final Map<String, Relation> map) {
        final StringBuilder out = new StringBuilder("{");
        boolean first = true;
        for (final Map.Entry<String, Relation> entry : map.entrySet()) {
            if (!first) {
                out.append(',');
            }
            first = false;
            out.append('"').append(entry.getKey()).append('"')
                .append(':')
                .append('"').append(entry.getValue().name()).append('"');
        }
        out.append('}');
        return out.toString();
    }

    private String stripQuotes(final String value) {
        String out = value;
        if (out.startsWith("\"")) {
            out = out.substring(1);
        }
        if (out.endsWith("\"")) {
            out = out.substring(0, out.length() - 1);
        }
        return out;
    }

    private boolean withinRelationLimit(
            final Map<String, Relation> current,
            final Relation previous,
            final Relation next) {
        if (next != Relation.ALLY && next != Relation.TRUCE) {
            return true;
        }
        if (previous == next) {
            return true;
        }
        final int count = countRelations(current, next);
        final int max = next == Relation.ALLY ? config.getMaxAllies() : config.getMaxTruces();
        return count < Math.max(0, max);
    }

    private int countRelations(final Map<String, Relation> relations, final Relation relation) {
        int count = 0;
        for (final Relation value : relations.values()) {
            if (value == relation) {
                count++;
            }
        }
        return count;
    }

    /**
     * Removes all references to {@code disbandedFactionId} from the
     * {@code relations_json} of every other faction. Called inside the
     * disband transaction to prevent stale foreign-key entries.
     *
     * @param disbandedFactionId the faction being disbanded
     * @throws StorageException if a database error occurs
     */
    private void clearIncomingRelations(final String disbandedFactionId) throws StorageException {
        for (final FactionModel other : repos.factions().findAll()) {
            if (other.getId().equals(disbandedFactionId)) {
                continue;
            }
            final Map<String, Relation> map = parseRelations(other.getRelationsJson());
            if (map.remove(disbandedFactionId) != null) {
                other.setRelationsJson(serializeRelations(map));
                repos.factions().save(other);
            }
        }
    }

    private boolean changeMemberRank(final UUID actorUUID, final UUID targetUUID, final boolean promote) {
        try {
            final Optional<PlayerModel> actorPm = repos.players().find(actorUUID.toString());
            final Optional<PlayerModel> targetPm = repos.players().find(targetUUID.toString());
            if (actorPm.isEmpty() || targetPm.isEmpty()) {
                return false;
            }
            final String factionId = actorPm.get().getFactionId();
            if (factionId == null || !factionId.equals(targetPm.get().getFactionId())) {
                return false;
            }
            final Optional<RankModel> actorRankOpt = getRankByPlayer(actorUUID);
            final Optional<RankModel> targetRankOpt = getRankByPlayer(targetUUID);
            if (actorRankOpt.isEmpty() || targetRankOpt.isEmpty()) {
                return false;
            }
            final RankModel actorRank = actorRankOpt.get();
            final RankModel targetRank = targetRankOpt.get();
            if (!RankAuthority.canManage(actorRank, targetRank)) {
                return false;
            }
            final List<RankModel> ranks = repos.ranks().findByFactionId(factionId);
            final int idx = ranks.stream().map(RankModel::getId).toList().indexOf(targetRank.getId());
            if (idx < 0) {
                return false;
            }
            final int nextIdx = promote ? idx - 1 : idx + 1;
            if (nextIdx < 0 || nextIdx >= ranks.size()) {
                return false;
            }
            final RankModel newRank = ranks.get(nextIdx);
            if (promote && newRank.isOwner()) {
                return false;
            }
            if (!RankAuthority.canManage(actorRank, newRank)) {
                return false;
            }
            targetPm.get().setRankId(newRank.getId());
            repos.players().save(targetPm.get());
            auditService.record(factionId, actorUUID,
                promote ? FactionAuditAction.MEMBER_PROMOTE : FactionAuditAction.MEMBER_DEMOTE,
                resolveName(targetUUID));
            return true;
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to change rank for " + targetUUID, e);
            return false;
        }
    }

    private String resolveName(final UUID uuid) {
        final OfflinePlayer op = Bukkit.getOfflinePlayer(uuid);
        return op.getName() != null ? op.getName() : uuid.toString();
    }


    private boolean isValidCustomRolePriority(final int priority) {
        final int min = config.getMinCustomRolePriority();
        final int max = config.getMaxCustomRolePriority();
        if (min > max) {
            return priority >= RankAuthority.MIN_CUSTOM_PRIORITY && priority <= RankAuthority.MAX_CUSTOM_PRIORITY;
        }
        return priority >= min && priority <= max;
    }

    private boolean withinCustomRoleCountLimit(final List<RankModel> ranks) {
        final int maxCustom = config.getMaxCustomRolesPerFaction();
        if (maxCustom <= 0) {
            return true;
        }
        final long currentCustom = ranks.stream()
            .filter(rank -> !RankAuthority.isProtectedBuiltin(rank.getName()))
            .count();
        return currentCustom < maxCustom;
    }

    private String normalizeRolePrefix(final String prefix) {
        if (prefix == null || prefix.isBlank()) {
            return null;
        }
        final String trimmed = prefix.trim();
        final int maxLength = config.getMaxRolePrefixLength();
        if (maxLength > 0 && trimmed.length() > maxLength) {
            return null;
        }
        return trimmed;
    }

    private String normalizeDefaultPrefix(final String prefix) {
        return prefix == null || prefix.isBlank() ? null : prefix.trim();
    }

}
