package com.pvpindex.factions.command.sub;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.repository.PlayerRepository.FactionMetrics;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/** Immutable values used for sorting and rendering a leaderboard page. */
record LeaderboardEntry(FactionModel faction, int members, double power, int land) {
    static List<LeaderboardEntry> load(final CommandContext ctx, final Collection<FactionModel> factions) {
        final List<LeaderboardEntry> entries = new ArrayList<>();
        if (factions.isEmpty()) {
            return entries;
        }
        try {
            final Map<String, FactionMetrics> metrics = ctx.getRepos().players().leaderboardMetrics();
            for (final FactionModel faction : factions) {
                final FactionMetrics members = metrics.getOrDefault(faction.getId(), new FactionMetrics(0, 0, 0));
                entries.add(new LeaderboardEntry(faction, members.members(), faction.getPowerBoost()
                    + ctx.getConfig().factionPowerBonus(faction.getId()) + members.power(),
                    ctx.getRepos().board().countByFactionId(faction.getId())));
            }
        } catch (StorageException e) {
            ctx.getLogger().log(Level.WARNING, "Failed to load leaderboard statistics", e);
        }
        return entries;
    }
}
