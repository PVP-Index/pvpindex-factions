package com.pvpindex.factions.command.sub;

import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.command.FactionCommand;
import com.pvpindex.factions.service.FactionService;
import com.pvpindex.factions.util.MsgUtil;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** {@code /f list [page] [sort]}. */
public final class CmdList extends FactionCommand {

    private final FactionService factionService;

    public CmdList(final FactionService factionService) {
        super("list");
        setPermission("factions.cmd.list");
        setDescription("List factions.");
        setOptionalArgs("[page]", "[sort]");
        this.factionService = factionService;
    }

    @Override
    protected void perform(final CommandContext ctx) {
        final ParsedArgs parsed = parseArgs(ctx.arg(0), ctx.arg(1));
        final int page = parsed.page();
        final String sort = parsed.sort();
        final List<LeaderboardEntry> factions = LeaderboardEntry.load(ctx, factionService.getAllFactions());
        final Comparator<LeaderboardEntry> comparator;
        if ("bank".equals(sort)) {
            comparator = Comparator.comparingDouble((LeaderboardEntry entry) -> entry.faction().getBank()).reversed();
        } else if ("members".equals(sort)) {
            comparator = Comparator.comparingInt(LeaderboardEntry::members).reversed();
        } else if ("land".equals(sort)) {
            comparator = Comparator.comparingInt(LeaderboardEntry::land).reversed();
        } else if ("power".equals(sort)) {
            comparator = Comparator.comparingDouble(LeaderboardEntry::power).reversed();
        } else {
            comparator = Comparator.comparing(f -> f.faction().getName().toLowerCase(Locale.ROOT));
        }
        factions.sort(comparator.thenComparing(entry -> entry.faction().getId()));
        if (factions.isEmpty()) {
            MsgUtil.sendKey(ctx.getSender(), "custom.list.none", "<yellow>No factions found.");
            return;
        }
        final int pageSize = Math.max(1, ctx.getConfig().getListPageSize());
        final int start = (int) Math.min(factions.size(), (long) (page - 1) * pageSize);
        final int end = (int) Math.min(factions.size(), (long) start + pageSize);
        MsgUtil.sendKey(ctx.getSender(), "custom.list.separator", "<dark_gray>----------------------------------------");
        MsgUtil.sendKey(ctx.getSender(), "custom.list.header",
            "<gold> Factions <gray>(page <white>{page}<gray>, sort <white>{sort}<gray>)",
            "page", String.valueOf(page),
            "sort", sort);
        for (int i = start; i < end; i++) {
            final LeaderboardEntry entry = factions.get(i);
            final var faction = entry.faction();
            MsgUtil.sendKey(ctx.getSender(), "custom.list.row",
                "<yellow>#{rank} <white>{name}<gray>"
                    + " | members <white>{members}<gray> | land <white>{land}<gray> | bank <white>{bank}",
                "rank", String.valueOf(i + 1),
                "name", faction.getName(),
                "members", String.valueOf(entry.members()),
                "land", String.valueOf(entry.land()),
                "bank", String.format(Locale.ROOT, "%.2f", faction.getBank()));
        }
        MsgUtil.sendKey(ctx.getSender(), "custom.list.separator", "<dark_gray>----------------------------------------");
    }

    @Override
    protected List<String> complete(final CommandContext ctx, final int argIndex) {
        if (argIndex == 0 || argIndex == 1) {
            return List.of("members", "power", "land", "bank", "name");
        }
        return List.of();
    }

    private int parsePage(final String s) {
        try {
            return Math.max(1, Integer.parseInt(s));
        } catch (NumberFormatException ignored) {
            return 1;
        }
    }

    private ParsedArgs parseArgs(final String first, final String second) {
        if (first == null || first.isBlank()) {
            return new ParsedArgs(1, parseSort(second));
        }
        final String normalized = first.toLowerCase(Locale.ROOT);
        if ("members".equals(normalized)
            || "power".equals(normalized)
            || "land".equals(normalized)
            || "bank".equals(normalized)
            || "name".equals(normalized)) {
            return new ParsedArgs(1, parseSort(first));
        }
        return new ParsedArgs(parsePage(first), parseSort(second));
    }

    private String parseSort(final String input) {
        if (input == null || input.isBlank()) {
            return "name";
        }
        final String normalized = input.toLowerCase(Locale.ROOT);
        if ("members".equals(normalized)
            || "power".equals(normalized)
            || "land".equals(normalized)
            || "bank".equals(normalized)
            || "name".equals(normalized)) {
            return normalized;
        }
        return "name";
    }

    private record ParsedArgs(int page, String sort) { }

}
