package com.pvpindex.factions.command.sub;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.command.CommandGuards;
import com.pvpindex.factions.command.FactionCommand;
import com.pvpindex.factions.engine.EngineChunkChange;
import com.pvpindex.factions.service.FactionService;
import com.pvpindex.factions.util.MsgUtil;
import java.util.Locale;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** Show a faction's current activity and land capacity. */
public final class CmdActivity extends FactionCommand {
    private final FactionService factions;
    private final EngineChunkChange claims;

    public CmdActivity(final FactionService factions, final EngineChunkChange claims) {
        super("activity");
        setPermission("factions.cmd.activity");
        setDescription("View faction activity and capacity.");
        setRequiresPlayer(true);
        this.factions = factions;
        this.claims = claims;
    }

    @Override
    protected void perform(final CommandContext ctx) {
        final Player player = (Player) ctx.getSender();
        final var faction = CommandGuards.requireFaction(player, factions).orElse(null);
        if (faction == null) {
            return;
        }
        try {
            final var members = ctx.getRepos().players().findByFactionId(faction.getId());
            int online = 0;
            for (final var member : members) {
                try {
                    if (Bukkit.getPlayer(UUID.fromString(member.getId())) != null) {
                        online++;
                    }
                } catch (IllegalArgumentException ignored) {
                    // Ignore invalid stored player IDs.
                }
            }
            final double power = faction.getPowerBoost() + ctx.getConfig().factionPowerBonus(faction.getId())
                + ctx.getRepos().players().liveMetrics(faction.getId(), 0).power();
            final int land = ctx.getRepos().board().countByFactionId(faction.getId());
            final int capacity = claims.computeMaxLand(faction, faction.getId());
            MsgUtil.sendKey(player, "activity.summary",
                "<gold>Faction activity <gray>· Online <white>{online}/{members}<gray> · Land "
                    + "<white>{land}/{capacity}<gray> · Power <white>{power}",
                "online", String.valueOf(online), "members", String.valueOf(members.size()),
                "land", String.valueOf(land), "capacity", String.valueOf(capacity),
                "power", String.format(Locale.ROOT, "%.1f", power));
            if (factions.isOfficerOrAbove(player.getUniqueId())) {
                for (final var entry : ctx.getRepos().auditLogs().findByFaction(faction.getId(), 5, 0)) {
                    CmdAudit.renderEntry(player, entry);
                }
            }
        } catch (StorageException e) {
            ctx.getLogger().warning("Failed to load faction activity: " + e.getMessage());
            MsgUtil.sendKey(player, "activity.failed", "<red>Could not load faction activity.");
        }
    }
}
