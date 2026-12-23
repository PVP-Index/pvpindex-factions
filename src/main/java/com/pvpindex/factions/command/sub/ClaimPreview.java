package com.pvpindex.factions.command.sub;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.engine.ClaimSelection;
import com.pvpindex.factions.engine.EngineChunkChange;
import com.pvpindex.factions.util.MsgUtil;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import org.bukkit.entity.Player;

/** Read-only view of the same selection used by the claim command. */
final class ClaimPreview {
    private ClaimPreview() {
    }

    static void show(final CommandContext ctx, final Player player, final String mode, final int radius,
            final EngineChunkChange engine) {
        if (!List.of("one", "square", "circle", "fill", "nearby").contains(mode)) {
            MsgUtil.sendKey(player, "claim.preview-usage",
                "<red>Usage: /f claim preview <one|square|circle|fill|nearby> [radius]");
            return;
        }
        try {
            final var member = ctx.getRepos().players().find(player.getUniqueId().toString()).orElse(null);
            if (member == null || !member.isInFaction()) {
                MsgUtil.sendKey(player, "general.not-in-faction", "<red>You are not in a faction.");
                return;
            }
            final var location = player.getLocation();
            final int centerX = location.getBlockX() >> 4;
            final int centerZ = location.getBlockZ() >> 4;
            final String world = player.getWorld().getName();
            final List<ClaimSelection.Offset> offsets = ClaimSelection.select(mode, radius,
                ctx.getConfig().getLandMaxPerCommand());
            final Map<ClaimSelection.Offset, String> cells = new HashMap<>();
            int wilderness = 0;
            int own = 0;
            int other = 0;
            for (final var offset : offsets) {
                final String owner = ctx.getRepos().board().factionIdAt(
                    world, centerX + offset.x(), centerZ + offset.z()).orElse(null);
                if (owner == null || FactionModel.WILDERNESS_ID.equals(owner)) {
                    wilderness++;
                    cells.put(offset, "<green>+");
                } else if (owner.equals(member.getFactionId())) {
                    own++;
                    cells.put(offset, "<aqua>O");
                } else {
                    other++;
                    cells.put(offset, "<red>X");
                }
            }
            MsgUtil.sendKey(player, "claim.preview-summary",
                "<gold>Claim preview <gray>({count} chunks) · wilderness {free}, own {own}, other {other}",
                "count", String.valueOf(offsets.size()), "free", String.valueOf(wilderness),
                "own", String.valueOf(own), "other", String.valueOf(other));
            final var faction = ctx.getRepos().factions().find(member.getFactionId()).orElse(null);
            if (faction != null) {
                final int land = ctx.getRepos().board().countByFactionId(faction.getId());
                final int capacity = engine.computeMaxLand(faction, faction.getId());
                MsgUtil.sendKey(player, "claim.preview-capacity",
                    "<gray>Land capacity: <white>{land}/{max}<gray>; free slots: <white>{free}",
                    "land", String.valueOf(land), "max", String.valueOf(capacity),
                    "free", String.valueOf(Math.max(0, capacity - land)));
            }
            final double price = ctx.getConfig().getCostClaim();
            MsgUtil.sendKey(player, "claim.preview-price",
                "<gray>Configured price estimate: <white>{cost}<gray> (wilderness only, currently not charged)",
                "cost", String.format(java.util.Locale.ROOT, "%.2f", Math.max(0, price) * wilderness));
            MsgUtil.sendKey(player, "claim.preview-legend",
                "<green>+ wilderness <aqua>O own <red>X other <dark_gray>. outside selection (9x9 view)");
            for (int z = -4; z <= 4; z++) {
                final StringBuilder row = new StringBuilder("<gray>");
                for (int x = -4; x <= 4; x++) {
                    row.append(cells.getOrDefault(new ClaimSelection.Offset(x, z), "<dark_gray>."));
                }
                MsgUtil.send(player, row.toString());
            }
            MsgUtil.sendKey(player, "claim.preview-warning",
                "<gray>Preview only. Protection, power, relations and claim events are checked when claiming.");
        } catch (StorageException e) {
            ctx.getLogger().log(Level.WARNING, "Failed to preview claim", e);
            MsgUtil.sendKey(player, "claim.preview-failed", "<red>Could not preview claims.");
        }
    }
}
