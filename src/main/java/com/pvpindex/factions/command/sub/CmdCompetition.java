package com.pvpindex.factions.command.sub;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.command.FactionCommand;
import com.pvpindex.factions.competition.CompetitionService;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.scheduler.TaskScheduler;
import com.pvpindex.factions.util.MsgUtil;
import java.time.Instant;
import java.util.Locale;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Competition information and faction war management. */
public final class CmdCompetition extends FactionCommand {
    private final CompetitionService competition;
    private final TaskScheduler scheduler;

    public CmdCompetition(final CompetitionService competition, final TaskScheduler scheduler) {
        super("competition");
        this.competition = competition;
        this.scheduler = scheduler;
        setPermission("factions.cmd.competition");
        setDescription("View control points, seasons and faction wars.");
        setOptionalArgs("[points|map|season|history|wars|declare|accept|decline|rollover]", "[faction|season]");
    }

    @Override
    protected void perform(final CommandContext ctx) {
        final String action = ctx.arg(0).toLowerCase(Locale.ROOT);
        final var sender = ctx.getSender();
        final CompetitionService.Chunk center;
        if (action.equals("map") && sender instanceof Player player) {
            final var loc = player.getLocation();
            center = new CompetitionService.Chunk(player.getWorld().getName(), loc.getBlockX() >> 4,
                loc.getBlockZ() >> 4);
        } else {
            center = null;
        }
        final String argument = ctx.arg(1);
        scheduler.runAsync(() -> {
            try {
                switch (action) {
                    case "", "help" -> line(sender, "/f competition points | map | season [id] | history | wars"
                        + " | declare/accept/decline <faction>");
                    case "points" -> points(sender, ctx.getRepos());
                    case "map" -> {
                        if (center == null) {
                            line(sender, "The map requires a player.");
                        } else {
                            map(sender, center);
                        }
                    }
                    case "season" -> season(sender, ctx.getRepos(), argument);
                    case "history" -> competition.seasons().stream().limit(20).forEach(s ->
                        line(sender, s.id() + "  " + Instant.ofEpochMilli(s.start())
                            + (s.closed() ? " closed" : " active")));
                    case "wars" -> wars(sender, ctx.getRepos());
                    case "declare", "accept", "decline" -> warAction(ctx, action, argument);
                    case "rollover" -> {
                        if (!sender.hasPermission("factions.admin")) {
                            line(sender, "You do not have permission.");
                        } else {
                            competition.rollover(System.currentTimeMillis(), 0);
                            competition.flush();
                            line(sender, "Competition season rolled over.");
                        }
                    }
                    default -> line(sender, "Unknown competition command. Use /f competition help.");
                }
            } catch (StorageException | RuntimeException e) {
                ctx.getLogger().log(java.util.logging.Level.WARNING, "Competition command failed", e);
                line(sender, "Could not complete the competition command.");
            }
        });
    }

    private void warAction(final CommandContext ctx, final String action, final String name) throws StorageException {
        final var sender = ctx.getSender();
        if (!(sender instanceof Player player)) {
            line(sender, "War management requires a player.");
            return;
        }
        final var repos = ctx.getRepos();
        final var member = repos.players().find(player.getUniqueId().toString()).orElse(null);
        if (member == null || !member.isInFaction() || member.getRankId() == null) {
            line(sender, "You must belong to a faction.");
            return;
        }
        final var rank = repos.ranks().find(member.getRankId()).orElse(null);
        if (rank == null || !member.getFactionId().equals(rank.getFactionId()) || !rank.isOfficerOrAbove()) {
            line(sender, "Only faction officers and owners can manage wars.");
            return;
        }
        final var other = repos.factions().findByName(name).filter(f -> f.isNormal()).orElse(null);
        if (other == null || name.isBlank()) {
            line(sender, "Faction not found.");
            return;
        }
        final long now = System.currentTimeMillis();
        final String error = action.equals("declare")
            ? competition.declare(member.getFactionId(), other.getId(), now)
            : competition.respond(member.getFactionId(), other.getId(), action.equals("accept"), now);
        line(sender, error == null ? "War request updated." : error);
    }

    private void points(final CommandSender sender, final Repositories repos) throws StorageException {
        line(sender, "Control points");
        for (final var point : competition.points()) {
            line(sender, point.id() + " | owner: " + name(repos, point.owner()) + " | "
                + (point.factions() > 1 ? "contested" : point.capturing() == null ? "idle"
                    : name(repos, point.capturing()) + " " + point.elapsedMillis() / 1000
                        + "/" + point.requiredSeconds() + "s"));
        }
    }

    private void map(final CommandSender sender, final CompetitionService.Chunk center) {
        line(sender, "Control point chunks (P), north is up");
        for (int z = -4; z <= 4; z++) {
            final var row = new StringBuilder();
            for (int x = -4; x <= 4; x++) {
                final var chunk = new CompetitionService.Chunk(center.world(), center.x() + x, center.z() + z);
                row.append(x == 0 && z == 0 ? '@' : competition.mapCell(chunk).isEmpty() ? '.' : 'P');
            }
            line(sender, row.toString());
        }
    }

    private void season(final CommandSender sender, final Repositories repos, final String id) throws StorageException {
        final String selected = id.isBlank() ? competition.current().id() : id;
        if (competition.seasons().stream().noneMatch(s -> s.id().equals(selected))) {
            line(sender, "Season not found. Use /f competition history.");
            return;
        }
        line(sender, "Season " + selected);
        int rank = 1;
        for (final var score : competition.leaderboard(selected, 10)) {
            line(sender, rank++ + ". " + name(repos, score.faction()) + " - " + score.points());
        }
    }

    private void wars(final CommandSender sender, final Repositories repos) throws StorageException {
        line(sender, "Faction wars");
        for (final var war : competition.wars(null)) {
            line(sender, name(repos, war.first()) + " vs " + name(repos, war.second()) + " | "
                + war.status() + " | " + war.firstScore() + " : " + war.secondScore());
        }
    }

    private static String name(final Repositories repos, final String id) throws StorageException {
        return id == null ? "Neutral" : repos.factions().find(id).map(f -> f.getName()).orElse(id);
    }

    private static void line(final CommandSender sender, final String message) {
        MsgUtil.send(sender, "<gold><bold>Factions</bold></gold> <aqua>› Competition</aqua> <gray>" + message);
    }
}
