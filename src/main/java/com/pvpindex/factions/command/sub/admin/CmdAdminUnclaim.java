package com.pvpindex.factions.command.sub.admin;

import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.command.FactionCommand;
import com.pvpindex.factions.data.model.BoardEntry;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.engine.ClaimSelection;
import com.pvpindex.factions.util.MsgUtil;
import java.util.List;
import java.util.Optional;
import org.bukkit.Chunk;
import org.bukkit.entity.Player;

/** {@code /fa unclaim <faction> [all|one|square|circle|fill] [radius]}. */
public final class CmdAdminUnclaim extends FactionCommand {

    public CmdAdminUnclaim() {
        super("unclaim");
        setPermission("factions.cmd.claim.other");
        setDescription("Unclaim land for another faction.");
        setRequiredArgs("<faction>");
        setOptionalArgs("[all|one|square|circle|fill]", "[radius]");
        setRequiresPlayer(true);
    }

    @Override
    protected void perform(final CommandContext ctx) {
        final Player player = (Player) ctx.getSender();
        final Optional<FactionModel> faction;
        try {
            faction = ctx.getRepos().factions().findByName(ctx.arg(0));
        } catch (Exception e) {
            MsgUtil.send(player, "<red>Failed to load faction.");
            return;
        }
        if (faction.isEmpty()) {
            MsgUtil.send(player, "<red>Faction not found.");
            return;
        }
        final String mode = ctx.arg(1).isBlank() ? "one" : ctx.arg(1).toLowerCase();
        if ("all".equals(mode)) {
            try {
                final List<BoardEntry> claims = ctx.getRepos().board().findByFactionId(faction.get().getId());
                for (final BoardEntry claim : claims) {
                    ctx.getRepos().board().unclaimChunk(claim.getWorldName(), claim.getChunkX(), claim.getChunkZ());
                }
                MsgUtil.send(player, "<yellow>Admin-unclaimed all <white>" + claims.size()
                    + "<yellow> chunks for <white>" + faction.get().getName() + "<yellow>.");
                return;
            } catch (Exception e) {
                MsgUtil.send(player, "<red>Failed to unclaim all faction land.");
                return;
            }
        }
        final int radius = parseRadius(ctx.arg(2));
        final int max = Math.max(1, ctx.getConfig().getLandMaxPerCommand());
        final Chunk center = player.getLocation().getChunk();
        final List<Chunk> targets = ClaimSelection.select(mode, radius, max).stream()
            .map(offset -> center.getWorld().getChunkAt(center.getX() + offset.x(), center.getZ() + offset.z()))
            .toList();
        int removed = 0;
        for (final Chunk chunk : targets) {
            try {
                final Optional<BoardEntry> entry =
                    ctx.getRepos().board().findByChunk(chunk.getWorld().getName(), chunk.getX(), chunk.getZ());
                if (entry.isPresent() && faction.get().getId().equals(entry.get().getFactionId())) {
                    ctx.getRepos().board().unclaimChunk(chunk.getWorld().getName(), chunk.getX(), chunk.getZ());
                    removed++;
                }
            } catch (Exception ignored) {
                // Keep processing remaining chunks.
            }
        }
        MsgUtil.send(player, "<yellow>Admin-unclaimed <white>" + removed + "<yellow> chunk(s) for <white>"
            + faction.get().getName() + "<yellow>.");
    }

    private int parseRadius(final String value) {
        try {
            return Math.max(1, Integer.parseInt(value));
        } catch (NumberFormatException ignored) {
            return 1;
        }
    }
}
