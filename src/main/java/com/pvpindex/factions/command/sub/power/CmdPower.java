package com.pvpindex.factions.command.sub.power;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.command.FactionCommand;
import com.pvpindex.factions.command.sub.PowerExplanation;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.integration.vault.VaultEconomy;
import com.pvpindex.factions.service.PowerService;
import com.pvpindex.factions.util.MsgUtil;
import org.bukkit.entity.Player;

/**
 * {@code /f power [buy]} - Power management group command.
 */
public final class CmdPower extends FactionCommand {

    public CmdPower(
            final VaultEconomy vaultEconomy,
            final FactionsConfig config,
            final Repositories repos,
            final PowerService powerService) {
        super("power");
        setPermission("factions.cmd.power");
        setDescription("View or manage your power.");
        setOptionalArgs("[buy]");
        setRequiresPlayer(true);
        addChild(new CmdPowerBuy(vaultEconomy, config, repos, powerService));
    }

    @Override
    protected void perform(final CommandContext ctx) {
        final Player player = (Player) ctx.getSender();
        try {
            final var repos = ctx.getRepos();
            final var member = repos.players().find(player.getUniqueId().toString()).orElse(null);
            if (member == null) {
                MsgUtil.sendKey(player, "power-explain.missing", "<gray>No power data found yet.");
                return;
            }
            final var config = ctx.getConfig();
            MsgUtil.sendKey(player, "power-explain.personal", "<gold>Power <white>{power}/{max}",
                "power", PowerExplanation.format(member.getPower()), "max", PowerExplanation.format(config.getPowerMax()));
            if (member.isPowerFrozen()) {
                MsgUtil.sendKey(player, "power-explain.personal-frozen", "<red>Your personal power is frozen.");
            }
            MsgUtil.send(player, PowerExplanation.regeneration(ctx, member.getFactionId()));
            if (member.isInFaction()) {
                final var faction = repos.factions().find(member.getFactionId()).orElse(null);
                if (faction != null) {
                    final long cutoff = config.isPowerInactiveExclusionEnabled()
                        ? System.currentTimeMillis() - config.getPowerInactiveDays() * 86_400_000L : 0;
                    final double power = faction.getPowerBoost() + config.factionPowerBonus(faction.getId())
                        + repos.players().liveMetrics(faction.getId(), cutoff).activePower();
                    PowerExplanation.faction(ctx, faction, power, repos.players().countByFactionId(faction.getId()))
                        .forEach(line -> MsgUtil.send(player, line));
                }
            }
            final var history = repos.powerHistory().findRecentByPlayerUuid(member.getId(), 1, 0);
            if (!history.isEmpty()) {
                final var last = history.get(0);
                MsgUtil.sendKey(player, "power-explain.reason", "<gray>Last change <white>{delta} ({reason})",
                    "delta", PowerExplanation.format(last.getDelta()), "reason", last.getReason());
            }
        } catch (StorageException e) {
            ctx.getLogger().warning("Failed to load power explanation: " + e.getMessage());
            MsgUtil.sendKey(player, "power-explain.failed", "<red>Could not load power information.");
        }
    }
}
