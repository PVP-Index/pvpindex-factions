package com.pvpindex.factions.bootstrap;

import com.pvpindex.factions.command.AdminCommandExecutor;
import com.pvpindex.factions.command.AdminTabCompleter;
import com.pvpindex.factions.command.FactionCommandExecutor;
import com.pvpindex.factions.command.FactionTabCompleter;
import com.pvpindex.factions.command.TeamsCommandBridge;
import com.pvpindex.factions.command.sub.CmdAudit;
import com.pvpindex.factions.command.sub.CmdRaids;
import com.pvpindex.factions.command.sub.CmdActivity;
import com.pvpindex.factions.command.sub.CmdUpgrades;
import com.pvpindex.factions.command.sub.CmdClaim;
import com.pvpindex.factions.command.sub.chest.CmdChest;
import com.pvpindex.factions.command.sub.CmdCreate;
import com.pvpindex.factions.command.sub.CmdDemote;
import com.pvpindex.factions.command.sub.CmdDesc;
import com.pvpindex.factions.command.sub.CmdMotd;
import com.pvpindex.factions.command.sub.CmdAnnouncement;
import com.pvpindex.factions.command.sub.CmdPermissions;
import com.pvpindex.factions.command.sub.CmdDisband;
import com.pvpindex.factions.command.sub.CmdFlag;
import com.pvpindex.factions.command.sub.CmdFly;
import com.pvpindex.factions.command.sub.CmdGui;
import com.pvpindex.factions.command.sub.CmdHelp;
import com.pvpindex.factions.command.sub.CmdHome;
import com.pvpindex.factions.command.sub.CmdInfo;
import com.pvpindex.factions.command.sub.CmdInvite;
import com.pvpindex.factions.command.sub.CmdJoin;
import com.pvpindex.factions.command.sub.CmdKick;
import com.pvpindex.factions.command.sub.CmdLeader;
import com.pvpindex.factions.command.sub.CmdLeave;
import com.pvpindex.factions.command.sub.CmdList;
import com.pvpindex.factions.command.sub.CmdLanguage;
import com.pvpindex.factions.command.sub.CmdMap;
import com.pvpindex.factions.command.sub.CmdMerge;
import com.pvpindex.factions.command.sub.CmdNotify;
import com.pvpindex.factions.command.sub.CmdPredefined;
import com.pvpindex.factions.command.sub.CmdPromote;
import com.pvpindex.factions.command.sub.CmdRelation;
import com.pvpindex.factions.command.sub.CmdRename;
import com.pvpindex.factions.command.sub.CmdRole;
import com.pvpindex.factions.command.sub.CmdSetHome;
import com.pvpindex.factions.command.sub.CmdTop;
import com.pvpindex.factions.command.sub.CmdUnclaim;
import com.pvpindex.factions.command.sub.CmdUnsetHome;
import com.pvpindex.factions.command.sub.admin.CmdAdminAudit;
import com.pvpindex.factions.command.sub.admin.CmdAdminDiagnostics;
import com.pvpindex.factions.command.sub.admin.CmdAdminBypass;
import com.pvpindex.factions.command.sub.admin.CmdAdminClaim;
import com.pvpindex.factions.command.sub.admin.CmdAdminDisband;
import com.pvpindex.factions.command.sub.admin.CmdAdminFlag;
import com.pvpindex.factions.command.sub.admin.CmdAdminHelp;
import com.pvpindex.factions.command.sub.admin.CmdAdminPower;
import com.pvpindex.factions.command.sub.admin.CmdAdminReload;
import com.pvpindex.factions.command.sub.admin.CmdAdminSafezone;
import com.pvpindex.factions.command.sub.admin.CmdAdminShield;
import com.pvpindex.factions.command.sub.admin.CmdAdminUnclaim;
import com.pvpindex.factions.command.sub.admin.CmdAdminWarzone;
import com.pvpindex.factions.command.sub.bank.CmdBank;
import com.pvpindex.factions.command.sub.power.CmdPower;
import com.pvpindex.factions.command.sub.power.CmdPowerHistory;
import com.pvpindex.factions.command.sub.warp.CmdWarp;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.engine.EngineChunkChange;
import com.pvpindex.factions.engine.EngineEconomy;
import com.pvpindex.factions.registry.CommandRegistry;
import com.pvpindex.factions.service.FactionService;
import com.pvpindex.factions.service.FlagService;
import com.pvpindex.factions.service.InviteService;
import com.pvpindex.factions.service.MergeService;
import com.pvpindex.factions.service.WarpService;
import org.bukkit.command.PluginCommand;

/**
 * Registers player/admin command trees and tab completion.
 */
public final class CommandsBootstrapComponent extends AbstractBootstrapComponent {

    private com.pvpindex.factions.integration.voice.FactionVoice voice;
    private com.pvpindex.factions.gui.UpgradeMenu upgradeMenu;
    private com.pvpindex.factions.gui.MissionMenu missionMenu;

    @Override
    public void stop(final BootstrapContext context) {
        if (voice != null) {
            voice.stop();
            voice = null;
        }
        if (missionMenu != null) {
            org.bukkit.event.HandlerList.unregisterAll(missionMenu);
            missionMenu = null;
        }
        if (upgradeMenu != null) {
            org.bukkit.event.HandlerList.unregisterAll(upgradeMenu);
            upgradeMenu = null;
        }
    }

    @Override
    public String name() {
        return "commands";
    }

    @Override
    public boolean start(final BootstrapContext context) {
        final Repositories repos = context.infra().getRepositories();
        final FactionsConfig cfg = context.infra().getConfig();
        final FactionService factionSvc = context.services().getFactionService();
        final InviteService inviteSvc = context.services().getInviteService();
        final WarpService warpSvc = context.services().getWarpService();
        final FlagService flagSvc = context.services().getFlagService();
        final MergeService mergeSvc = context.services().getMergeService();
        final EngineChunkChange chunkChange = context.engines().getChunkChange();
        final EngineEconomy economy = context.engines().getEconomy();
        final com.pvpindex.factions.engine.AutoTerritoryModeCache autoModeCache =
            context.engines().getAutoTerritoryModeCache();

        final CommandRegistry commandRegistry = new CommandRegistry();
        commandRegistry.register(new CmdCreate(factionSvc));
        final var upgradeService = new com.pvpindex.factions.service.UpgradeService(repos, cfg);
        upgradeMenu = new com.pvpindex.factions.gui.UpgradeMenu(repos, cfg, upgradeService,
            context.infra().getTaskScheduler(), logger(context));
        context.plugin().getServer().getPluginManager().registerEvents(upgradeMenu, context.plugin());
        commandRegistry.register(new CmdUpgrades(upgradeMenu, upgradeService));
        final var competition = context.services().getCompetition();
        if (competition != null) {
            commandRegistry.register(new com.pvpindex.factions.command.sub.CmdCompetition(competition,
                context.infra().getTaskScheduler()));
        }
        final var missions = context.services().getMissionService();
        if (missions != null) {
            missionMenu = new com.pvpindex.factions.gui.MissionMenu(
                missions, context.infra().getTaskScheduler(), logger(context));
            context.plugin().getServer().getPluginManager().registerEvents(missionMenu, context.plugin());
            commandRegistry.register(new com.pvpindex.factions.command.sub.CmdMissions(missionMenu));
        }
        if (context.plugin().getServer().getPluginManager().isPluginEnabled("voicechat")) {
            try {
                voice = com.pvpindex.factions.integration.voice.FactionVoice.start(context.plugin());
                if (voice != null) {
                    commandRegistry.register(new com.pvpindex.factions.command.sub.CmdVoice(voice, factionSvc));
                }
            } catch (RuntimeException | LinkageError e) {
                logger(context).warning("Could not initialize faction voice: " + e.getMessage());
            }
        }
        commandRegistry.register(new CmdActivity(factionSvc, chunkChange));
        commandRegistry.register(new CmdRaids(factionSvc, chunkChange));
        commandRegistry.register(new CmdDisband(factionSvc));
        commandRegistry.register(new CmdInfo(factionSvc));
        commandRegistry.register(new CmdInvite(factionSvc, inviteSvc, repos));
        commandRegistry.register(new CmdJoin(factionSvc, inviteSvc, flagSvc));
        commandRegistry.register(new CmdLeave(factionSvc));
        commandRegistry.register(new CmdKick(factionSvc));
        commandRegistry.register(new CmdClaim(chunkChange, context.infra().getTerritoryGuard(), autoModeCache));
        commandRegistry.register(new CmdUnclaim(chunkChange, factionSvc, autoModeCache));
        commandRegistry.register(new CmdHome(factionSvc, context.infra().getEssentialsInterop()));
        commandRegistry.register(new CmdSetHome(factionSvc, context.infra().getTerritoryGuard()));
        commandRegistry.register(new CmdUnsetHome(factionSvc));
        commandRegistry.register(new CmdFly(factionSvc));
        commandRegistry.register(new CmdRelation(factionSvc, context.infra().getEzCountdownNotifier(),
            context.infra().getNotificationsConfig(), context.infra().getDiscordSrvNotifier(), cfg));
        commandRegistry.register(new CmdMerge(factionSvc, mergeSvc));
        commandRegistry.register(new CmdWarp(factionSvc, warpSvc, context.infra().getTerritoryGuard(),
            context.infra().getEssentialsInterop(), context.infra().getVaultEconomy()));
        commandRegistry.register(new CmdChest(
            factionSvc, context.services().getTeamChestService(), context.engines().getTeamChests(), cfg));
        commandRegistry.register(new CmdBank(factionSvc, economy));
        commandRegistry.register(new CmdPower(
            context.infra().getVaultEconomy(), cfg, repos, context.services().getPowerService()));
        commandRegistry.register(new CmdPowerHistory());
        commandRegistry.register(new CmdList(factionSvc));
        commandRegistry.register(new CmdLanguage(context.engines().getFactionsGuiManager(), context.infra().getGuiConfig()));
        commandRegistry.register(new CmdMap());
        commandRegistry.register(new CmdNotify());
        commandRegistry.register(new CmdPredefined(factionSvc));
        commandRegistry.register(new CmdGui(context.engines().getFactionsGuiManager(), context.infra().getGuiConfig()));
        commandRegistry.register(new CmdLeader(factionSvc));
        commandRegistry.register(new CmdPromote(factionSvc));
        commandRegistry.register(new CmdDemote(factionSvc));
        commandRegistry.register(new CmdRole(factionSvc));
        commandRegistry.register(new CmdRename(factionSvc));
        commandRegistry.register(new CmdDesc(factionSvc));
        commandRegistry.register(new CmdMotd(factionSvc));
        commandRegistry.register(new CmdAnnouncement(factionSvc, context.infra().getTaskScheduler()));
        commandRegistry.register(new CmdPermissions(context.engines().getFactionsGuiManager().permissionsMenu()));
        commandRegistry.register(new CmdTop(factionSvc));
        commandRegistry.register(new CmdFlag(factionSvc, flagSvc));
        commandRegistry.register(new CmdAudit(factionSvc));
        commandRegistry.register(new CmdHelp(commandRegistry));

        final TeamsCommandBridge teamsBridge = loadTeamsCommandBridge(context);
        final FactionCommandExecutor executor = new FactionCommandExecutor(
            context.plugin(), commandRegistry, repos, cfg, context.engines().getFactionsGuiManager(), logger(context),
            teamsBridge);
        final FactionTabCompleter tabCompleter = new FactionTabCompleter(
            context.plugin(), commandRegistry, repos, cfg, logger(context),
            teamsBridge);

        for (final String alias : new String[]{"f", "faction", "factions"}) {
            final PluginCommand cmd = context.javaPlugin().getCommand(alias);
            if (cmd != null) {
                cmd.setExecutor(executor);
                cmd.setTabCompleter(tabCompleter);
            }
        }

        final CommandRegistry adminRegistry = new CommandRegistry();
        adminRegistry.register(new CmdInfo(factionSvc));
        adminRegistry.register(new CmdAdminBypass());
        adminRegistry.register(new CmdAdminClaim());
        adminRegistry.register(new CmdAdminUnclaim());
        adminRegistry.register(new CmdAdminDisband(factionSvc));
        adminRegistry.register(new CmdAdminReload());
        adminRegistry.register(new CmdAdminSafezone());
        adminRegistry.register(new CmdAdminWarzone());
        adminRegistry.register(new CmdAdminShield());
        adminRegistry.register(new CmdAdminFlag(factionSvc, flagSvc));
        adminRegistry.register(new CmdAdminAudit(factionSvc));
        adminRegistry.register(new CmdAdminDiagnostics(context.infra().getDatabaseManager()));
        adminRegistry.register(new CmdAdminPower(context.services().getPowerService()));
        adminRegistry.register(new CmdAdminHelp(adminRegistry));

        final AdminCommandExecutor adminExecutor = new AdminCommandExecutor(
            context.plugin(), adminRegistry, repos, cfg, logger(context));
        final AdminTabCompleter adminTabCompleter = new AdminTabCompleter(
            context.plugin(), adminRegistry, repos, cfg, logger(context));

        for (final String alias : new String[]{"fa", "factionadmin"}) {
            final PluginCommand cmd = context.javaPlugin().getCommand(alias);
            if (cmd != null) {
                cmd.setExecutor(adminExecutor);
                cmd.setTabCompleter(adminTabCompleter);
            }
        }
        return true;
    }

    /**
     * Loads {@code TeamsCommandBridgeImpl} via reflection when TeamsAPI is enabled,
     * following the same isolation pattern as {@code TeamsApiRegistrarImpl}.
     *
     * @return the bridge instance, or {@code null} if TeamsAPI is absent
     */
    private TeamsCommandBridge loadTeamsCommandBridge(final BootstrapContext context) {
        if (!context.isTeamsApiEnabled()) {
            return null;
        }
        try {
            return (TeamsCommandBridge) Class
                .forName("com.pvpindex.factions.command.TeamsCommandBridgeImpl")
                .getDeclaredConstructor()
                .newInstance();
        } catch (ReflectiveOperationException | LinkageError e) {
            logger(context).warning("Failed to load TeamsCommandBridgeImpl: " + e.getMessage());
            return null;
        }
    }
}
