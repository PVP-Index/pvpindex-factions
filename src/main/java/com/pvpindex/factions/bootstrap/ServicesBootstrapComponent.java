package com.pvpindex.factions.bootstrap;

import com.pvpindex.factions.api.TeamsApiRegistrar;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.config.NotificationsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.service.AuditServiceImpl;
import com.pvpindex.factions.service.FactionServiceImpl;
import com.pvpindex.factions.service.FlagServiceImpl;
import com.pvpindex.factions.service.InviteServiceImpl;
import com.pvpindex.factions.service.MergeServiceImpl;
import com.pvpindex.factions.service.PowerServiceImpl;
import com.pvpindex.factions.service.TeamChestServiceImpl;
import com.pvpindex.factions.service.WarpServiceImpl;

/**
 * Initializes internal services and optional TeamsAPI adapters.
 *
 * <p>TeamsAPI integration is fully isolated behind {@link TeamsApiRegistrar}.
 * The concrete implementation is loaded only via {@code Class.forName()} so
 * that this class (and therefore {@code Bootstrap}) can be loaded without
 * TeamsAPI on the server classpath.
 */
public final class ServicesBootstrapComponent extends AbstractBootstrapComponent {

    static final String REGISTRAR_CLASS = "com.pvpindex.factions.api.TeamsApiRegistrarImpl";

    @Override
    public String name() {
        return "services";
    }

    @Override
    public boolean start(final BootstrapContext context) {
        final Repositories repos = context.infra().getRepositories();
        final FactionsConfig cfg = context.infra().getConfig();
        try {
            if (cfg.upgrades().enabled()) {
                for (final var entry : repos.upgrades().findAll()) {
                    cfg.upgrades().update(entry);
                }
            }
        } catch (com.github.ezframework.jaloquent.exception.StorageException e) {
            logger(context).log(java.util.logging.Level.SEVERE, "Could not load faction upgrades", e);
            return false;
        }
        final var competitionConfig = com.pvpindex.factions.competition.CompetitionConfig.load(context.plugin());
        if (competitionConfig.enabled()) {
            final var competition = new com.pvpindex.factions.competition.CompetitionService(
                competitionConfig, repos, logger(context), cfg.isBankEnabled());
            try {
                competition.load(System.currentTimeMillis());
            } catch (com.github.ezframework.jaloquent.exception.StorageException e) {
                logger(context).log(java.util.logging.Level.SEVERE, "Could not load competition state", e);
                return false;
            }
            context.services().setCompetition(competition);
        }
        final var catalog = context.infra().getMissionCatalog();
        if (catalog != null) {
            final var missions = new com.pvpindex.factions.mission.MissionService(catalog, repos,
                cfg.isBankEnabled(), logger(context));
            final var bridge = new com.pvpindex.factions.integration.rewards.MissionRewardBridge(
                context.plugin(), context.infra().getTaskScheduler());
            missions.setRewardListener(bridge::completed);
            try {
                missions.load(java.time.Instant.now());
            } catch (com.github.ezframework.jaloquent.exception.StorageException e) {
                logger(context).log(java.util.logging.Level.SEVERE, "Could not load faction missions", e);
                return false;
            }
            context.services().setMissionService(missions);
        }
        final NotificationsConfig notifCfg = context.infra().getNotificationsConfig();

        final FactionServiceImpl factionImpl =
            new FactionServiceImpl(context.plugin(), repos, cfg, notifCfg, logger(context));
        final InviteServiceImpl inviteImpl =
            new InviteServiceImpl(factionImpl, repos, cfg, logger(context));
        final WarpServiceImpl warpImpl =
            new WarpServiceImpl(repos, cfg, logger(context));
        final TeamChestServiceImpl teamChestImpl =
            new TeamChestServiceImpl(repos, cfg, logger(context));

        context.services().setFactionService(factionImpl);
        context.services().setInviteService(inviteImpl);
        context.services().setWarpService(warpImpl);
        context.services().setTeamChestService(teamChestImpl);
        context.services().setPowerService(new PowerServiceImpl(repos, cfg, context.infra().getTaskScheduler()));

        final FlagServiceImpl flagImpl =
            new FlagServiceImpl(repos, cfg, logger(context));
        context.services().setFlagService(flagImpl);

        final AuditServiceImpl auditImpl = new AuditServiceImpl(repos, logger(context));
        context.services().setAuditService(auditImpl);
        factionImpl.setAuditService(auditImpl);

        context.services().setMergeService(new MergeServiceImpl(factionImpl, repos, logger(context)));

        if (!isTeamsApiAvailable(context)) {
            logger(context).info("TeamsAPI not found - running standalone.");
            context.setTeamsApiEnabled(false);
            return true;
        }

        try {
            final TeamsApiRegistrar registrar =
                (TeamsApiRegistrar) Class.forName(REGISTRAR_CLASS)
                    .getDeclaredConstructor()
                    .newInstance();
            if (registrar.register(context.plugin(), factionImpl, inviteImpl, warpImpl, teamChestImpl)) {
                context.setTeamsRegistrar(registrar);
                context.setTeamsApiEnabled(true);
                logger(context).info("TeamsAPI integration enabled.");
            } else {
                logger(context).warning("TeamsAPI provider registration failed - running standalone.");
                context.setTeamsApiEnabled(false);
            }
        } catch (ReflectiveOperationException | LinkageError e) {
            logger(context).warning("Failed to initialise TeamsAPI integration: " + e.getMessage());
            context.setTeamsApiEnabled(false);
        }

        return true;
    }

    @Override
    public void stop(final BootstrapContext context) {
        final TeamsApiRegistrar registrar = context.getTeamsRegistrar();
        if (registrar != null) {
            registrar.unregister();
            context.setTeamsRegistrar(null);
        }
    }

    private boolean isTeamsApiAvailable(final BootstrapContext context) {
        try {
            Class.forName("com.skyblockexp.teamsapi.api.TeamsAPI");
            return context.plugin().getServer().getPluginManager().getPlugin("TeamsAPI") != null;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}
