package com.pvpindex.factions.bootstrap;

import com.github.ezplugins.updater.ChainedUpdateChecker;
import com.github.ezplugins.updater.ModrinthUpdateChecker;
import com.github.ezplugins.updater.UpdateChecker;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.config.NotificationsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.engine.EngineChat;
import com.pvpindex.factions.engine.EngineAuditLog;
import com.pvpindex.factions.engine.EngineAutoTerritory;
import com.pvpindex.factions.engine.AutoTerritoryModeCache;
import com.pvpindex.factions.engine.EngineChunkChange;
import com.pvpindex.factions.engine.EngineEconomy;
import com.pvpindex.factions.engine.EngineNotifications;
import com.pvpindex.factions.engine.EnginePlayerMove;
import com.pvpindex.factions.engine.EnginePower;
import com.pvpindex.factions.engine.EngineProtection;
import com.pvpindex.factions.engine.EngineTeamChests;
import com.pvpindex.factions.engine.EngineUpdateNotifier;
import com.pvpindex.factions.gui.FactionsGuiManager;
import com.pvpindex.factions.integration.vault.VaultEconomy;
import com.pvpindex.factions.integration.worldguard.WorldGuardRegionSync;
import com.pvpindex.factions.scheduler.TaskScheduler;
import com.pvpindex.factions.update.UpdateNotificationManager;
import java.util.List;

/**
 * Registers listeners and long-running gameplay engines.
 */
public final class EnginesBootstrapComponent extends AbstractBootstrapComponent {

    private com.pvpindex.factions.mission.MissionListener missionListener;
    private com.pvpindex.factions.scheduler.CancelableTask missionTask;
    private com.pvpindex.factions.scheduler.CancelableTask claimSampleTask;
    private com.pvpindex.factions.competition.CompetitionListener competitionListener;
    private com.pvpindex.factions.competition.EzSeasonsHook seasonsHook;
    private com.pvpindex.factions.scheduler.CancelableTask competitionTask;
    private EnginePower powerEngine;
    private com.pvpindex.factions.engine.EngineFly flyEngine;
    private WorldGuardRegionSync worldGuardSync;

    @Override
    public String name() {
        return "engines";
    }

    @Override
    public boolean start(final BootstrapContext context) {
        final Repositories repos = context.infra().getRepositories();
        final FactionsConfig cfg = context.infra().getConfig();
        final NotificationsConfig notifCfg = context.infra().getNotificationsConfig();
        final VaultEconomy vault = context.infra().getVaultEconomy();
        final TaskScheduler scheduler = context.infra().getTaskScheduler();

        final EngineChunkChange chunkChange = new EngineChunkChange(repos, cfg, logger(context));
        final EngineEconomy economy = new EngineEconomy(
            context.plugin(), repos, cfg, notifCfg, vault, scheduler, logger(context));
        final AutoTerritoryModeCache autoTerritoryModeCache = new AutoTerritoryModeCache(repos, logger(context));
        final var competition = context.services().getCompetition();
        if (competition != null) {
            competitionListener = new com.pvpindex.factions.competition.CompetitionListener(
                competition, repos, scheduler, context.plugin());
            context.plugin().getServer().getPluginManager().registerEvents(competitionListener, context.plugin());
            competitionListener.start();
            seasonsHook = new com.pvpindex.factions.competition.EzSeasonsHook();
            seasonsHook.start(context.plugin(), competition, scheduler);
            competitionTask = scheduler.scheduleAsyncTimer(new Runnable() {
                private int ticks;
                @Override
                public void run() {
                    competition.tick(System.currentTimeMillis());
                    if (++ticks % 30 == 0) {
                        competition.flush();
                    }
                }
            }, 20, 20);
        }
        final var missions = context.services().getMissionService();
        if (missions != null && missions.catalog().enabled()) {
            missionListener = new com.pvpindex.factions.mission.MissionListener(missions, repos, logger(context));
            context.plugin().getServer().getPluginManager().registerEvents(missionListener, context.plugin());
            chunkChange.setMissionListener(missionListener);
            final long interval = missions.catalog().flushSeconds() * 20L;
            missionTask = scheduler.scheduleAsyncTimer(missions::flush, interval, interval);
            if (missions.catalog().uses(com.pvpindex.factions.mission.MissionType.HOLD_CLAIMS)) {
                claimSampleTask = scheduler.scheduleAsyncTimer(
                    () -> missions.sampleClaims(java.time.Instant.now()), 1200, 1200);
            }
        }
        context.engines().setChunkChange(chunkChange);
        context.engines().setEconomy(economy);
        context.engines().setAutoTerritoryModeCache(autoTerritoryModeCache);
        economy.startTaxScheduler(scheduler);

        final EngineProtection protection = new EngineProtection(
            repos, cfg, context.services().getFlagService(),
            context.infra().getTerritoryGuard(), logger(context));
        protection.register(context.plugin());

        final EngineAuditLog auditLog = new EngineAuditLog(context.services().getAuditService());
        auditLog.register(context.plugin());

        if (cfg.isWorldGuardSyncRegions()
                && context.plugin().getServer().getPluginManager().getPlugin("WorldGuard") != null) {
            try {
                worldGuardSync = new WorldGuardRegionSync(repos, context.plugin(), scheduler, logger(context));
                worldGuardSync.register();
                worldGuardSync.syncBatched(scheduler);
            } catch (LinkageError e) {
                logger(context).warning("WorldGuard region sync disabled (classes not loadable): " + e.getMessage());
            }
        }

        final EnginePlayerMove playerMove = new EnginePlayerMove(repos, cfg, logger(context));
        playerMove.register(context.plugin());
        org.bukkit.Bukkit.getPluginManager().registerEvents(
            new com.pvpindex.factions.engine.EngineTerritoryAlerts(repos, notifCfg, scheduler, logger(context)),
            context.plugin());

        final EngineChat chat = new EngineChat(repos, cfg, logger(context));
        chat.register(context.plugin());

        powerEngine = new EnginePower(repos, cfg, logger(context), scheduler, context.services().getPowerService());
        powerEngine.setMissionListener(missionListener);
        powerEngine.start(context.plugin());

        final EngineNotifications notifications = new EngineNotifications(
            context.services().getInviteService(),
            context.services().getFactionService(),
            repos,
            logger(context),
            notifCfg);
        notifications.register(context.plugin(), scheduler);

        final EngineAutoTerritory autoTerritory =
            new EngineAutoTerritory(chunkChange, context.infra().getTerritoryGuard(), autoTerritoryModeCache);
        autoTerritory.register(context.plugin());

        final EngineTeamChests teamChests =
            new EngineTeamChests(context.services().getTeamChestService(), logger(context));
        teamChests.setScheduler(scheduler);
        teamChests.register(context.plugin());
        context.engines().setTeamChests(teamChests);
        if (context.services().getFactionService() instanceof com.pvpindex.factions.service.FactionServiceImpl factions) {
            factions.setChestMergeGuard(teamChests);
        }

        flyEngine = new com.pvpindex.factions.engine.EngineFly(
            context.services().getFactionService(), repos, cfg, scheduler, logger(context));
        flyEngine.start(context.plugin());

        new com.pvpindex.factions.engine.EngineBorders(repos, cfg, logger(context)).register(context.plugin());

        if (cfg.isUpdateCheckEnabled()) {
            final String version = context.plugin().getDescription().getVersion();
            final ChainedUpdateChecker checker = ChainedUpdateChecker.builder()
                .primary(ModrinthUpdateChecker.builder(cfg.getUpdateModrinthSlug(), version)
                    .loaders(List.of("paper", "folia", "spigot"))
                    .build())
                .backup(UpdateChecker.builder(cfg.getUpdateGithubOwner(), cfg.getUpdateGithubRepo(), version).build())
                .build();
            final UpdateNotificationManager updateManager = new UpdateNotificationManager(checker, logger(context));
            updateManager.checkAsync();
            final EngineUpdateNotifier updateNotifier = new EngineUpdateNotifier(cfg, updateManager);
            updateNotifier.register(context.plugin());
        }

        final FactionsGuiManager guiManager = new FactionsGuiManager(
            context.plugin(),
            context.infra().getGuiConfig(),
            repos,
            context.services().getFactionService(),
            cfg,
            logger(context),
            context.infra().getTaskScheduler());
        guiManager.register();
        context.engines().setFactionsGuiManager(guiManager);

        return true;
    }

    @Override
    public void stop(final BootstrapContext context) {
        final EngineTeamChests teamChests = context.engines().getTeamChests();
        if (teamChests != null) {
            org.bukkit.event.HandlerList.unregisterAll(teamChests);
            teamChests.closeAll();
        }
        if (flyEngine != null) {
            flyEngine.stop();
            flyEngine = null;
        }
        if (competitionTask != null) {
            competitionTask.cancel();
            competitionTask = null;
        }
        if (seasonsHook != null) {
            seasonsHook.stop(context.plugin());
            seasonsHook = null;
        }
        if (competitionListener != null) {
            org.bukkit.event.HandlerList.unregisterAll(competitionListener);
            competitionListener = null;
        }
        final var competition = context.services().getCompetition();
        if (competition != null) {
            competition.flush();
        }
        if (claimSampleTask != null) {
            claimSampleTask.cancel();
            claimSampleTask = null;
        }
        if (missionTask != null) {
            missionTask.cancel();
            missionTask = null;
        }
        if (missionListener != null) {
            org.bukkit.event.HandlerList.unregisterAll(missionListener);
            missionListener = null;
        }
        final var missions = context.services().getMissionService();
        if (missions != null && missions.catalog().enabled()) {
            missions.flush();
        }
        if (worldGuardSync != null) {
            worldGuardSync.stop();
        }
        if (powerEngine != null) {
            powerEngine.stop();
        }
        final EngineEconomy economy = context.engines().getEconomy();
        if (economy != null) {
            economy.stopTaxScheduler();
        }
    }
}
