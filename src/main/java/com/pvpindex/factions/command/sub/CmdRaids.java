package com.pvpindex.factions.command.sub;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.command.CommandGuards;
import com.pvpindex.factions.command.FactionCommand;
import com.pvpindex.factions.engine.EngineChunkChange;
import com.pvpindex.factions.service.FactionService;
import com.pvpindex.factions.service.RaidRules;
import com.pvpindex.factions.util.MsgUtil;
import java.util.Locale;
import org.bukkit.entity.Player;

/** View faction raid status and the officer-only raid history. */
public final class CmdRaids extends FactionCommand {
    private final FactionService factions;
    private final EngineChunkChange claims;

    public CmdRaids(final FactionService factions, final EngineChunkChange claims) {
        super("raids");
        this.factions = factions;
        this.claims = claims;
        setPermission("factions.cmd.raids");
        setRequiresPlayer(true);
        setDescription("View raid status or history.");
        setOptionalArgs("[history]", "[page]");
    }

    @Override
    protected void perform(final CommandContext ctx) {
        final Player player = (Player) ctx.getSender();
        final var faction = CommandGuards.requireFaction(player, factions).orElse(null);
        if (faction == null) {
            return;
        }
        try {
            if ("history".equalsIgnoreCase(ctx.arg(0))) {
                if (!CommandGuards.requireOfficerOrAbove(player, factions)) {
                    return;
                }
                int page = 1;
                try {
                    page = Math.max(1, Math.min(100000, Integer.parseInt(ctx.arg(1))));
                } catch (NumberFormatException ignored) {
                    // Default to the first page.
                }
                final var entries = ctx.getRepos().auditLogs()
                    .findByFactionAndAction(faction.getId(), "raid", 10, (page - 1) * 10);
                MsgUtil.sendKey(player, "raids.history", "<gold>Raid history (page {page})", "page", "" + page);
                if (entries.isEmpty()) {
                    MsgUtil.sendKey(player, "raids.empty", "<gray>No raid events on this page.");
                }
                final var names = new java.util.HashMap<String, String>();
                for (final var entry : entries) {
                    CmdAudit.renderEntry(player, entry);
                    if (entry.getRaidEvent() != null) {
                        final String related = entry.getRelatedFactionId();
                        if (related != null && !names.containsKey(related)) {
                            names.put(related, ctx.getRepos().factions().find(related)
                                .map(f -> f.getName()).orElse(related));
                        }
                        MsgUtil.sendKey(player, "raids.event",
                            "<gray>{type} · Faction {related} · {location}",
                            "type", entry.getRaidEvent(), "related", related == null ? "-" : names.get(related),
                            "location", entry.getWorld() == null ? "-" : entry.getWorld() + " "
                                + entry.getChunkX() + "," + entry.getChunkZ());
                    }
                }
                return;
            }
            if (!ctx.arg(0).isBlank()) {
                MsgUtil.sendKey(player, "raids.usage", "<red>Usage: /f raids [history] [page]");
                return;
            }
            final long now = System.currentTimeMillis();
            final var state = ctx.getRepos().raidStates().state(faction.getId()).orElse(null);
            final long freeze = state == null ? 0 : Math.max(0, state.getFreezeUntil() - now);
            final boolean dtr = ctx.getConfig().isDtrMode();
            final boolean recovering = ctx.getConfig().getRaidRecoverySeconds() > 0
                && state != null && state.getRecoveryUntil() > now;
            final boolean raidable = !recovering && (dtr ? RaidRules.dtr(state, ctx.getConfig(), now, faction.getId()) <= 0
                : ctx.getRepos().board().countByFactionId(faction.getId()) > claims.computeMaxLand(faction, faction.getId()));
            MsgUtil.sendKey(player, "raids.status",
                "<gold>Raid status <white>{status} <gray>| Mode <white>{mode} <gray>| Freeze <white>{seconds}s",
                "status", recovering ? MsgUtil.message(player, "raids.recovering-label", "Recovering")
                    : raidable ? MsgUtil.message(player, "raids.raidable", "Raidable")
                    : MsgUtil.message(player, "raids.protected", "Protected"), "mode", dtr ? "DTR" : "POWER",
                "seconds", Long.toString((freeze + 999) / 1000));
            if (recovering) {
                MsgUtil.sendKey(player, "raids.recovery-remaining", "<green>Recovery: {seconds}s remaining.",
                    "seconds", "" + ((state.getRecoveryUntil() - now + 999) / 1000));
            }
            if (dtr) {
                MsgUtil.sendKey(player, "raids.dtr", "<gray>DTR <white>{value}/{max}",
                    "value", String.format(Locale.ROOT, "%.2f", RaidRules.dtr(state, ctx.getConfig(), now, faction.getId())),
                    "max", String.format(Locale.ROOT, "%.2f",
                        ctx.getConfig().getDtrMax() + ctx.getConfig().upgrades().dtrPower(faction.getId())));
            }
        } catch (StorageException e) {
            ctx.getLogger().warning("Failed to load raid information: " + e.getMessage());
            MsgUtil.sendKey(player, "raids.failed", "<red>Could not load raid information.");
        }
    }
}
