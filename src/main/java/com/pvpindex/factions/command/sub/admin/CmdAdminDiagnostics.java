package com.pvpindex.factions.command.sub.admin;

import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.command.FactionCommand;
import com.pvpindex.factions.data.DatabaseManager;
import com.pvpindex.factions.util.MsgUtil;
import java.util.Locale;

/** Display aggregate runtime diagnostics for administrators. */
public final class CmdAdminDiagnostics extends FactionCommand {
    private final DatabaseManager database;

    public CmdAdminDiagnostics(final DatabaseManager database) {
        super("diagnostics");
        setPermission("factions.admin");
        setDescription("View aggregate database and cache diagnostics.");
        this.database = database;
    }

    @Override
    protected void perform(final CommandContext ctx) {
        MsgUtil.sendKey(ctx.getSender(), "admin.diagnostics-cache",
            "<gray>Claim index: <white>{claims}<gray> | Display summaries: <white>{summaries}",
            "claims", String.valueOf(ctx.getRepos().board().index().size()),
            "summaries", String.valueOf(ctx.getRepos().players().displayCacheSize()));
        final var snapshot = database == null ? java.util.Optional.<com.pvpindex.factions.data.DatabaseDiagnostics>empty()
            : database.diagnostics();
        if (snapshot.isEmpty()) {
            MsgUtil.sendKey(ctx.getSender(), "admin.diagnostics-unavailable", "<yellow>Database pool unavailable.");
            return;
        }
        final var pool = snapshot.get();
        MsgUtil.sendKey(ctx.getSender(), "admin.diagnostics-pool",
            "<gray>Database connections: <white>{active}<gray> active, <white>{idle}<gray> idle, <white>{waiting}<gray> waiting",
            "active", String.valueOf(pool.active()), "idle", String.valueOf(pool.idle()),
            "waiting", String.valueOf(pool.waiting()));
        if (pool.sql() == null) {
            MsgUtil.sendKey(ctx.getSender(), "admin.diagnostics-disabled",
                "<gray>SQL timing is disabled in database.yml.");
        } else {
            final var sql = pool.sql();
            MsgUtil.sendKey(ctx.getSender(), "admin.diagnostics-sql",
                "<gray>SQL: <white>{queries}<gray> executions, <white>{queryMs} ms<gray> average, "
                    + "<white>{waitMs} ms<gray> average connection wait.",
                "queries", String.valueOf(sql.executions()),
                "queryMs", String.format(Locale.ROOT, "%.2f", sql.averageQueryMs()),
                "waitMs", String.format(Locale.ROOT, "%.2f", sql.averageWaitMs()));
        }
    }
}
