package com.pvpindex.factions.engine;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.service.PowerService;
import com.pvpindex.factions.service.PowerService.Source;
import com.pvpindex.factions.service.PowerService.ZoneContext;
import com.pvpindex.factions.service.PowerServiceImpl;
import com.pvpindex.factions.service.RaidRules;
import com.pvpindex.factions.service.KillCooldown;
import com.pvpindex.factions.scheduler.CancelableTask;
import com.pvpindex.factions.scheduler.TaskScheduler;
import com.pvpindex.factions.util.MsgUtil;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

/**
 * Periodically ticks player power and handles power updates on login/logout.
 */
public final class EnginePower implements Runnable, Listener {

    private final Repositories repos;
    private final FactionsConfig config;
    private final Logger logger;
    private final TaskScheduler taskScheduler;
    private final PowerService powerService;
    private CancelableTask timerTask;
    private final Set<UUID> onlineIds = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean ticking = new AtomicBoolean();
    private final KillCooldown killCooldown = new KillCooldown(100000);
    private final Set<String> recovering = ConcurrentHashMap.newKeySet();
    private final java.util.Map<String, Long> recoveryDeadlines = new ConcurrentHashMap<>();
    private record Opponent(String factionId, long at) { }
    private final java.util.Map<String, Opponent> recentOpponents = new java.util.LinkedHashMap<>();
    private boolean recoveryDeadlinesLoaded;
    private boolean recoveryLoaded;
    private long nextHistoryPruneAt;
    private long nextRaidPruneAt;
    private long nextFactionReconciliation;
    private long nextActivityRefresh;
    private final long startedAt = System.currentTimeMillis();

    private com.pvpindex.factions.mission.MissionListener missionListener;

    public void setMissionListener(final com.pvpindex.factions.mission.MissionListener listener) {
        missionListener = listener;
    }

    public EnginePower(
            final Repositories repos,
            final FactionsConfig config,
            final Logger logger,
            final TaskScheduler taskScheduler,
            final PowerService powerService) {
        this.repos = repos;
        this.config = config;
        this.logger = logger;
        this.taskScheduler = taskScheduler;
        this.powerService = powerService;
    }

    /**
     * Schedule this engine to run every {@code powerTickIntervalSeconds} seconds
     * and register Bukkit event listeners.
     *
     * @param plugin owning plugin (used only for listener registration)
     */
    public void start(final Plugin plugin) {
        final int intervalSeconds = Math.max(1, config.getPowerTickIntervalSeconds());
        final long intervalTicks = intervalSeconds * 20L;
        for (final Player player : Bukkit.getOnlinePlayers()) {
            onlineIds.add(player.getUniqueId());
        }
        timerTask = taskScheduler.scheduleAsyncTimer(this, intervalTicks, intervalTicks);
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    /**
     * Cancel the periodic power tick. Call from engine shutdown.
     */
    public void stop() {
        if (timerTask != null) {
            timerTask.cancel();
            timerTask = null;
        }
    }

    @Override
    public void run() {
        if (!ticking.compareAndSet(false, true)) {
            return;
        }
        try {
            final long now = System.currentTimeMillis();
            if (config.getRaidRecoverySeconds() > 0) {
                if (!recoveryDeadlinesLoaded) {
                    for (final var state : repos.raidStates().allStates()) {
                        if (state.getRecoveryUntil() > 0) {
                            recoveryDeadlines.put(state.getId(), state.getRecoveryUntil());
                        }
                    }
                    recoveryDeadlinesLoaded = true;
                }
                recoveryDeadlines.forEach((id, until) -> {
                    if (until <= now) {
                        try {
                            RaidRules.finishRecovery(repos, id, until);
                            recoveryDeadlines.remove(id, until);
                            repos.dirtyFactions().mark(id);
                            RaidRules.recordEvent(repos, id, null, "RECOVERY_END", null, null, null,
                                "Raid recovery ended");
                            if (config.isRaidableBroadcastEnabled()) {
                                for (final String member : repos.players().findIdsByFactionId(id)) {
                                    forPlayer(member, player -> MsgUtil.sendKey(player, "raids.recovery-ended",
                                        "<green>Your faction's raid recovery has ended."));
                                }
                            }
                        } catch (StorageException e) {
                            logger.log(Level.WARNING, "Failed to record raid recovery end", e);
                        }
                    }
                });
            }
            if (config.isDtrMode()) {
                if (!recoveryLoaded) {
                    for (final var state : repos.raidStates().allStates()) {
                        if (state.getDtr() <= 0) {
                            recovering.add(state.getId());
                        }
                    }
                    recoveryLoaded = true;
                }
                for (final String id : recovering) {
                    repos.dirtyFactions().mark(id);
                    if (!RaidRules.dtrRaidable(repos, config, id, now)) {
                        recovering.remove(id);
                    }
                }
            }
            if (now >= nextActivityRefresh) {
                touchActivity(onlineIds.stream().map(UUID::toString).collect(java.util.stream.Collectors.toSet()), now);
                nextActivityRefresh = now + 60_000L;
            }
            if (!config.isDtrMode() && config.isPowerSourceRegenOfflineEnabled()) {
                String afterId = null;
                final int pageSize = 500;
                while (true) {
                    final var page = repos.players().findBelowPowerPage(config.getMaxPower(), afterId, pageSize);
                    for (final PlayerModel player : page) {
                        tickPower(player);
                    }
                    if (page.size() < pageSize) {
                        break;
                    }
                    afterId = page.get(page.size() - 1).getId();
                }
            } else if (!config.isDtrMode() && config.isPowerSourceRegenOnlineEnabled()) {
                for (final UUID id : onlineIds) {
                    final var player = repos.players().find(id.toString()).orElse(null);
                    if (player != null && player.getPower() < config.getMaxPower()) {
                        tickPower(player);
                    }
                }
            }
            checkRaidableTransitions();
            pruneHistory();
            pruneRaidHistory();
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to tick power for players", e);
        } finally {
            ticking.set(false);
        }
    }

    private void forPlayer(final String id, final java.util.function.Consumer<Player> action) {
        try {
            final Player player = Bukkit.getPlayer(UUID.fromString(id));
            if (player != null) {
                taskScheduler.runSyncForPlayer(player, () -> {
                    if (player.isOnline()) {
                        action.accept(player);
                    }
                });
            }
        } catch (IllegalArgumentException ignored) {
            // Invalid stored UUID.
        }
    }

    private void pruneHistory() throws StorageException {
        final int days = config.getPowerHistoryRetentionDays();
        final long now = System.currentTimeMillis();
        if (days <= 0 || now < nextHistoryPruneAt) {
            return;
        }
        final int deleted = repos.powerHistory().deleteBefore(now - days * 86_400_000L, 1000);
        nextHistoryPruneAt = deleted == 1000 ? now : now + 86_400_000L;
    }

    private void pruneRaidHistory() throws StorageException {
        final int days = config.getRaidHistoryRetentionDays();
        final long now = System.currentTimeMillis();
        if (days <= 0 || now < nextRaidPruneAt) {
            return;
        }
        final int deleted = repos.auditLogs().deleteExpiredRaids(now - days * 86_400_000L, 500);
        nextRaidPruneAt = deleted == 500 ? now : now + 86_400_000L;
    }

    @EventHandler
    public void onJoin(final org.bukkit.event.player.PlayerJoinEvent event) {
        final UUID id = event.getPlayer().getUniqueId();
        onlineIds.add(id);
        final long now = System.currentTimeMillis();
        taskScheduler.runAsync(() -> touchActivity(Set.of(id.toString()), now));
    }

    @EventHandler
    public void onQuit(final PlayerQuitEvent event) {
        final UUID id = event.getPlayer().getUniqueId();
        onlineIds.remove(id);
        final long now = System.currentTimeMillis();
        taskScheduler.runAsync(() -> touchActivity(Set.of(id.toString()), now));
    }

    private void touchActivity(final Set<String> ids, final long timestamp) {
        try {
            repos.players().touchActivity(ids, timestamp);
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Failed to refresh player activity", e);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(final PlayerDeathEvent event) {
        final Player dead = event.getPlayer();
        final Player killer = dead.getKiller();
        final String deadId = dead.getUniqueId().toString();
        final String killerId = killer != null ? killer.getUniqueId().toString() : null;
        final String worldName = dead.getWorld().getName();
        final int chunkX = dead.getLocation().getChunk().getX();
        final int chunkZ = dead.getLocation().getChunk().getZ();
        taskScheduler.runAsync(
            () -> applyDeathPower(deadId, killerId, worldName, chunkX, chunkZ));
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    private void tickPower(final PlayerModel pm) throws StorageException {
        final double current = pm.getPower();
        final double max = config.getMaxPower();
        final boolean online = onlineIds.contains(UUID.fromString(pm.getId()));

        final Source source = online ? Source.REGEN_ONLINE : Source.REGEN_OFFLINE;

        if (current < max && (online ? config.isPowerSourceRegenOnlineEnabled()
                : config.isPowerSourceRegenOfflineEnabled())) {
            powerService.apply(new PowerService.Request(
                pm.getId(), source, 0.0, "system", source.name(), null, null, false));
        }
    }

    private void applyDeathPower(
            final String deadId,
            final String killerId,
            final String worldName,
            final int chunkX,
            final int chunkZ) {
        try {
            // Respect server start grace period - no power loss during grace window.
            if (System.currentTimeMillis() - startedAt < config.getPowerGracePeriodSeconds() * 1000L) {
                return;
            }

            // Skip power changes in safezone territory when safe zones are active.
            final Optional<String> claim = repos.board().factionIdAt(worldName, chunkX, chunkZ);
            final Optional<PlayerModel> deadOpt = repos.players().find(deadId);
            final String deadFactionId = deadOpt.map(PlayerModel::getFactionId).orElse(null);
            final ZoneContext zone = PowerServiceImpl.zoneFromOwner(claim, deadFactionId);
            if (config.isSafeZoneEnabled()
                    && claim.isPresent()
                    && FactionModel.SAFEZONE_ID.equals(claim.get())) {
                return;
            }

            final PlayerModel killerRecord = killerId == null ? null : repos.players().find(killerId).orElse(null);
            final boolean sameFaction = deadFactionId != null && killerRecord != null
                && deadFactionId.equals(killerRecord.getFactionId());
            final boolean validPair = killerId != null && !killerId.equals(deadId) && !sameFaction;
            boolean enemy = false;
            if (validPair && deadFactionId != null && killerRecord != null && killerRecord.isInFaction()) {
                final String relations = repos.factions().find(deadFactionId)
                    .map(FactionModel::getRelationsJson).orElse("");
                enemy = relations.contains("\"" + killerRecord.getFactionId() + "\":\"ENEMY\"");
            }
            final boolean allowed = !config.isRaidAntiAbuseEnabled() || validPair && enemy
                && killCooldown.allow(deadId, killerId, System.currentTimeMillis(),
                    config.getRepeatKillCooldownSeconds() * 1000L);
            if (config.isRaidAntiAbuseEnabled() && killerId != null && !allowed) {
                return;
            }
            final boolean raidEligible = (killerId == null || !config.isRaidAntiAbuseEnabled() || allowed)
                && (!config.isRaidEnemyKillsOnly() || enemy);
            if (deadFactionId != null && raidEligible) {
                if (enemy && killerRecord != null) {
                    synchronized (recentOpponents) {
                        recentOpponents.remove(deadFactionId);
                        recentOpponents.put(deadFactionId, new Opponent(killerRecord.getFactionId(),
                            System.currentTimeMillis()));
                        if (recentOpponents.size() > 10000) {
                            recentOpponents.remove(recentOpponents.keySet().iterator().next());
                        }
                    }
                }
                RaidRules.onDeath(repos, config, deadFactionId, System.currentTimeMillis());
                if (config.isDtrMode()) {
                    recovering.add(deadFactionId);
                }
            }
            if (config.isDtrMode()) {
                return;
            }

            // Apply power loss to dead player.
            if (deadOpt.isPresent()) {
                final PlayerModel deadModel = deadOpt.get();

                // F3: capture victim power before modifying it (used for kill scaling below)
                final double victimPowerBefore = deadModel.getPower();

                // F2: Death streak - escalate loss on repeated deaths within the window
                double loss = config.getPowerSourceDeathLossAmount();
                int streak = 0;
                if (config.isDeathStreakEnabled()) {
                    final long now = System.currentTimeMillis();
                    final long windowMs = config.getDeathStreakWindowSeconds() * 1000L;
                    final long lastDeath = deadModel.getLastDeathAt();
                    if (lastDeath > 0 && now - lastDeath <= windowMs) {
                        streak = deadModel.getDeathStreak() + 1;
                    }
                    // streak == 0 → first death in window, no multiplier yet
                    if (streak > 0) {
                        loss = loss * Math.pow(config.getDeathStreakMultiplier(), streak);
                    }
                    deadModel.setLastDeathAt(now);
                    deadModel.setDeathStreak(streak);
                    // PowerService#apply re-loads the player from the repository, so the streak
                    // state must be persisted first or it is lost and the multiplier never applies.
                    repos.players().save(deadModel);
                }

                final PowerService.Result deathResult = powerService.apply(new PowerService.Request(
                    deadId, Source.DEATH, -loss, "system", "DEATH", worldName, zone, false));
                final double actualLoss = Math.abs(deathResult.effectiveDelta());

                final double finalLoss = actualLoss;
                final int finalStreak = streak;
                forPlayer(deadId, deadPlayer -> {
                    if (deadPlayer != null) {
                        if (config.isDeathStreakEnabled() && finalStreak > 0) {
                            final String streakMsg = MsgUtil.replace(
                                MsgUtil.replace(
                                    MsgUtil.message("power.death-streak-penalty",
                                        "<red>Death streak \u00d7{streak}! You lost"
                                        + " <yellow>{amount}<red> power."),
                                    "streak", String.valueOf(finalStreak + 1)),
                                "amount", String.format(java.util.Locale.ROOT, "%.1f", finalLoss));
                            MsgUtil.send(deadPlayer, streakMsg);
                        } else {
                            final String lossMsg = MsgUtil.replace(
                                MsgUtil.message("power.lost-on-death",
                                    "<red>You lost <yellow>{amount}<red> power on death."),
                                "amount", String.format(java.util.Locale.ROOT, "%.1f", finalLoss));
                            MsgUtil.send(deadPlayer, lossMsg);
                        }
                    }
                });

                // Apply power gain to the killer if feature is enabled.
                if (killerId != null && config.isPowerGainOnKillEnabled()
                        && (!config.isRaidAntiAbuseEnabled() || allowed && enemy)) {
                    final Optional<PlayerModel> killerOpt = repos.players().find(killerId);
                    if (killerOpt.isPresent()) {
                        final PlayerModel killerModel = killerOpt.get();

                        // F3: Scale the kill reward by victim-power / killer-power ratio
                        double gain = config.getPowerSourceKillGainAmount();
                        if (config.isKillScaleEnabled()) {
                            final double killerPower = killerModel.getPower();
                            if (killerPower > 0) {
                                final double ratio = victimPowerBefore / killerPower;
                                final double factor = Math.max(config.getKillScaleMinFactor(),
                                    Math.min(config.getKillScaleMaxFactor(), ratio));
                                gain = gain * factor;
                            } else {
                                gain = gain * config.getKillScaleMinFactor();
                            }
                        }

                        final PowerService.Result killResult = powerService.apply(new PowerService.Request(
                            killerId, Source.KILL, gain, "system", "KILL", worldName, zone, false));
                        final double finalGain = killResult.effectiveDelta();
                        final String gainMsg = MsgUtil.replace(
                            MsgUtil.message("power.kill-gained",
                                "<green>You gained <yellow>{amount}<green> power from your kill."),
                            "amount", String.format(java.util.Locale.ROOT, "%.1f", finalGain));
                        forPlayer(killerId, killerPlayer -> MsgUtil.send(killerPlayer, gainMsg));
                    }
                }
            }
        } catch (StorageException e) {
            logger.log(Level.SEVERE, "Failed to apply death power changes", e);
        }
    }

    /**
     * Compute the total power for a faction from the DB (sum of member power + power boost).
     *
     * @param factionId faction ID
     * @return total power
     */
    public double computeTotalPower(final String factionId) throws StorageException {
        return powerService.getFactionPower(factionId);
    }

    // -------------------------------------------------------------------------
    // F4: Raidable state broadcast
    // -------------------------------------------------------------------------

    /**
     * After each power tick, iterate all normal factions and detect transitions between
     * the safe (enough power) and raidable (land exceeds max land) states. Broadcasts
     * a notification to faction members and optionally server-wide.
     */
    private void checkRaidableTransitions() throws StorageException {
        final double landPerPower = config.getLandPerPower();
        final long cutoff = config.isPowerInactiveExclusionEnabled()
            ? System.currentTimeMillis() - config.getPowerInactiveDays() * 24L * 3600L * 1000L : 0L;
        final var tracker = repos.dirtyFactions();
        final long now = System.currentTimeMillis();
        final var batch = tracker == null ? null : tracker.drain();
        final boolean full = batch == null || batch.all() || now >= nextFactionReconciliation
            || config.isPowerInactiveExclusionEnabled();
        if (!full && batch.ids().isEmpty()) {
            return;
        }
        try {
            final var metrics = config.isDtrMode()
                ? java.util.Map.<String, com.pvpindex.factions.data.repository.PlayerRepository.FactionMetrics>of()
                : full ? repos.players().factionMetrics(cutoff) : repos.players().factionMetrics(cutoff, batch.ids());
            final var raidStates = full && config.isDtrMode()
                ? repos.raidStates().allStates().stream().collect(java.util.stream.Collectors.toMap(
                    com.pvpindex.factions.data.model.RaidState::getId, state -> state))
                : java.util.Map.<String, com.pvpindex.factions.data.model.RaidState>of();
            final var factions = full ? repos.factions().findAll() : repos.factions().findByIds(batch.ids());
            for (final FactionModel faction : factions) {
                if (!faction.isNormal()) {
                    continue;
                }
                final var membersPower = metrics.get(faction.getId());
                final double totalPower = faction.getPowerBoost() + config.factionPowerBonus(faction.getId())
                    + (membersPower == null ? 0 : membersPower.activePower());
                final int maxLand = landPerPower <= 0
                        ? config.getMaxLand()
                        : config.upgrades().claims(faction.getId(), (int) (totalPower / landPerPower), config.getMaxLand());
                final boolean vulnerable = config.isDtrMode()
                    ? (full ? RaidRules.dtr(raidStates.get(faction.getId()), config, now, faction.getId()) <= 0
                        : RaidRules.dtrRaidable(repos, config, faction.getId(), now))
                    : repos.board().countByFactionId(faction.getId()) > maxLand;
                final boolean inRecovery = config.getRaidRecoverySeconds() > 0
                    && recoveryDeadlines.getOrDefault(faction.getId(), 0L) > now;
                final boolean nowRaidable = vulnerable && !inRecovery;
                if (nowRaidable == faction.isRaidable()) {
                    continue;
                }
                if (!nowRaidable && config.getRaidRecoverySeconds() > 0) {
                    final long until = now + config.getRaidRecoverySeconds() * 1000L;
                    RaidRules.startRecovery(repos, faction.getId(), until);
                    recoveryDeadlines.put(faction.getId(), until);
                }
                faction.setRaidable(nowRaidable);
                repos.factions().save(faction);
                try {
                    String opponent = null;
                    if (nowRaidable) {
                        final Opponent recent;
                        synchronized (recentOpponents) {
                            recent = recentOpponents.remove(faction.getId());
                        }
                        if (recent != null && now - recent.at() < 300_000L) {
                            opponent = recent.factionId();
                            RaidRules.setOpponent(repos, faction.getId(), opponent);
                        } else {
                            opponent = repos.raidStates().state(faction.getId()).map(state -> state.getOpponentId()).orElse(null);
                        }
                    } else {
                        opponent = repos.raidStates().state(faction.getId()).map(state -> state.getOpponentId()).orElse(null);
                    }
                    if (missionListener != null) {
                        missionListener.raidTransition(faction.getId(), nowRaidable, opponent);
                    }
                    RaidRules.recordEvent(repos, faction.getId(), opponent, nowRaidable ? "START" : "END",
                        null, null, null, nowRaidable ? "Raid started" : "Raid ended");
                    if (!nowRaidable && opponent != null) {
                        RaidRules.setOpponent(repos, faction.getId(), null);
                    }
                } catch (StorageException e) {
                    logger.log(Level.WARNING, "Failed to record raid transition", e);
                }

                if (!config.isRaidableBroadcastEnabled()) {
                    continue;
                }

                final List<String> members = repos.players().findIdsByFactionId(faction.getId());
                final String memberMsgKey;
                final String memberDefault;
                if (nowRaidable) {
                    memberMsgKey = "raidable.became-raidable";
                    memberDefault = "<red>\u26a0 Your faction is now raidable!"
                            + " Enemies can overclaim your land.";
                } else {
                    memberMsgKey = config.getRaidRecoverySeconds() > 0
                        ? "raids.recovery-started" : "raidable.no-longer-raidable";
                    memberDefault = config.getRaidRecoverySeconds() > 0
                        ? "<green>Your faction entered raid recovery."
                        : "<green>\u2714 Your faction is no longer raidable.";
                }
                final String memberMsg = MsgUtil.message(memberMsgKey, memberDefault);
                final String factionName = faction.getName();
                final boolean serverWide = config.isRaidableBroadcastServerWide();
                for (final String member : members) {
                    forPlayer(member, player -> MsgUtil.send(player, memberMsg));
                }
                if (serverWide) {
                    final String broadcastMsg = nowRaidable
                        ? MsgUtil.replace(MsgUtil.message("raidable.server-announce",
                            "<red>Faction {faction} is now raidable!"), "faction", factionName)
                        : MsgUtil.replace(MsgUtil.message("raidable.server-announce-recovered",
                            "<green>Faction {faction} is no longer raidable."), "faction", factionName);
                    taskScheduler.runSync(() -> {
                        for (final Player online : Bukkit.getOnlinePlayers()) {
                            taskScheduler.runSyncForPlayer(online, () -> {
                                if (online.isOnline()) {
                                    MsgUtil.send(online, broadcastMsg);
                                }
                            });
                        }
                    });
                }
            }
            if (full) {
                nextFactionReconciliation = now + 300_000L;
            }
        } catch (StorageException e) {
            if (tracker != null) {
                tracker.markAll();
            }
            throw e;
        }
    }

}
